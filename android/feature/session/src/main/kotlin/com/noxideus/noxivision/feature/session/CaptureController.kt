package com.noxideus.noxivision.feature.session

import android.util.Log
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.ApplicationScope
import com.noxideus.noxivision.core.model.CameraCapture
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSource
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.Gallery
import com.noxideus.noxivision.core.model.GalleryVideo
import com.noxideus.noxivision.core.model.GlassesCapture
import com.noxideus.noxivision.core.model.GlassesFrames
import com.noxideus.noxivision.core.model.GlassesManager
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.PhotoCapture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** What the session does for a capture: run the glasses' camera while one waits or records. */
interface CameraHold {
    /** The glasses' camera must run (and be the source): a photo waits for it, or a video records. */
    val glassesWanted: StateFlow<Boolean>

    /** No captures (tests). */
    object None : CameraHold {
        override val glassesWanted: StateFlow<Boolean> = MutableStateFlow(false)
    }
}

/**
 * Photos and videos for the assistant (take_photo, record_video; ARCHITECTURE.md §6.8), saved in
 * the phone's gallery. The glasses when they are connected, as Meta's own capture: the session
 * makes them the source and keeps their camera running while a photo waits or a video records,
 * even in wake mode between conversations ([glassesWanted]). Without the glasses, a photo is the
 * phone camera's latest picture, which it has only with the app on screen. Videos need the glasses.
 */
