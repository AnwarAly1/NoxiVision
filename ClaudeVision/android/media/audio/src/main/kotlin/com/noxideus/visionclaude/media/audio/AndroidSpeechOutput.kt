package com.noxideus.visionclaude.media.audio

import android.content.Context
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.noxideus.visionclaude.core.model.ApplicationScope
import com.noxideus.visionclaude.core.model.SettingsRepository
import com.noxideus.visionclaude.core.model.SpeechItem
import com.noxideus.visionclaude.core.model.SpeechLanguages
import com.noxideus.visionclaude.core.model.SpeechNotice
import com.noxideus.visionclaude.core.model.SpeechOutput
import com.noxideus.visionclaude.core.network.ElevenLabsClient
import com.noxideus.visionclaude.core.network.ElevenLabsResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * The reply voice (ARCHITECTURE.md §6.4, PARITY F1–F7): one ordered queue.
 *
 * - [SpeechItem.RemoteAudio]: the server's MP3, streamed by ExoPlayer. If it cannot be
 *   played, its text is spoken instead.
 * - [SpeechItem.Text]: ElevenLabs when the app has a key (the MP3 plays in ExoPlayer);
 *   on any failure, or without a key, the system `TextToSpeech` in the speech language.
 *
 * Audio focus belongs to [AndroidAudioRouter], so ExoPlayer does not handle it.
 * Runs on the main thread ([ApplicationScope]); stopping is synchronous, so a new
 * reply queued right after [stopAll] is never cut off by the old one's cleanup.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Singleton
