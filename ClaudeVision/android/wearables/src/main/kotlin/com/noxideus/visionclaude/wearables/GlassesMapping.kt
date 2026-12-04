package com.noxideus.visionclaude.wearables

import com.meta.wearable.dat.camera.types.StreamError
import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.core.types.DeviceSessionError
import com.meta.wearable.dat.core.types.PermissionError
import com.meta.wearable.dat.core.types.RegistrationError
import com.meta.wearable.dat.core.types.RegistrationState
import com.noxideus.visionclaude.core.model.FrameError
import com.noxideus.visionclaude.core.model.GlassesRegistration
import com.noxideus.visionclaude.core.model.GlassesRegistrationProblem

/** DAT values → the app's model (PARITY H2, H9, H10). Pure, so they are unit-tested. */

internal fun RegistrationState.toModel(): GlassesRegistration = when (this) {
    RegistrationState.UNAVAILABLE -> GlassesRegistration.UNAVAILABLE
    RegistrationState.AVAILABLE -> GlassesRegistration.NOT_REGISTERED
    RegistrationState.REGISTERING -> GlassesRegistration.REGISTERING
    RegistrationState.REGISTERED -> GlassesRegistration.REGISTERED
    RegistrationState.UNREGISTERING -> GlassesRegistration.UNREGISTERING
}

/** A finished registration or unregistration makes the last problem stale. */
internal fun GlassesRegistration.clearsProblem(): Boolean = this == GlassesRegistration.REGISTERED

/** Null for the "already done" outcomes, which need no notice. */
internal fun RegistrationError.toProblem(): GlassesRegistrationProblem? = when (this) {
    RegistrationError.META_AI_NOT_INSTALLED -> GlassesRegistrationProblem.META_AI_MISSING
    RegistrationError.UNAUTHORIZED -> GlassesRegistrationProblem.UNAUTHORIZED
    RegistrationError.FAILED_TO_REGISTER,
    RegistrationError.FAILED_TO_UNREGISTER,
    RegistrationError.UNKNOWN,
    -> GlassesRegistrationProblem.FAILED
    RegistrationError.ALREADY_REGISTERED, RegistrationError.ALREADY_UNREGISTERED -> null
}

/** How the stream's state shows (PARITY H9): streaming is connected, a stopped stream is disconnected. */
internal enum class StreamPhase { ACTIVE, STREAMING, ENDED }

internal fun StreamState.phase(): StreamPhase = when (this) {
    StreamState.STREAMING -> StreamPhase.STREAMING
    StreamState.STARTING, StreamState.STARTED, StreamState.PAUSED, StreamState.STOPPING -> StreamPhase.ACTIVE
    StreamState.STOPPED, StreamState.CLOSED -> StreamPhase.ENDED
}

/** iOS error wording (PARITY H10). Null for `STREAM_ERROR`, which Meta documents as informational. */
internal fun StreamError.toFrameError(): FrameError? = when (this) {
    StreamError.STREAM_ERROR -> null
    StreamError.CRITICAL_STREAM_ERROR -> FrameError.GLASSES_STREAM_FAILED
    StreamError.HINGE_CLOSED -> FrameError.GLASSES_HINGES_CLOSED
    StreamError.PERMISSIONS_DENIED -> FrameError.GLASSES_PERMISSION_DENIED
    StreamError.THERMAL_HOT -> FrameError.GLASSES_HOT
    StreamError.BATTERY_LOW, StreamError.PEAK_POWER_LIMIT -> FrameError.GLASSES_BATTERY_LOW
    StreamError.TIMEOUT -> FrameError.GLASSES_TIMEOUT
}

/** Null for bookkeeping errors about this app's own calls, which change nothing for the user. */
internal fun DeviceSessionError.toFrameError(): FrameError? = when (this) {
    DeviceSessionError.NO_ELIGIBLE_DEVICE -> FrameError.GLASSES_NOT_FOUND
    DeviceSessionError.DEVICE_DISCONNECTED, DeviceSessionError.SESSION_ENDED_BY_DEVICE -> FrameError.GLASSES_DISCONNECTED
    DeviceSessionError.NOT_REGISTERED -> FrameError.GLASSES_NOT_REGISTERED
    DeviceSessionError.CAPABILITY_DENIED -> FrameError.GLASSES_PERMISSION_DENIED
    DeviceSessionError.THERMAL_CRITICAL, DeviceSessionError.THERMAL_EMERGENCY -> FrameError.GLASSES_HOT
    DeviceSessionError.PEAK_POWER_SHUTDOWN, DeviceSessionError.BATTERY_CRITICAL -> FrameError.GLASSES_BATTERY_LOW
    DeviceSessionError.DAT_APP_ON_THE_GLASSES_UPDATE_REQUIRED,
    DeviceSessionError.INSUFFICIENT_SDK_VERSION,
    -> FrameError.GLASSES_UPDATE_REQUIRED
    DeviceSessionError.DWA_UNAVAILABLE,
    DeviceSessionError.DWA_OUT_OF_STU_RANGE,
    DeviceSessionError.UNEXPECTED_ERROR,
    DeviceSessionError.SESSION_ALREADY_EXISTS,
    -> FrameError.GLASSES_SDK_ERROR
    DeviceSessionError.SESSION_ALREADY_STOPPED,
    DeviceSessionError.SESSION_IDLE,
    DeviceSessionError.CAPABILITY_ALREADY_ADDED,
    DeviceSessionError.CAPABILITY_NOT_FOUND,
    -> null
}

internal fun PermissionError.toFrameError(): FrameError = when (this) {
    PermissionError.NO_DEVICE, PermissionError.NO_DEVICE_WITH_CONNECTION -> FrameError.GLASSES_NOT_FOUND
    PermissionError.META_AI_NOT_INSTALLED -> FrameError.GLASSES_META_AI_MISSING
    PermissionError.REQUEST_TIMEOUT -> FrameError.GLASSES_TIMEOUT
    PermissionError.CONNECTION_ERROR -> FrameError.GLASSES_DISCONNECTED
    PermissionError.REQUEST_IN_PROGRESS, PermissionError.INTERNAL_ERROR -> FrameError.GLASSES_SDK_ERROR
}

/**
 * PARITY H11: a session that ended by itself is started again once, 3 s later. Problems the user
 * has to fix first (registration, permission, an update, hinges, heat, battery) are not retried.
 */
internal fun FrameError.retryable(): Boolean = this in RETRYABLE

private val RETRYABLE = setOf(
    FrameError.GLASSES_DISCONNECTED,
    FrameError.GLASSES_NOT_FOUND,
    FrameError.GLASSES_TIMEOUT,
    FrameError.GLASSES_STREAM_FAILED,
    FrameError.GLASSES_SDK_ERROR,
)
