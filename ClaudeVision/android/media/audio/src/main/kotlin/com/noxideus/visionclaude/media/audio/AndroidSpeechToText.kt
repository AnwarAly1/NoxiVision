package com.noxideus.visionclaude.media.audio

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.annotation.RequiresApi
import com.noxideus.visionclaude.core.model.RecognitionLanguages
import com.noxideus.visionclaude.core.model.SpeechLanguages
import com.noxideus.visionclaude.core.model.SpeechToText
import com.noxideus.visionclaude.core.model.SttError
import com.noxideus.visionclaude.core.model.SttEvent
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Android `SpeechRecognizer` (ARCHITECTURE.md §6.3, PARITY E1, E2, E7, E9).
 *
 * - The on-device recognizer is used when the phone has one (API 31+) and the language is
 *   installed for it, or when that is not known yet. If it refuses the language, the session
 *   moves to the default recognizer at once, and that language stays there for the process.
 * - One session at a time. Callbacks from an older session are dropped.
 * - API 33+: the app records the mic itself ([MicFeed]) and hands the recognizer the audio, as iOS does.
 *   A recognizer with segmented sessions then keeps one session for the whole utterance; one without
 *   them still loses no words when it is started again after a pause. A recognizer that leaves the
 *   audio unread records the mic itself from then on.
 * - Main thread only, as `SpeechRecognizer` requires.
 */
