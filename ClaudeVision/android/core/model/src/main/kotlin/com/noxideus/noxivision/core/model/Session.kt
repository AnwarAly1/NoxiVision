package com.noxideus.noxivision.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** The five session states shown in the status capsule (PARITY L2, iOS SessionViewModel). */
enum class TurnState { DISCONNECTED, READY, LISTENING, THINKING, SPEAKING }

/**
 * Wire value of the client's `source` field. The server accepts exactly these two
 * values (PROTOCOL.md §1.2); no others may be added.
 */
enum class FrameSourceType(val wire: String) {
    PHONE("iphone"),
    GLASSES("rayban"),
}

/** The session's connection, for screens outside the session feature (Settings). */
interface SessionConnection {
    val connection: StateFlow<ConnectionState>

    /** Connect with the saved settings. Asks for permissions if needed. */
    fun connect()

    fun disconnect()

    /**
     * If a connection is active or being retried, or stopped on a setting (token, gateway key,
     * wrong server), restart it with the saved settings.
     */
    fun reconnectIfActive()

    /** The server the current connection reached (PARITY J10: Auto mode finds out), or null. */
    val serverType: StateFlow<ServerType?>

    /** Where frames come from (PARITY H12). Not saved: every launch starts with the phone, as on iOS. */
    val frameSource: StateFlow<FrameSourceType>

    /** Status of the source in [frameSource] (PARITY C8, H9). */
    val frameStatus: StateFlow<FrameSourceStatus>

    /** Switches the source; the glasses may ask for the Nearby devices permission first. */
    fun selectFrameSource(type: FrameSourceType)
}

/**
 * Keeps the session going with the screen off (ARCHITECTURE.md §8, PARITY L7): a foreground
 * service with an ongoing notification. Android lets the camera and microphone types start only
 * while the app is visible, so [start] is called then.
 */
interface BackgroundSession {
    /** The service runs: the camera, the mic and the connection may go on while the app is not visible. */
    val active: StateFlow<Boolean>

    /**
     * Starts the service, or, when it runs, updates its types to the permissions granted now
     * (a camera granted later adds the camera type). Only while the app is visible.
     */
    fun start()

    fun stop()
}

/** Battery optimization can stop long sessions with the screen off (ARCHITECTURE.md §8). */
fun interface BatteryOptimization {
    /** True when Android may restrict the app in the background (not "Unrestricted"). */
    fun isOptimized(): Boolean
}

/** Emits whether the device currently has a usable network. */
interface NetworkMonitor {
    val isOnline: Flow<Boolean>
}
