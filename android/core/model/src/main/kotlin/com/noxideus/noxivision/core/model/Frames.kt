package com.noxideus.noxivision.core.model

import kotlinx.coroutines.flow.StateFlow

/** Why a frame source cannot deliver frames (shown to the user; PARITY C8). */
enum class FrameError {
    /** The device has no usable back camera. */
    NO_CAMERA,

    /** Another app is using the camera. */
    IN_USE,

    /** A device policy or the system disabled the camera. */
    DISABLED,

    /** Do Not Disturb blocks the camera on some devices. */
    DO_NOT_DISTURB,

    OTHER,

    // Glasses (PARITY H10, iOS `RayBanManager` wording).

    /** The app is not registered with Meta AI yet. */
    GLASSES_NOT_REGISTERED,

    /** No glasses in reach: off, folded, or not paired. */
    GLASSES_NOT_FOUND,

    /** The glasses went away during the session. */
    GLASSES_DISCONNECTED,

    /** Camera access for this app was refused in Meta AI. */
    GLASSES_PERMISSION_DENIED,

    GLASSES_HINGES_CLOSED,
    GLASSES_HOT,
    GLASSES_BATTERY_LOW,
    GLASSES_TIMEOUT,

    /** The video stream broke and could not be decoded or restarted. */
    GLASSES_STREAM_FAILED,

    /** The glasses' firmware is too old for this app: Meta AI's firmware update fixes it. */
    GLASSES_UPDATE_REQUIRED,

    /**
     * This app's part on the glasses (DAT's integration, set up per app version in Meta AI)
     * needs an update: Meta AI's App connections page, not the firmware update.
     */
    GLASSES_APP_UPDATE_REQUIRED,

    /** The glasses no longer support this build's SDK: only a newer Noxi Vision fixes it. */
    GLASSES_SDK_OUTDATED,

    /** Meta AI is not installed on this phone. */
    GLASSES_META_AI_MISSING,

    /** The Nearby devices (Bluetooth) permission is missing. */
    GLASSES_BLUETOOTH_DENIED,

    /** Any other SDK failure. */
    GLASSES_SDK_ERROR,
}

/** iOS `FrameSourceStatus` (PARITY C8). */
sealed interface FrameSourceStatus {
    data object Disconnected : FrameSourceStatus

    data object Connecting : FrameSourceStatus

    data object Connected : FrameSourceStatus

    data class Error(val error: FrameError) : FrameSourceStatus
}

/**
 * Capture settings (PARITY C3, C4, J4): one JPEG every [frameIntervalMs] at
 * [jpegQuality] percent. Defaults are the iOS defaults (1.0 s, 0.85).
 */
data class FrameConfig(
    val frameIntervalMs: Long = DEFAULT_FRAME_INTERVAL_MS,
    val jpegQuality: Int = DEFAULT_JPEG_QUALITY,
) {
    /** Clamped to the ranges the settings screen offers. */
    fun coerced(): FrameConfig = FrameConfig(
        frameIntervalMs = frameIntervalMs.coerceIn(FRAME_INTERVAL_RANGE_MS),
        jpegQuality = jpegQuality.coerceIn(JPEG_QUALITY_RANGE),
    )

    companion object {
        const val DEFAULT_FRAME_INTERVAL_MS = 1_000L
        const val DEFAULT_JPEG_QUALITY = 85

        /** iOS slider: 0.5 to 5.0 s, step 0.5 s. */
        val FRAME_INTERVAL_RANGE_MS = 500L..5_000L
        const val FRAME_INTERVAL_STEP_MS = 500L

        /** iOS slider: 0.1 to 1.0, step 0.1. Android uses step 5 so the 85 default is a slider position. */
        val JPEG_QUALITY_RANGE = 10..100
        const val JPEG_QUALITY_STEP = 5
    }
}

/**
 * Where frames come from: the phone camera or the glasses (iOS `FrameSource`,
 * ARCHITECTURE.md §6.1).
 */
interface FrameSource {
    val type: FrameSourceType
    val status: StateFlow<FrameSourceStatus>

    /** Starts capturing. If already running, applies [config] without restarting. */
    suspend fun start(config: FrameConfig)

    /** Stops capturing and drops the last frame, so a stale frame is never sent later. */
    suspend fun stop()

    /** The latest JPEG, kept until a newer one replaces it (iOS `consumeFrame`); null if none. */
    fun latestJpeg(): ByteArray?
}
