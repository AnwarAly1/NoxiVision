package com.noxideus.visionclaude.media.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import com.noxideus.visionclaude.core.model.AudioInterruption
import com.noxideus.visionclaude.core.model.AudioRouter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Audio focus, call detection and the glasses' mic (ARCHITECTURE.md §6.5, PARITY G1–G4, G6).
 *
 * - Listening holds exclusive transient focus, so music pauses while the mic is open.
 * - Speaking holds transient focus that ducks other audio (iOS `.duckOthers`).
 * - A call (audio mode ringtone or call, API 31+) or a lost focus is an interruption:
 *   the session stops listening and speaking (iOS `audioInterruptionBegan`). While
 *   listening, a short focus loss counts only when the audio mode shows a call: a
 *   recognizer that records the mic itself takes transient focus (Google's does).
 *   Calls need no phone-state permission this way.
 * - Glasses mode (API 31+, Meta's Android recipe): `MODE_IN_COMMUNICATION` and the glasses'
 *   Bluetooth hands-free device as the communication device, so their mic is used. Replies
 *   play over A2DP instead (`MODE_NORMAL`), as iOS switches to `.playback`: the glasses
 *   cannot do both profiles at once. The app's own `MODE_IN_COMMUNICATION` is not a call.
 *   On API 29–30 the phone mic stays in use **Δ**.
 *
 * Main thread only.
 */
@Singleton
class AndroidAudioRouter @Inject constructor(
    @ApplicationContext context: Context,
    private val micRoute: MicRoute,
) : AudioRouter {

    private enum class Use { NONE, LISTENING, SPEAKING }

    private val audioManager: AudioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private val _interruptions = MutableSharedFlow<AudioInterruption>(extraBufferCapacity = 8)
    override val interruptions: Flow<AudioInterruption> = _interruptions.asSharedFlow()

    /** Read on the thread that delivers focus changes. */
    @Volatile
    private var use = Use.NONE
    private var request: AudioFocusRequest? = null

    /** Glasses mode: route the mic to the glasses whenever they are there. */
    private var preferBluetooth = false

    /** This app set `MODE_IN_COMMUNICATION`; when it last changed the mode (the listener runs later). */
    private var ownCommunication = false
    private var ownModeChangeAt = 0L

    private val retries = mutableListOf<Runnable>()

    /** Same usage as the reply players (AndroidSpeechOutput): the media volume. */
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    /** One listener for every request, so a new request replaces the old one in the focus stack. */
    private val focusListener = AudioManager.OnAudioFocusChangeListener(::onFocusChange)

    /** PARITY G3: glasses that connect get the mic; glasses that go away give it back to the phone. */
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            if (preferBluetooth && use != Use.SPEAKING && addedDevices.any { it.type in GlassesMicPicker.types }) {
                Log.d(TAG, "Bluetooth mic connected")
                routeToGlasses()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            val current = micRoute.preferredInput ?: return
            if (removedDevices.none { it.id == current.id || (it.type == current.type && it.address == current.address) }) return
            Log.d(TAG, "Bluetooth mic gone: back to the phone mic")
            clearRoute()
            if (preferBluetooth && use != Use.SPEAKING) routeToGlasses()
        }
    }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.addOnModeChangedListener(context.mainExecutor) { mode ->
                val own = mode == AudioManager.MODE_IN_COMMUNICATION &&
                    (ownCommunication || SystemClock.elapsedRealtime() - ownModeChangeAt < OWN_MODE_GRACE_MS)
                if (mode in CALL_MODES && !own) {
                    Log.d(TAG, "audio mode $mode: call")
                    _interruptions.tryEmit(AudioInterruption.CALL)
                }
            }
        }
        audioManager.registerAudioDeviceCallback(deviceCallback, handler)
    }

    override fun setPreferBluetoothMic(prefer: Boolean) {
        if (preferBluetooth == prefer) return
        preferBluetooth = prefer
        cancelRetries()
        if (prefer) {
            routeToGlasses()
            // PARITY G6: iOS sets the mic route again at 0.5, 1.5 and 3 s after switching to the glasses.
            RETRY_DELAYS_MS.forEach { delayMs ->
                val retry = Runnable { if (preferBluetooth && use != Use.SPEAKING) routeToGlasses() }
                retries += retry
                handler.postDelayed(retry, delayMs)
            }
        } else {
            clearRoute()
        }
    }

    override fun enterListening() {
        use = Use.LISTENING
        if (preferBluetooth) routeToGlasses()
        requestFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
    }

    override fun enterSpeaking() {
        use = Use.SPEAKING
        // Replies play over A2DP, which the hands-free link excludes.
        clearRoute()
        requestFocus(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
    }

    override fun release() {
        use = Use.NONE
        request?.let(audioManager::abandonAudioFocusRequest)
        request = null
    }

    /** Makes the glasses' Bluetooth mic the communication device, if one is connected. */
    private fun routeToGlasses() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val device = GlassesMicPicker.pick(audioManager.availableCommunicationDevices) {
            MicCandidate(it.type, it.productName?.toString().orEmpty())
        }
        if (device == null) {
            Log.d(TAG, "no Bluetooth mic: the phone mic stays")
            return
        }
        if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
            ownCommunication = true
            ownModeChangeAt = SystemClock.elapsedRealtime()
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        }
        ownCommunication = true
        if (audioManager.communicationDevice?.id != device.id) {
            val ok = audioManager.setCommunicationDevice(device)
            Log.d(TAG, "Bluetooth mic route (type ${device.type}): $ok")
            if (!ok) return
        }
        micRoute.set(inputFor(device))
    }

    /** Back to `MODE_NORMAL` and the default route, if this app had changed them. */
    private fun clearRoute() {
        micRoute.set(null)
        if (!ownCommunication) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) audioManager.clearCommunicationDevice()
        ownModeChangeAt = SystemClock.elapsedRealtime()
        audioManager.mode = AudioManager.MODE_NORMAL
        ownCommunication = false
        Log.d(TAG, "Bluetooth mic route cleared")
    }

    /** The input side of a Bluetooth communication device (same type and address). */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun inputFor(output: AudioDeviceInfo): AudioDeviceInfo? =
        audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == output.type && it.address == output.address }

    private fun cancelRetries() {
        retries.forEach(handler::removeCallbacks)
        retries.clear()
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
                current == Use.SPEAKING || (current == Use.LISTENING && audioManager.mode in CALL_MODES && !ownCommunication)
            // A notification sound: keep going.
            else -> false
        }
        if (interrupted) _interruptions.tryEmit(AudioInterruption.FOCUS_LOST)
    }

    private companion object {
        const val TAG = "VisionClaude"

        /** PARITY G6. */
        val RETRY_DELAYS_MS = listOf(500L, 1_500L, 3_000L)

        /** The mode listener reports the app's own change a little later. */
        const val OWN_MODE_GRACE_MS = 1_000L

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
