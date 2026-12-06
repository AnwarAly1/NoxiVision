package com.noxideus.noxivision.media.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.noxideus.noxivision.core.model.PhoneVoices
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The phone's own voice for English (ARCHITECTURE.md §6.4): Kokoro v1.0, on the phone, through
 * sherpa-onnx. The app reads the words ([KokoroPhonemes]) and Kokoro speaks them, one sentence at a
 * time, while the sentences already made play.
 *
 * The model (330 MB) loads in about 2.5 s on the S26, so [warmUp] starts it as the user speaks; it
 * is let go after [IDLE_RELEASE_MS] without a reply. All model work runs on one thread. Until it
 * has spoken once in an installed version, loading and speaking run under a [ModelCheck]: a model
 * that ended the app is not tried again, and the system voice speaks instead.
 */
@Singleton
class KokoroVoice @Inject internal constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val engine = Executors.newSingleThreadExecutor { Thread(it, "vc-kokoro").apply { isDaemon = true } }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + engine)

    // Engine thread only.
    private var loaded: Loaded? = null
    private var failed = false
    private var releaseJob: Job? = null
    private var checking = false
    private val check by lazy { ModelCheck(context, "kokoro-check") }

    private class Loaded(val tts: OfflineTts, val phonemes: KokoroPhonemes, val sampleRate: Int)

    /** A reply may come soon: loads the model now, if it is not loaded. */
    fun warmUp() {
        scope.launch {
            load()
            releaseLater()
        }
    }

    /**
     * Speaks [text] in [voiceId] ([PhoneVoices]) to the end. False, having said nothing, when Kokoro
     * can't: the text is not English, or the model did not load. Cancelling stops the sound at once.
     */
    suspend fun speak(text: String, voiceId: String): Boolean = coroutineScope {
        val prepared = withContext(engine) {
            releaseJob?.cancel()
            val model = load() ?: return@withContext null
            if (!model.phonemes.isEnglish(text)) {
                Log.d(TAG, "Kokoro: not English, the system voice speaks")
                releaseLater()
                return@withContext null
            }
            model to model.phonemes.chunks(text)
        } ?: return@coroutineScope false
        val (model, chunks) = prepared
        if (chunks.isEmpty()) return@coroutineScope true

        val speaker = speaker(voiceId)
        val audio = Channel<FloatArray>(Channel.UNLIMITED)
        val going = AtomicBoolean(true)
        // Makes each sentence on the engine thread; the one being made finishes after a stop.
        val maker = async(engine) {
            try {
                for ((i, tokens) in chunks.withIndex()) {
                    if (!going.get() || loaded !== model) break
                    val start = SystemClock.elapsedRealtime()
                    val samples = generate(model, tokens, speaker)
                    if (i == 0) Log.d(TAG, "Kokoro: first sentence in ${SystemClock.elapsedRealtime() - start} ms (${chunks.size} in all)")
                    if (samples.isNotEmpty()) audio.trySend(samples)
                }
            } finally {
                audio.close()
                releaseLater()
            }
        }
        val track = Track(model.sampleRate)
        // Cancelled (a stop, a new question): silent at once, while a blocked write finishes.
        val silencer = launch {
            try {
                awaitCancellation()
            } finally {
                going.set(false)
                track.silence()
            }
        }
        try {
            withContext(Dispatchers.IO) { play(track.track, audio, model.sampleRate) }
            true
        } finally {
            going.set(false)
            silencer.cancel()
            track.release()
            maker.cancel()
        }
    }

    /** The whole reply as 24 kHz samples, not played; null as [speak] would return false. For the on-device tests. */
    internal suspend fun render(text: String, voiceId: String): FloatArray? = withContext(engine) {
        val model = load() ?: return@withContext null
        if (!model.phonemes.isEnglish(text)) return@withContext null
        val parts = model.phonemes.chunks(text).map { generate(model, it, speaker(voiceId)) }
        FloatArray(parts.sumOf { it.size }).also { all ->
            var at = 0
            for (part in parts) {
                part.copyInto(all, at)
                at += part.size
            }
        }
    }

    private fun speaker(voiceId: String) = SPEAKERS[PhoneVoices.byId(voiceId).id] ?: SPEAKERS.getValue(PhoneVoices.DEFAULT_ID)

    /** The player, and the two things another thread may do to it, never after it is released. */
    private class Track(sampleRate: Int) {
        val track = newTrack(sampleRate)
        private var released = false

        @Synchronized
        fun silence() {
            if (released) return
            track.pause()
            track.flush()
        }

        @Synchronized
        fun release() {
            if (released) return
            released = true
            track.release()
        }
    }

    private suspend fun play(track: AudioTrack, audio: Channel<FloatArray>, sampleRate: Int) {
        var written = 0L
        track.play()
        // A moment of silence first, so the first word is not lost while the route wakes up.
        written += write(track, FloatArray(sampleRate * PREROLL_MS / 1000))
        for (samples in audio) written += write(track, samples)
        // The last sentence is written; wait until it has been heard.
        val deadline = SystemClock.elapsedRealtime() + written * 1000 / sampleRate + DRAIN_SLACK_MS
        while ((track.playbackHeadPosition.toLong() and 0xFFFFFFFFL) < written && SystemClock.elapsedRealtime() < deadline) {
            delay(DRAIN_POLL_MS)
        }
    }

    /** Writes in slices of 100 ms, so a stop is never more than one slice behind. */
    private suspend fun write(track: AudioTrack, samples: FloatArray): Int {
        val slice = track.sampleRate / 10
        var offset = 0
        while (offset < samples.size) {
            currentCoroutineContext().ensureActive()
            val n = track.write(samples, offset, minOf(slice, samples.size - offset), AudioTrack.WRITE_BLOCKING)
            if (n <= 0) break
            offset += n
        }
        return offset
    }

    /** On the engine thread. */
    private fun generate(model: Loaded, tokens: List<String>, speaker: Int): FloatArray {
        val firstRun = checking
        if (firstRun) check.markTrying()
        val audio = try {
            model.tts.generateWithConfig(
                "",
                GenerationConfig(
                    sid = speaker,
                    speed = SPEED,
                    tokens = arrayOf(tokens.toTypedArray()),
                    // One sentence is one piece: the library would otherwise cut it at its commas, with a gap at each.
                    extra = mapOf("min_words_in_sentence" to "100000"),
                ),
            )
        } catch (e: Throwable) {
            // An error is not the app ending: the mark goes.
            if (firstRun) check.clear()
            throw e
        }
        if (firstRun) {
            check.markPassed()
            checking = false
            Log.d(TAG, "Kokoro: model checked")
        }
        return audio.samples
    }

    /** On the engine thread: the model, loaded now if it is not; null if it can't be. */
    private fun load(): Loaded? {
        loaded?.let { return it }
        if (failed) return null
        if (check.endedAppBefore()) {
            Log.w(TAG, "Kokoro: the model ended the app last time; not trying it again in this version")
            failed = true
            return null
        }
        // Marked only while the native code runs: an app that ends between (Android ends apps in the
        // background all the time) must not count as one the model ended.
        checking = !check.passedBefore()
        if (checking) check.markTrying()
        val start = SystemClock.elapsedRealtime()
        return try {
            // The words load on their own thread while the model loads on this one.
            val lexicon = FutureTask {
                context.assets.open("$DIR/lexicon-gb-en.txt").use { main ->
                    context.assets.open("$DIR/lexicon-extra.txt").use { extra -> KokoroLexicon.read(main, extra) }
                }
            }
            Thread(lexicon, "vc-kokoro-words").start()
            val tts = OfflineTts(
                context.assets,
                OfflineTtsConfig(
                    model = OfflineTtsModelConfig(
                        kokoro = OfflineTtsKokoroModelConfig(
                            model = "$DIR/model.onnx",
                            voices = "$DIR/voices.bin",
                            tokens = "$DIR/tokens.txt",
                        ),
                        numThreads = THREADS,
                        debug = false,
                        provider = "cpu",
                    ),
                ),
            )
            if (checking) check.clear()
            val words = lexicon.get()
            Loaded(tts, KokoroPhonemes(words), tts.sampleRate()).also {
                loaded = it
                Log.d(TAG, "Kokoro: loaded in ${SystemClock.elapsedRealtime() - start} ms (${words.size} words)")
            }
        } catch (e: Throwable) {
            // Missing files or native library: the system voice speaks instead, for this process.
            Log.w(TAG, "Kokoro: model did not load", e)
            check.clear()
            failed = true
            null
        }
    }

    /** On the engine thread: lets the model go after a while without a reply. */
    private fun releaseLater() {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(IDLE_RELEASE_MS)
            loaded?.tts?.release()
            loaded = null
            Log.d(TAG, "Kokoro: released after ${IDLE_RELEASE_MS / 60_000} min without a reply")
        }
    }

    private companion object {
        const val TAG = "NoxiVision"
        const val DIR = "kokoro"

        /** The British men among kokoro-multi-lang-v1_0's 54 speakers. */
        val SPEAKERS = mapOf("bm_daniel" to 24, "bm_fable" to 25, "bm_george" to 26, "bm_lewis" to 27)

        const val SPEED = 1.0f

        /** Measured on the S26: 6 threads made speech 2.3 times faster than it plays (4 and 2 were slower). */
        const val THREADS = 6

        const val PREROLL_MS = 120
        const val DRAIN_POLL_MS = 20L
        const val DRAIN_SLACK_MS = 2_000L
        const val IDLE_RELEASE_MS = 3 * 60_000L

        fun newTrack(sampleRate: Int): AudioTrack {
            val minimum = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            return AudioTrack.Builder()
                .setAudioAttributes(
                    // As the other reply voices: media volume and route (AndroidSpeechOutput's player).
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                // A quarter of a second: a stop silences what is buffered, so this is only the slack for a slow sentence.
                .setBufferSizeInBytes(maxOf(minimum, sampleRate * Float.SIZE_BYTES / 4))
                .build()
        }
    }
}
