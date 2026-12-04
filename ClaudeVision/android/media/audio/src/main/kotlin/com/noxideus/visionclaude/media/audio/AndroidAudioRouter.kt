package com.noxideus.visionclaude.media.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.util.Log
import com.noxideus.visionclaude.core.model.AudioInterruption
import com.noxideus.visionclaude.core.model.AudioRouter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Audio focus and call detection for the phone path (ARCHITECTURE.md §6.5, PARITY G1, G4).
 * The glasses' Bluetooth routing is added in Phase 6.
 *
 * - Listening holds exclusive transient focus, so music pauses while the mic is open.
 * - Speaking holds transient focus that ducks other audio (iOS `.duckOthers`).
 * - A call (audio mode ringtone or call, API 31+) or a lost focus is an interruption:
 *   the session stops listening and speaking (iOS `audioInterruptionBegan`). While
 *   listening, a short focus loss counts only when the audio mode shows a call: a
 *   recognizer that records the mic itself takes transient focus (Google's does).
 *   Calls need no phone-state permission this way.
 */
@Singleton
class AndroidAudioRouter @Inject constructor(
    @ApplicationContext context: Context,
) : AudioRouter {

    private enum class Use { NONE, LISTENING, SPEAKING }

    private val audioManager: AudioManager = context.getSystemService(AudioManager::class.java)

    private val _interruptions = MutableSharedFlow<AudioInterruption>(extraBufferCapacity = 8)
    override val interruptions: Flow<AudioInterruption> = _interruptions.asSharedFlow()

    /** Read on the thread that delivers focus changes. */
    @Volatile
    private var use = Use.NONE
    private var request: AudioFocusRequest? = null

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANT)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** One listener for every request, so a new request replaces the old one in the focus stack. */
    private val focusListener = AudioManager.OnAudioFocusChangeListener(::onFocusChange)

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Phase 6 sets MODE_IN_COMMUNICATION itself for the glasses' mic; it must ignore its own change then.
            audioManager.addOnModeChangedListener(context.mainExecutor) { mode ->
                if (mode in CALL_MODES) {
                    Log.d(TAG, "audio mode $mode: call")
                    _interruptions.tryEmit(AudioInterruption.CALL)
                }
            }
        }
    }

    override fun enterListening() {
        use = Use.LISTENING
        requestFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
    }

    override fun enterSpeaking() {
        use = Use.SPEAKING
        requestFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
    }

    override fun release() {
        use = Use.NONE
        request?.let(audioManager::abandonAudioFocusRequest)
        request = null
    }

    private fun requestFocus(gain: Int) {
        val next = AudioFocusRequest.Builder(gain)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        val result = audioManager.requestAudioFocus(next)
        Log.d(TAG, "audio focus request $gain: $result")
        request = next
    }

    private fun onFocusChange(change: Int) {
        val current = use
        Log.d(TAG, "audio focus change $change while $current")
        val interrupted = when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> current != Use.NONE
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ->
                current == Use.SPEAKING || (current == Use.LISTENING && audioManager.mode in CALL_MODES)
            // A notification sound: keep going.
            else -> false
        }
        if (interrupted) _interruptions.tryEmit(AudioInterruption.FOCUS_LOST)
    }

    private companion object {
        const val TAG = "VisionClaude"

        // Constants newer than minSdk are plain ints: on older phones those modes never occur.
        @SuppressLint("InlinedApi")
        val CALL_MODES = setOf(
            AudioManager.MODE_RINGTONE,
            AudioManager.MODE_IN_CALL,
            AudioManager.MODE_IN_COMMUNICATION,
            AudioManager.MODE_CALL_SCREENING,
            AudioManager.MODE_CALL_REDIRECT,
            AudioManager.MODE_COMMUNICATION_REDIRECT,
        )
    }
}
