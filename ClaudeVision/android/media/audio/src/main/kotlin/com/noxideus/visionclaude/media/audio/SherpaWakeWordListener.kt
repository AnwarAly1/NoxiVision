package com.noxideus.visionclaude.media.audio

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.noxideus.visionclaude.core.model.WakeWord
import com.noxideus.visionclaude.core.model.WakeWordListener
import com.noxideus.visionclaude.core.model.WakeWordState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.util.concurrent.LinkedBlockingQueue
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Hey Claude" with sherpa-onnx's keyword spotter (ARCHITECTURE.md §6.6): a 3.3 M-parameter streaming
 * model that only decodes the phrases in `assets/wakeword/keywords.txt`. It reads the same recording
 * as speech recognition ([MicFeed]), so nothing is lost between the phrase and the question.
 *
 * Main thread for [start] and [stop]. The model loads once, on the spotter's own thread, which then
 * decodes the mic's chunks as they come.
 *
 * A model the native code can't run ends the whole app, and no `try` catches that. So the first
 * decodes of each installed version run under a mark ([ModelCheck]): if the app ended during
 * them, the next start reports [WakeWordState.FAILED] instead of ending it again.
 */
@Singleton
class SherpaWakeWordListener @Inject internal constructor(
    @param:ApplicationContext private val context: Context,
    private val feed: MicFeed,
) : WakeWordListener {

    private val _state = MutableStateFlow(WakeWordState.OFF)
    override val state: StateFlow<WakeWordState> = _state.asStateFlow()

    private val _wakes = MutableSharedFlow<WakeWord>(extraBufferCapacity = 4)
    override val wakes: Flow<WakeWord> = _wakes.asSharedFlow()

    private val main = Handler(Looper.getMainLooper())
    private var spotter: Spotter? = null

    override fun start() {
        if (_state.value == WakeWordState.LISTENING) return
        val spotter = spotter ?: Spotter().also {
            spotter = it
            it.start()
        }
        if (spotter.failed) {
            _state.value = WakeWordState.FAILED
            return
        }
        if (!feed.open(MicFeed.User.WAKE_WORD)) {
            Log.w(TAG, "wake word: the mic did not open")
            _state.value = WakeWordState.FAILED
            return
        }
        spotter.restart()
        feed.setTap(spotter::offer)
        _state.value = WakeWordState.LISTENING
        Log.d(TAG, "wake word: listening")
    }

    override fun stop() {
        if (_state.value != WakeWordState.LISTENING) {
            _state.value = WakeWordState.OFF
            return
        }
        feed.setTap(null)
        feed.release(MicFeed.User.WAKE_WORD)
        _state.value = WakeWordState.OFF
        Log.d(TAG, "wake word: stopped")
    }

    /** On the spotter's thread: the phrase was heard. */
    private fun onHeard(keyword: String) {
        val heardAt = SystemClock.elapsedRealtime()
        main.post {
            if (_state.value != WakeWordState.LISTENING) return@post
            Log.d(TAG, "wake word heard: $keyword")
            _wakes.tryEmit(WakeWord(heardAt))
        }
    }

    /** On the spotter's thread: the model could not load. */
    private fun onFailed() {
        main.post {
            if (_state.value == WakeWordState.LISTENING) stop()
            _state.value = WakeWordState.FAILED
        }
    }

    /** The model and its decoding thread. Chunks are 16 kHz mono 16-bit PCM. */
    private inner class Spotter : Thread("vc-wake-word") {
        private val queue = LinkedBlockingQueue<ByteArray>(MAX_QUEUED_CHUNKS)

        /** Set by the main thread: the next chunk starts a new stream (old audio forgotten). */
        @Volatile private var restartPending = false

        @Volatile var failed = false
            private set

        init {
            isDaemon = true
        }

        fun offer(chunk: ByteArray) {
            // A full queue means decoding fell behind; dropping audio only delays the next detection.
            queue.offer(chunk)
        }

        fun restart() {
            queue.clear()
            restartPending = true
        }

        override fun run() {
            val check = ModelCheck(context)
            if (check.endedAppBefore()) {
                Log.w(TAG, "wake word: the model ended the app last time; not trying it again in this version")
                failed = true
                onFailed()
                return
            }
            var checking = !check.passedBefore()
            if (checking) check.markTrying()
            var decodes = 0
            val kws = try {
                KeywordSpotter(context.assets, wakeWordConfig()).also { Log.d(TAG, "wake word: model loaded") }
            } catch (e: Throwable) {
                // Missing native library or model files: the feature reports FAILED instead of crashing.
                Log.w(TAG, "wake word: model did not load", e)
                check.clear()
                failed = true
                onFailed()
                return
            }
            var stream: OnlineStream = kws.createStream()
            val batch = FloatArray(BATCH_SAMPLES)
            var filled = 0
            var lastHeardAt = 0L
            while (true) {
                val chunk = try {
                    queue.take()
                } catch (_: InterruptedException) {
                    break
                }
                if (restartPending) {
                    restartPending = false
                    stream.release()
                    stream = kws.createStream()
                    filled = 0
                }
                var i = 0
                while (i + 1 < chunk.size) {
                    val sample = (chunk[i].toInt() and 0xFF) or (chunk[i + 1].toInt() shl 8)
                    batch[filled++] = sample.toShort() / 32_768f
                    i += 2
                    if (filled < batch.size) continue
                    stream.acceptWaveform(batch, MicFeed.SAMPLE_RATE)
                    filled = 0
                    while (kws.isReady(stream)) {
                        kws.decode(stream)
                        if (checking && ++decodes >= CHECKED_DECODES) {
                            check.markPassed()
                            checking = false
                            Log.d(TAG, "wake word: model checked")
                        }
                        val keyword = kws.getResult(stream).keyword
                        if (keyword.isEmpty()) continue
                        // The model asks for a reset right after each detection.
                        kws.reset(stream)
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastHeardAt >= REFRACTORY_MS) onHeard(keyword)
                        lastHeardAt = now
                    }
                }
            }
            stream.release()
            kws.release()
        }
    }

    /**
     * Whether this installed version's model already decoded without ending the app. One small file
     * in no-backup storage: "trying <version>" while the first decodes run, "ok <version>" after.
     */
    private class ModelCheck(context: Context) {
        private val file = File(context.noBackupFilesDir, "wakeword-check")
        private val version = installedAt(context)

        private fun read(): String? = try {
            file.takeIf { it.exists() }?.readText()
        } catch (_: IOException) {
            null
        }

        private fun write(text: String) {
            try {
                file.writeText(text)
            } catch (e: IOException) {
                Log.w(TAG, "wake word: check not saved", e)
            }
        }

        fun endedAppBefore() = read() == "trying $version"

        fun passedBefore() = read() == "ok $version"

        fun markTrying() = write("trying $version")

        fun markPassed() = write("ok $version")

        fun clear() {
            file.delete()
        }

        private fun installedAt(context: Context): Long {
            val packages = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packages.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packages.getPackageInfo(context.packageName, 0)
            }
            return info.lastUpdateTime
        }
    }

    private companion object {
        const val TAG = "VisionClaude"

        /** 100 ms per decode call, as in sherpa-onnx's Android example. */
        const val BATCH_SAMPLES = MicFeed.SAMPLE_RATE / 10

        /** About 2 s of 20 ms chunks. */
        const val MAX_QUEUED_CHUNKS = 100

        /** About 1.6 s of audio: the bad model of 2026-12-05 ended the app on its first decode. */
        const val CHECKED_DECODES = 5

        /** One "Hey Claude" can be detected twice in a row; the second is ignored. */
        const val REFRACTORY_MS = 1_500L
    }
}