class AndroidSpeechOutput @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val elevenLabs: ElevenLabsClient,
    private val client: OkHttpClient,
    @param:ApplicationScope private val scope: CoroutineScope,
) : SpeechOutput {

    private val _speaking = MutableStateFlow(false)
    override val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    private val _notices = MutableSharedFlow<SpeechNotice>(extraBufferCapacity = 8)
    override val notices: Flow<SpeechNotice> = _notices.asSharedFlow()

    private val queue = ArrayDeque<SpeechItem>()
    private var worker: Job? = null

    private val player: ExoPlayer by lazy {
        val dataSources = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(client))
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSources))
            .setAudioAttributes(
                // Media usage: replies follow the media volume the volume keys set. The assistant volume can sit
                // at 0 on a phone (it did on the S26) with no slider for it, which played every reply silent.
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(),
                false,
            )
            .build()
    }

    private var tts: TextToSpeech? = null
    private var ttsReady: CompletableDeferred<Boolean>? = null
    private var ttsLocale: Locale? = null
    private val utterances = ConcurrentHashMap<String, (Boolean) -> Unit>()
    private var utteranceSeq = 0

    /** Languages already reported as missing from the system voice in this process (one notice each). */
    private val fallbackReported = mutableSetOf<String>()

    override fun enqueue(item: SpeechItem) {
        queue.addLast(item)
        _speaking.value = true
        if (worker?.isActive != true) worker = scope.launch { drain() }
    }

    override fun stopAll() {
        queue.clear()
        // Cancelling runs the playing step's cancellation handler now, which stops the engine.
        worker?.cancel()
        worker = null
        _speaking.value = false
    }

    private suspend fun drain() {
        while (true) {
            val item = queue.removeFirstOrNull() ?: break
            try {
                play(item)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "could not speak a reply", e)
            }
        }
        _speaking.value = false
    }

    private suspend fun play(item: SpeechItem) {
        when (item) {
            is SpeechItem.RemoteAudio -> {
                Log.d(TAG, "playing server audio")
                if (!playUri(item.url)) speakText(item.text)
            }
            is SpeechItem.Text -> speakText(item.text)
        }
    }

    private suspend fun speakText(text: String) {
        if (text.isBlank()) return
        val voice = settings.current().elevenLabs
        if (voice.enabled) {
            when (val result = elevenLabs.synthesize(voice.apiKey, voice.voiceId, text)) {
                is ElevenLabsResult.Audio -> {
                    val file = withContext(Dispatchers.IO) {
                        File(context.cacheDir, "tts").apply { mkdirs() }.resolve("elevenlabs.mp3").apply { writeBytes(result.mp3) }
                    }
                    Log.d(TAG, "playing ElevenLabs audio (${result.mp3.size} B)")
                    if (playUri(Uri.fromFile(file).toString())) return
                    _notices.tryEmit(SpeechNotice.ElevenLabsFailed(httpCode = null))
                }
                is ElevenLabsResult.Failed -> {
                    Log.w(TAG, "ElevenLabs failed: ${result.httpCode ?: "no answer"}")
                    _notices.tryEmit(SpeechNotice.ElevenLabsFailed(result.httpCode))
                }
            }
        }
        if (!speakWithSystemVoice(text)) _notices.tryEmit(SpeechNotice.NoVoice)
    }

    /** Plays [uri] to the end. False if it could not be played. */
    private suspend fun playUri(uri: String): Boolean = suspendCancellableCoroutine { continuation ->
        val player = player
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) finish(true)
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "playback failed (${error.errorCode})", error)
                finish(false)
            }

            fun finish(played: Boolean) {
                player.removeListener(this)
                if (continuation.isActive) continuation.resume(played)
            }
        }
        continuation.invokeOnCancellation {
            player.removeListener(listener)
            player.stop()
            player.clearMediaItems()
        }
        player.addListener(listener)
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.play()
    }

    // ---------------------------------------------------------------------------------------
    // System voice (PARITY F6)
    // ---------------------------------------------------------------------------------------

    private suspend fun speakWithSystemVoice(text: String): Boolean {
        val engine = systemEngine() ?: return false
        useLanguage(engine, settings.current().speech.languageTag)
        Log.d(TAG, "speaking with the system voice in $ttsLocale")
        val parts = SystemVoice.chunks(text, TextToSpeech.getMaxSpeechInputLength() - 1)
        return parts.all { speakPart(engine, it) }
    }

    private suspend fun systemEngine(): TextToSpeech? {
        val ready = ttsReady ?: CompletableDeferred<Boolean>().also { deferred ->
            ttsReady = deferred
            tts = TextToSpeech(context) { status -> deferred.complete(status == TextToSpeech.SUCCESS) }.apply {
                setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                setOnUtteranceProgressListener(progress)
            }
        }
        if (withTimeoutOrNull(TTS_INIT_TIMEOUT_MS) { ready.await() } == true) return tts
        // No engine, or it failed to start: try again with the next reply.
        Log.w(TAG, "no system text-to-speech engine")
        tts?.shutdown()
        tts = null
        ttsReady = null
        ttsLocale = null
        return null
    }

    /** The speech language if the engine has it, else en-US with a notice; then the best installed voice. */
    private fun useLanguage(engine: TextToSpeech, languageTag: String) {
        val wanted = Locale.forLanguageTag(languageTag)
        val locale = if (engine.isLanguageAvailable(wanted) >= TextToSpeech.LANG_AVAILABLE) {
            wanted
        } else {
            if (languageTag != SpeechLanguages.DEFAULT && fallbackReported.add(languageTag)) {
                _notices.tryEmit(SpeechNotice.SystemVoiceFallback(languageTag))
            }
            Locale.US
        }
        if (locale == ttsLocale) return
        engine.setLanguage(locale)
        val voices = engine.voices.orEmpty()
        SystemVoice.best(voices.map { it.info() }, locale)?.let { best ->
            voices.firstOrNull { it.name == best.name }?.let(engine::setVoice)
        }
        ttsLocale = locale
    }

    private suspend fun speakPart(engine: TextToSpeech, text: String): Boolean = suspendCancellableCoroutine { continuation ->
        val id = "vc-${++utteranceSeq}"
        utterances[id] = { done -> if (continuation.isActive) continuation.resume(done) }
        continuation.invokeOnCancellation {
            utterances.remove(id)
            engine.stop()
        }
        if (engine.speak(text, TextToSpeech.QUEUE_ADD, null, id) != TextToSpeech.SUCCESS) {
            utterances.remove(id)
            continuation.resume(false)
        }
    }

    /** Called on a binder thread. */
    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) = Unit

        override fun onDone(utteranceId: String) {
            utterances.remove(utteranceId)?.invoke(true)
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String) {
            utterances.remove(utteranceId)?.invoke(false)
        }

        override fun onError(utteranceId: String, errorCode: Int) {
            Log.w(TAG, "system voice error $errorCode")
            utterances.remove(utteranceId)?.invoke(false)
        }

        override fun onStop(utteranceId: String, interrupted: Boolean) {
            utterances.remove(utteranceId)?.invoke(false)
        }
    }

    private fun Voice.info() = VoiceInfo(
        name = name,
        locale = locale,
        quality = quality,
        needsNetwork = isNetworkConnectionRequired,
        notInstalled = TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED in features.orEmpty(),
    )

    private companion object {
        const val TAG = "VisionClaude"
        const val TTS_INIT_TIMEOUT_MS = 5_000L
    }
}