@Singleton
class CaptureController @Inject constructor(
    private val glassesCapture: GlassesCapture,
    @param:GlassesFrames private val glassesFrames: FrameSource,
    private val phoneFrames: FrameSource,
    private val glasses: GlassesManager,
    private val permissions: PermissionChecker,
    private val gallery: Gallery,
    @param:ApplicationScope private val scope: CoroutineScope,
) : CameraCapture, CameraHold {

    /** Reasons the glasses must run now: photos waiting, and the recording. */
    private val holds = MutableStateFlow(0)
    private val _glassesWanted = MutableStateFlow(false)
    override val glassesWanted: StateFlow<Boolean> = _glassesWanted.asStateFlow()

    private var video: GalleryVideo? = null
    private var videoStopJob: Job? = null

    init {
        scope.launch { holds.collect { _glassesWanted.value = it > 0 } }
        // The glasses ended the recording (taken off, folded, gone): what was written is kept.
        scope.launch {
            glassesCapture.recording.drop(1).collect { recording -> if (!recording && video != null) finishVideo() }
        }
    }

    /** Glasses registered, connected, and Nearby devices allowed: they can be the source. */
    private fun glassesUsable(): Boolean {
        val info = glasses.info.value
        return info.registration == GlassesRegistration.REGISTERED && info.deviceConnected &&
            permissions.isGranted(AppPermission.BLUETOOTH)
    }

    override suspend fun takePhoto(): ActionOutcome {
        if (glassesUsable()) return glassesPhoto()
        val frame = phoneFrames.latestJpeg().takeIf { phoneFrames.status.value == FrameSourceStatus.Connected }
            ?: return ActionOutcome(
                false,
                "No camera can take it: the glasses are not connected, and the phone's camera runs only with Noxi Vision on screen.",
            )
        val name = gallery.savePhoto(frame, "image/jpeg") ?: return ActionOutcome(false, "The photo could not be saved on the phone.")
        Log.d(TAG, "photo from the phone saved")
        return ActionOutcome(true, "Photo taken with the phone's camera (the glasses are not connected) and saved in the gallery, Pictures/Noxi Vision ($name).")
    }

    private suspend fun glassesPhoto(): ActionOutcome {
        hold(true)
        try {
            if (!awaitGlassesStreaming()) return glassesNotReady()
            var taken = glassesCapture.capturePhoto()
            // The stream may have just started: a second try a moment later.
            if (taken is PhotoCapture.Failed) {
                Log.w(TAG, "glasses photo failed once: ${taken.reason}")
                delay(PHOTO_RETRY_MS)
                taken = glassesCapture.capturePhoto()
            }
            return when (taken) {
                is PhotoCapture.Failed -> ActionOutcome(false, "The glasses did not take the photo (${taken.reason}).")
                is PhotoCapture.Taken -> {
                    val name = gallery.savePhoto(taken.bytes, taken.mimeType)
                        ?: return ActionOutcome(false, "The glasses took the photo, but it could not be saved on the phone.")
                    Log.d(TAG, "photo from the glasses saved (${taken.mimeType})")
                    ActionOutcome(true, "Photo taken with the glasses and saved in the gallery, Pictures/Noxi Vision ($name).")
                }
            }
        } finally {
            hold(false)
        }
    }

    override suspend fun startVideo(seconds: Int): ActionOutcome {
        if (video != null) return ActionOutcome(false, "A video is already recording; stop it first.")
        if (!glassesUsable()) return ActionOutcome(false, "Videos are recorded with the glasses, and they are not connected.")
        hold(true)
        var started = false
        try {
            if (!awaitGlassesStreaming()) return glassesNotReady()
            val file = gallery.newVideo() ?: return ActionOutcome(false, "No room for a video could be made on the phone.")
            if (!glassesCapture.startRecording(file.fd)) {
                file.discard()
                return glassesNotReady()
            }
            video = file
            started = true
            videoStopJob = scope.launch {
                delay(seconds * 1_000L)
                Log.d(TAG, "video: its $seconds s are up")
                finishVideo()
            }
            return ActionOutcome(true, "Recording with the glasses: it stops by itself after $seconds seconds, or when asked to stop, and goes into the gallery.")
        } finally {
            // The hold stays for the recording; finishVideo lets it go.
            if (!started) hold(false)
        }
    }

    override suspend fun stopVideo(): ActionOutcome {
        if (video == null) return ActionOutcome(false, "No video is recording.")
        return finishVideo()
    }

    /** Ends the recording, keeps the file when anything was written, and lets the glasses rest. */
    private suspend fun finishVideo(): ActionOutcome {
        val file = video ?: return ActionOutcome(false, "No video is recording.")
        video = null
        videoStopJob?.cancel()
        videoStopJob = null
        val ms = glassesCapture.stopRecording()
        hold(false)
        if (ms <= 0) {
            file.discard()
            return ActionOutcome(false, "The glasses sent no video to record (their stream stopped).")
        }
        file.publish()
        Log.d(TAG, "video saved: ${ms / 1000} s")
        return ActionOutcome(true, "Video stopped (${(ms + 500) / 1000} s) and saved in the gallery, Movies/Noxi Vision (${file.name}).")
    }

    private fun hold(on: Boolean) = holds.update { (it + if (on) 1 else -1).coerceAtLeast(0) }

    /** The glasses stream: their first frame takes 3 to 4 s from cold. */
    private suspend fun awaitGlassesStreaming(): Boolean =
        withTimeoutOrNull(GLASSES_WAIT_MS) { glassesFrames.status.first { it == FrameSourceStatus.Connected } } != null

    private fun glassesNotReady(): ActionOutcome {
        val error = (glassesFrames.status.value as? FrameSourceStatus.Error)?.error
        val why = error?.let { UPDATE_ADVICE[it] ?: "(${it.name.lowercase().replace('_', ' ')})" }
        return ActionOutcome(false, "The glasses' camera did not start${why?.let { " $it" }.orEmpty()}.")
    }

    private companion object {
        const val TAG = "NoxiVision"
        const val GLASSES_WAIT_MS = 20_000L
        const val PHOTO_RETRY_MS = 1_000L

        /** Meta's version guide: each update is done somewhere else, so the assistant says where. */
        val UPDATE_ADVICE = mapOf(
            FrameError.GLASSES_APP_UPDATE_REQUIRED to
                "because Noxi Vision's part on the glasses needs an update. This is not the glasses' software update: " +
                "in the Meta AI app, App connections, update Noxi Vision; the Update in Meta AI button on Noxi Vision's screen opens it",
            FrameError.GLASSES_UPDATE_REQUIRED to
                "because the glasses' software needs an update in the Meta AI app; the Update in Meta AI button on Noxi Vision's screen opens it",
            FrameError.GLASSES_SDK_OUTDATED to
                "because this version of Noxi Vision is too old for the glasses; a newer Noxi Vision has to be installed",
        )
    }
}
