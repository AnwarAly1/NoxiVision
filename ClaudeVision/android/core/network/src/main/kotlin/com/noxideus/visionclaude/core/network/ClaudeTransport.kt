package com.noxideus.visionclaude.core.network

import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.ServerEndpoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Events the server pushes to the client (PROTOCOL.md §1.2). */
sealed interface ServerEvent {
    /** New reply, or an edit of an earlier one with the same [id]. [audioUrl] is absolute. */
    data class Reply(val id: String, val text: String, val audioUrl: String?) : ServerEvent

    data class Thinking(val text: String) : ServerEvent
}

/** The connection to Claude (iOS ClaudeBridge). Phase 1: connection management and events. */
interface ClaudeTransport {
    val connection: StateFlow<ConnectionState>
    val events: Flow<ServerEvent>

    /** Idempotent: closes any existing socket first, then connects to [endpoint]. */
    fun connect(endpoint: ServerEndpoint)

    /** Closes the socket and stops retrying. */
    fun disconnect()

    /** While waiting to reconnect, try now (for example, when the network comes back). */
    fun retryNow()
}
