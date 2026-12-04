package com.noxideus.visionclaude.core.model

import kotlinx.coroutines.flow.StateFlow
import javax.inject.Qualifier

/** The glasses' [FrameSource] (the unqualified one is the phone camera). */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class GlassesFrames

/** This app's registration with Meta AI (PARITY H2; DAT `RegistrationState`). */
enum class GlassesRegistration {
    /**
     * Not registered, and no glasses are available to register yet (DAT: Meta AI missing, or no
     * glasses paired there); also when the SDK could not start.
     */
    UNAVAILABLE,
    NOT_REGISTERED,
    REGISTERING,
    REGISTERED,
    UNREGISTERING,
}

/** Why the last registration attempt failed (DAT `RegistrationError`). */
enum class GlassesRegistrationProblem {
    META_AI_MISSING,

    /** Meta AI refused this app: Developer Mode off, or the account is not allowed. */
    UNAUTHORIZED,
    FAILED,
}

/** What Settings shows about the glasses (PARITY H8, J7). */
data class GlassesInfo(
    val registration: GlassesRegistration = GlassesRegistration.UNAVAILABLE,
    /** The paired glasses' name ("Oakley Meta HSTN"); null when Meta AI knows none. */
    val deviceName: String? = null,
    /** The glasses are connected to the phone now. */
    val deviceConnected: Boolean = false,
    val problem: GlassesRegistrationProblem? = null,
)

/** Registration with Meta AI and the paired glasses (iOS `RayBanManager`, PARITY H2–H4, H8). */
interface GlassesManager {
    val info: StateFlow<GlassesInfo>

    /** Opens Meta AI to register this app (PARITY H3). False when no screen is there to open it from. */
    fun startRegistration(): Boolean

    /** Opens Meta AI to remove this app's registration (only one app can be registered at a time). */
    fun startUnregistration(): Boolean

    /**
     * The user retried or picked the glasses again: a glasses camera permission refused in Meta
     * AI may be asked for once more. Otherwise a refusal is not asked again in this process.
     */
    fun allowPermissionPrompt()
}

/**
 * Simulated glasses (MockDeviceKit) for debug builds, so the whole glasses flow runs on a phone
 * or emulator without real glasses (ARCHITECTURE.md §7.4). Release builds have none.
 */
interface SimulatedGlasses {
    /** False in release builds: Settings hides the switch. */
    val available: Boolean
    val enabled: StateFlow<Boolean>

    fun setEnabled(enabled: Boolean)
}
