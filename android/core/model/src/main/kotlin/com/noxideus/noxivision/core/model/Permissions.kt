package com.noxideus.noxivision.core.model

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Runtime permissions the app asks for at the moment of use (ARCHITECTURE.md §9). */
enum class AppPermission {
    /** `ACCESS_LOCAL_NETWORK`, required on Android 17+ for any TCP to the LAN. */
    LOCAL_NETWORK,

    /** `CAMERA`, for the phone camera preview and frames (PARITY C7). */
    CAMERA,

    /** `RECORD_AUDIO`, asked at the first mic tap (PARITY E8). */
    MICROPHONE,

    /** `BLUETOOTH_CONNECT` (Android 12+), asked when switching to the glasses or registering them. */
    BLUETOOTH,

    /**
     * `POST_NOTIFICATIONS` (Android 13+), asked when the session service starts after a Connect
     * tap. Without it the service still runs; only its notification is hidden.
     */
    NOTIFICATIONS,

    /**
     * `ACCESS_FINE_LOCATION` with `ACCESS_COARSE_LOCATION` (Android asks for both at once; the user
     * may allow only the approximate one, which counts as granted). Asked at the first Connect tap
     * while sharing the location with Claude is on, and from Settings (ARCHITECTURE.md §6.7).
     */
    LOCATION,

    /** `READ_CONTACTS`, asked the first time Claude looks someone up, calls or texts by name (§6.8). */
    CONTACTS,

    /** `CALL_PHONE`, asked the first time Claude places a call (§6.8). */
    CALL_PHONE,

    /** `SEND_SMS`, asked the first time Claude sends a text (§6.8). */
    SMS,
}

enum class PermissionResult { GRANTED, DENIED, DENIED_PERMANENTLY }

fun interface PermissionChecker {
    /** True when granted, or when the OS version does not need this permission. */
    fun isGranted(permission: AppPermission): Boolean
}

/**
 * Bridges a permission request from non-UI code (controller, ViewModels) to the
 * UI, which shows the rationale and the system prompt, then reports the result.
 */
interface PermissionRequester {
    /** The permission the UI should ask for now, or null. */
    val pending: StateFlow<AppPermission?>

    /** Suspends until the UI reports a result. Requests are served one at a time. */
    suspend fun request(permission: AppPermission): PermissionResult

    fun onResult(permission: AppPermission, result: PermissionResult)
}

class PermissionCoordinator : PermissionRequester {
    private val mutex = Mutex()
    private val _pending = MutableStateFlow<AppPermission?>(null)
    override val pending: StateFlow<AppPermission?> = _pending.asStateFlow()

    @Volatile
    private var waiting: CompletableDeferred<PermissionResult>? = null

    override suspend fun request(permission: AppPermission): PermissionResult = mutex.withLock {
        val deferred = CompletableDeferred<PermissionResult>()
        waiting = deferred
        _pending.value = permission
        try {
            deferred.await()
        } finally {
            waiting = null
            _pending.value = null
        }
    }

    override fun onResult(permission: AppPermission, result: PermissionResult) {
        if (_pending.value == permission) waiting?.complete(result)
    }
}