private const val MODEL_DIR = "wakeword"

/**
 * Measured on the S26 with the phone's voices (ARCHITECTURE.md §6.6): at 0.15 every English "Hey
 * Claude" was heard, against 39 of 40 at sherpa-onnx's default 0.25, with the same false wakes. A
 * higher score did not hear more English and woke on ordinary speech.
 */
private const val KEYWORDS_SCORE = 1.5f
private const val KEYWORDS_THRESHOLD = 0.15f

/** The spotter's model and phrases, from the app's assets (also used by the on-device tests). */
internal fun wakeWordConfig() = KeywordSpotterConfig(
    featConfig = FeatureConfig(sampleRate = MicFeed.SAMPLE_RATE, featureDim = 80),
    modelConfig = OnlineModelConfig(
        transducer = OnlineTransducerModelConfig(
            encoder = "$MODEL_DIR/encoder.int8.onnx",
            decoder = "$MODEL_DIR/decoder.onnx",
            joiner = "$MODEL_DIR/joiner.int8.onnx",
        ),
        tokens = "$MODEL_DIR/tokens.txt",
        modelType = "zipformer2",
        numThreads = 1,
    ),
    keywordsFile = "$MODEL_DIR/keywords.txt",
    keywordsScore = KEYWORDS_SCORE,
    keywordsThreshold = KEYWORDS_THRESHOLD,
)
