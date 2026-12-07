package com.noxideus.noxivision.wearables

import com.meta.wearable.dat.camera.types.StreamError
import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.core.types.Device
import com.meta.wearable.dat.core.types.DeviceCompatibility
import com.meta.wearable.dat.core.types.DeviceSessionError
import com.meta.wearable.dat.core.types.HingeState
import com.meta.wearable.dat.core.types.LinkState
import com.meta.wearable.dat.core.types.PermissionError
import com.meta.wearable.dat.core.types.RegistrationError
import com.meta.wearable.dat.core.types.RegistrationState
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.GlassesRegistrationProblem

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
    // Meta's version guide: kept apart, since each is fixed somewhere else.
    DeviceSessionError.DAT_APP_ON_THE_GLASSES_UPDATE_REQUIRED -> FrameError.GLASSES_APP_UPDATE_REQUIRED
    DeviceSessionError.INSUFFICIENT_SDK_VERSION -> FrameError.GLASSES_SDK_OUTDATED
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

/** Whether a session can start on the glasses DAT knows (`Wearables.devicesMetadata`). */
internal enum class GlassesAvailability {
    /** Connected, compatible (what `NO_ELIGIBLE_DEVICE` says a session needs) and not folded. */
    READY,

    /** Connected and compatible, but folded: unfolding them brings them back (Meta's lifecycle guide). */
    FOLDED,

    /** Connected, but the glasses' firmware needs an update first. */
    UPDATE_REQUIRED,

    /** Connected, but the glasses no longer support this build's SDK: Noxi Vision needs an update. */
    SDK_OUTDATED,

    /** None connected yet; compatibility can also still be unknown while the glasses report it. */
    ABSENT,
}

internal fun List<Device>.availability(): GlassesAvailability {
    val connected = filter { it.linkState == LinkState.CONNECTED }
    val usable = connected.filter { it.compatibility == DeviceCompatibility.COMPATIBLE }
    return when {
        usable.any { it.hingeState != HingeState.CLOSED } -> GlassesAvailability.READY
        usable.isNotEmpty() -> GlassesAvailability.FOLDED
        connected.any { it.compatibility == DeviceCompatibility.DEVICE_UPDATE_REQUIRED } -> GlassesAvailability.UPDATE_REQUIRED
        connected.any { it.compatibility == DeviceCompatibility.SDK_UPDATE_REQUIRED } -> GlassesAvailability.SDK_OUTDATED
        else -> GlassesAvailability.ABSENT
    }
}

/** Why a session whose video stopped, or whose glasses went away, ended, from how DAT sees them now. */
internal fun GlassesAvailability.lossError(): FrameError = when (this) {
    GlassesAvailability.READY -> FrameError.GLASSES_STREAM_FAILED
    GlassesAvailability.FOLDED -> FrameError.GLASSES_HINGES_CLOSED
    GlassesAvailability.UPDATE_REQUIRED -> FrameError.GLASSES_UPDATE_REQUIRED
    GlassesAvailability.SDK_OUTDATED -> FrameError.GLASSES_SDK_OUTDATED
    GlassesAvailability.ABSENT -> FrameError.GLASSES_DISCONNECTED
}

/** The glasses are there, but no session can start until something is updated; null otherwise. */
internal fun GlassesAvailability.updateError(): FrameError? = when (this) {
    GlassesAvailability.UPDATE_REQUIRED, GlassesAvailability.SDK_OUTDATED -> lossError()
    GlassesAvailability.READY, GlassesAvailability.FOLDED, GlassesAvailability.ABSENT -> null
}

/** For the log: what DAT believes about each pair of glasses. */
internal fun List<Device>.describe(): String =
    if (isEmpty()) "none known" else joinToString { "${it.deviceType} ${it.linkState} ${it.compatibility} hinges ${it.hingeState}" }

/**
 * PARITY H11: a session that ended by itself is started again 3 s later, as soon as the glasses
 * are available (so closed hinges wait until they open). Problems the user has to fix
 * another way (registration, permission, an update, heat, battery) are not retried.
 */
internal fun FrameError.retryable(): Boolean = this in RETRYABLE

private val RETRYABLE = setOf(
    FrameError.GLASSES_DISCONNECTED,
    FrameError.GLASSES_NOT_FOUND,
    FrameError.GLASSES_TIMEOUT,
    FrameError.GLASSES_STREAM_FAILED,
    FrameError.GLASSES_SDK_ERROR,
    FrameError.GLASSES_HINGES_CLOSED,
)
