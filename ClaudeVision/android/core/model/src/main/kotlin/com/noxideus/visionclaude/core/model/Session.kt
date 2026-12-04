package com.noxideus.visionclaude.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** The five session states shown in the state pill (PARITY L2, iOS SessionViewModel). */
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

    /** If a connection is active or being retried, restart it with the saved settings. */
    fun reconnectIfActive()

    /** Where frames come from (PARITY H12). Not saved: every launch starts with the phone, as on iOS. */
    val frameSource: StateFlow<FrameSourceType>

    /** Status of the source in [frameSource] (PARITY C8, H9). */
    val frameStatus: StateFlow<FrameSourceStatus>

    /** Switches the source; the glasses may ask for the Nearby devices permission first. */
    fun selectFrameSource(type: FrameSourceType)
}

/** Emits whether the device currently has a usable network. */
interface NetworkMonitor {
    val isOnline: Flow<Boolean>
}