@Singleton
class AndroidSpeechToText @Inject internal constructor(
    @param:ApplicationContext private val context: Context,
    micFeed: MicFeed,
) : SpeechToText {

    private val _events = MutableSharedFlow<SttEvent>(extraBufferCapacity = 64)
    override val events: Flow<SttEvent> = _events.asSharedFlow()

    /** The current session; a finished or cancelled session gets a new number so its late callbacks are dropped. */
    private var session = 0
    private var active: SpeechRecognizer? = null

    // Kept between sessions: binding a recognizer service again for every utterance adds latency.
    private var onDeviceRecognizer: SpeechRecognizer? = null
    private var defaultRecognizer: SpeechRecognizer? = null

    /** Languages the on-device recognizer refused in this process. */
    private val onDeviceRefused = mutableSetOf<String>()

    /** What the on-device recognizer reported as installed (API 33+), null until checked. */
    private var onDeviceInstalled: Set<String>? = null

    /** Languages any recognizer reported as installed on the phone, for `EXTRA_PREFER_OFFLINE`. */
    private var installedAnywhere: Set<String> = emptySet()

    /** Keeps the recognizer that asked for a model download alive while the system handles it. */
    private var downloader: SpeechRecognizer? = null

    /** The app's own mic for the recognizer, shared with the wake word: `EXTRA_AUDIO_SOURCE` is API 33+. */
    private val feed: MicFeed? = micFeed.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU }

    /** The session reads the app's mic. */
    private var feedInUse = false

    /** Recognizers (on-device = true) seen ignoring the app's audio in this process. */
    private val feedIgnored = mutableSetOf<Boolean>()

    private val handler = Handler(Looper.getMainLooper())

    override fun isAvailable(): Boolean = defaultAvailable() || onDeviceAvailable()

    override fun start(languageTag: String, endSilenceMs: Long, audioSinceMs: Long?) {
        // A new session for the same utterance keeps the mic recording, so nothing said in between is lost.
        // A new utterance hears the mic from now on, or from just after the wake phrase; while the wake
        // word listens, the mic also holds older audio that must not be sent.
        if (!feedInUse) feed?.dropBefore(audioSinceMs ?: SystemClock.elapsedRealtime())
        endSession()
        val tag = SpeechLanguages.normalize(languageTag) ?: SpeechLanguages.DEFAULT
        listen(++session, tag, endSilenceMs, onDevice = shouldUseOnDevice(tag))
    }

    override fun stop() {
        // With the app's audio, the session ends when and only when that audio ends.
        if (feedInUse && feed?.isAttached == true) closeFeed() else active?.stopListening()
    }

    override fun cancel() {
        endSession()
        closeFeed()
    }

    private fun endSession() {
        session++
        active?.cancel()
        active = null
        feed?.detach()
        handler.removeCallbacksAndMessages(null)
    }

    private fun closeFeed() {
        handler.removeCallbacksAndMessages(null)
        feed?.close()
        feedInUse = false
    }

    override suspend fun supportedLanguages(): RecognitionLanguages? = withContext(Dispatchers.Main.immediate) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@withContext null
        val hasOnDevice = onDeviceAvailable()
        val hasDefault = defaultAvailable()
        val onDevice = if (hasOnDevice) checkSupport(SpeechRecognizer.createOnDeviceSpeechRecognizer(context)) else null
        val default = if (hasDefault) checkSupport(SpeechRecognizer.createSpeechRecognizer(context)) else null
        Log.d(TAG, "recognition support: on-device=${onDevice?.describe()} default=${default?.describe()}")
        // Destroying the checking recognizers can drop the service connection the kept ones share.
        if (active == null) {
            discard(onDevice = true)
            discard(onDevice = false)
        }
        if (onDevice == null && default == null) return@withContext null
        onDevice?.let { onDeviceInstalled = it.installedOnDeviceLanguages.normalized() }
        val parts = listOfNotNull(onDevice, default)
        RecognitionLanguages(
            installedOnDevice = parts.flatMapTo(mutableSetOf()) { it.installedOnDeviceLanguages.normalized() },
            pendingOnDevice = parts.flatMapTo(mutableSetOf()) { it.pendingOnDeviceLanguages.normalized() },
            supportedOnDevice = parts.flatMapTo(mutableSetOf()) { it.supportedOnDeviceLanguages.normalized() },
            online = parts.flatMapTo(mutableSetOf()) { it.onlineLanguages.normalized() },
            complete = (!hasOnDevice || onDevice != null) && (!hasDefault || default != null),
        ).also { installedAnywhere = it.installedOnDevice }
    }

    override fun downloadModel(languageTag: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val recognizer = when {
            onDeviceAvailable() -> SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            defaultAvailable() -> SpeechRecognizer.createSpeechRecognizer(context)
            else -> return
        }
        downloader?.destroy()
        downloader = recognizer
        Log.d(TAG, "model download requested for $languageTag")
        recognizer.triggerModelDownload(recognizerIntent(languageTag))
        onDeviceRefused.remove(SpeechLanguages.normalize(languageTag))
    }

    private fun listen(id: Int, tag: String, endSilenceMs: Long, onDevice: Boolean, retried: Boolean = false) {
        val recognizer = try {
            recognizer(onDevice)
        } catch (e: RuntimeException) {
            Log.w(TAG, "no speech recognizer", e)
            null
        }
        if (recognizer == null) {
            emitEnd(id, SttEvent.Error(SttError.OTHER))
            return
        }
        active = recognizer
        handler.removeCallbacksAndMessages(null)
        val source = if (feed != null && onDevice !in feedIgnored) feed.attach() else null
        feedInUse = source != null
        Log.d(TAG, "listening in $tag (${if (onDevice) "on-device" else "default"} recognizer, ${if (source != null) "app" else "recognizer"} mic)")
        recognizer.setRecognitionListener(SessionListener(id, tag, endSilenceMs, onDevice, retried))
        val intent = recognizerIntent(tag).apply {
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, endSilenceMs)
            if (!onDevice && tag in installedAnywhere) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // iOS `addsPunctuation` (PARITY E1).
                putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
            }
            if (source != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, MicFeed.CHANNELS)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, MicFeed.ENCODING)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, MicFeed.SAMPLE_RATE)
                // One session for the whole utterance, returning finished parts as segments; it ends when the
                // app ends the audio (iOS `endAudio`). Recognizers without segmented sessions end at a pause.
                putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Keep listening across pauses until [endSilenceMs] of silence, returning finished parts as
                // segments. Recognizers without segmented sessions end at their own short pause instead.
                putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
            }
        }
        recognizer.startListening(intent)
    }

    private fun shouldUseOnDevice(tag: String): Boolean {
        if (!onDeviceAvailable() || tag in onDeviceRefused) return false
        if (!defaultAvailable()) return true
        // Not checked yet (or API < 33): try on-device; a refusal moves the session to the default recognizer.
        return onDeviceInstalled?.let { tag in it } ?: true
    }

    private fun recognizer(onDevice: Boolean): SpeechRecognizer? = if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        onDeviceRecognizer ?: SpeechRecognizer.createOnDeviceSpeechRecognizer(context).also { onDeviceRecognizer = it }
    } else if (defaultAvailable()) {
        defaultRecognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { defaultRecognizer = it }
    } else {
        null
    }

    /** After a service error the recognizer may stay stuck; the next session binds a fresh one. */
    private fun discard(onDevice: Boolean) {
        if (onDevice) {
            onDeviceRecognizer?.destroy()
            onDeviceRecognizer = null
        } else {
            defaultRecognizer?.destroy()
            defaultRecognizer = null
        }
        active = null
    }

    private fun defaultAvailable() = SpeechRecognizer.isRecognitionAvailable(context)

    private fun onDeviceAvailable() =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    private fun emitEnd(id: Int, event: SttEvent) {
        if (id != session) return
        session++
        active = null
        // The mic keeps recording for a moment, in case the utterance goes on in a new session.
        feed?.detach()
        handler.removeCallbacksAndMessages(null)
        if (feedInUse) handler.postDelayed(::closeFeed, IDLE_MIC_MS)
        _events.tryEmit(event)
    }

    /** A recognizer that never reads the app's audio records the mic itself; it may not hear while the app does. */
    private fun checkFeedRead(id: Int, onDevice: Boolean) {
        if (id != session || !feedInUse) return
        val stalled = feed?.stalledMs() ?: 0L
        if (stalled < FEED_STALL_MS) return
        Log.d(TAG, "the ${if (onDevice) "on-device" else "default"} recognizer left the app's audio unread for $stalled ms; it uses its own mic from now on")
        feedIgnored += onDevice
        closeFeed()
    }

    private inner class SessionListener(
        private val id: Int,
        private val tag: String,
        private val endSilenceMs: Long,
        private val onDevice: Boolean,
        private val retried: Boolean,
    ) : RecognitionListener {
        private var lastPartial = ""
        private var heard = false

        override fun onReadyForSpeech(params: Bundle?) {
            if (id != session) return
            Log.d(TAG, "ready for speech")
            if (feedInUse) handler.postDelayed({ checkFeedRead(id, onDevice) }, FEED_CHECK_MS)
            _events.tryEmit(SttEvent.Ready)
        }

        override fun onBeginningOfSpeech() {
            if (id != session) return
            Log.d(TAG, "speech began")
            _events.tryEmit(SttEvent.SpeechBegan)
        }

        override fun onRmsChanged(rmsdB: Float) = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() {
            if (id == session) Log.d(TAG, "speech ended")
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (id != session) return
            val text = partialResults.bestText()
            if (text.isBlank()) return
            // Lengths only: the words themselves stay out of the log.
            if (text.length != lastPartial.length) Log.d(TAG, "partial (${text.length} chars)")
            lastPartial = text
            heard = true
            _events.tryEmit(SttEvent.Partial(text))
        }

        override fun onSegmentResults(segmentResults: Bundle) {
            if (id != session) return
            val text = segmentResults.bestText().ifBlank { lastPartial }.trim()
            lastPartial = ""
            Log.d(TAG, "segment (${text.length} chars)")
            if (text.isNotEmpty()) {
                heard = true
                _events.tryEmit(SttEvent.Segment(text))
            }
        }

        override fun onEndOfSegmentedSession() {
            if (id == session) Log.d(TAG, "segmented session ended")
            emitEnd(id, SttEvent.End)
        }

        override fun onResults(results: Bundle?) {
            // Some recognizers return nothing after stopListening(); what was shown is what the user said.
            val text = results.bestText().ifBlank { lastPartial }.trim()
            if (id == session) Log.d(TAG, "final result (${text.length} chars)")
            emitEnd(id, SttEvent.Final(text))
        }

        override fun onError(error: Int) {
            if (id != session) return
            Log.d(TAG, "recognizer error $error (${if (onDevice) "on-device" else "default"}, $tag)")
            if (onDevice && error in LANGUAGE_ERRORS && defaultAvailable()) {
                // The on-device recognizer lacks this language: use the default one for it from now on.
                onDeviceRefused += tag
                listen(id, tag, endSilenceMs, onDevice = false)
                return
            }
            if (error in SERVICE_ERRORS) {
                discard(onDevice)
                if (!retried && !heard) {
                    // The service went away before hearing anything: once more with a fresh connection.
                    listen(id, tag, endSilenceMs, onDevice, retried = true)
                    return
                }
            }
            emitEnd(id, SttEvent.Error(sttError(error)))
        }

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun checkSupport(recognizer: SpeechRecognizer): RecognitionSupport? = try {
        withTimeoutOrNull(SUPPORT_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                recognizer.checkRecognitionSupport(
                    recognizerIntent(SpeechLanguages.DEFAULT),
                    context.mainExecutor,
                    object : RecognitionSupportCallback {
                        override fun onSupportResult(recognitionSupport: RecognitionSupport) {
                            if (continuation.isActive) continuation.resume(recognitionSupport)
                        }

                        override fun onError(error: Int) {
                            Log.d(TAG, "recognition support check failed: $error")
                            if (continuation.isActive) continuation.resume(null)
                        }
                    },
                )
            }
        }
    } finally {
        recognizer.destroy()
    }

    private fun recognizerIntent(languageTag: String) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
    }

    private companion object {
        const val TAG = "VisionClaude"
        const val SUPPORT_TIMEOUT_MS = 5_000L

        /** After the recognizer is ready, when to check that it reads the app's audio. */
        const val FEED_CHECK_MS = 1_500L

        /** The pipe holds about 2 s of audio; full for this long means nobody reads it. */
        const val FEED_STALL_MS = 1_000L

        /** How long the mic keeps recording after a session ends, waiting for the next one. */
        const val IDLE_MIC_MS = 3_000L

        // Error codes newer than minSdk are plain ints: older recognizers never send them.
        @SuppressLint("InlinedApi")
        val LANGUAGE_ERRORS = setOf(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)

        @SuppressLint("InlinedApi")
        val SERVICE_ERRORS = setOf(
            SpeechRecognizer.ERROR_CLIENT,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
        )

        fun Bundle?.bestText(): String =
            this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()

        fun List<String>.normalized(): Set<String> = mapNotNullTo(mutableSetOf(), SpeechLanguages::normalize)

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        fun RecognitionSupport.describe() =
            "installed=$installedOnDeviceLanguages pending=$pendingOnDeviceLanguages " +
                "supported=$supportedOnDeviceLanguages online=$onlineLanguages"
    }
}

/** PARITY E7: what the session tells the user. "Nothing heard" is not an error for the user. */
internal fun sttError(code: Int): SttError = when (code) {
    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SttError.NO_SPEECH
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SttError.NO_PERMISSION
    SpeechRecognizer.ERROR_AUDIO -> SttError.AUDIO
    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> SttError.NETWORK
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> SttError.BUSY
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> SttError.LANGUAGE_UNAVAILABLE
    SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> SttError.SERVER
    else -> SttError.OTHER
}
