package com.noxideus.visionclaude.core.network

import com.noxideus.visionclaude.core.model.Clock
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.ServerEndpoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicLong

/** Events the server pushes to the client (PROTOCOL.md §1.2). */
sealed interface ServerEvent {
    /** New reply, or an edit of an earlier one with the same [id]. [audioUrl] is absolute. */
    data class Reply(val id: String, val text: String, val audioUrl: String?) : ServerEvent

    data class Thinking(val text: String) : ServerEvent
}

/**
 * A user message for Claude (PROTOCOL.md §1.3). [text] is the full wire text,
 * mode prefix included; [jpeg] is the latest frame of the active source, if any.
 */
class OutgoingMessage(
    val id: String,
    val text: String,
    val source: FrameSourceType,
    val jpeg: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean = other is OutgoingMessage &&
        id == other.id && text == other.text && source == other.source &&
        (jpeg?.contentEquals(other.jpeg ?: return false) ?: (other.jpeg == null))

    override fun hashCode(): Int = listOf(id, text, source, jpeg?.contentHashCode()).hashCode()

    override fun toString(): String =
        "OutgoingMessage(id=$id, text=${text.length} chars, source=${source.wire}, jpeg=${jpeg?.size ?: 0} B)"
}

enum class SendResult {
    SENT,

    /** No open, confirmed connection; nothing was sent. */
    NOT_CONNECTED,
}

/**
 * Client message ids `android-<epochMillis>-<counter>` (PROTOCOL.md §1.3). The
 * server treats them as opaque and passes them to Claude as `message_id`.
 */
class MessageIdFactory(private val clock: Clock) {
    private val counter = AtomicLong()

    fun next(): String = "android-${clock.nowMs()}-${counter.incrementAndGet()}"
}

/** The connection to Claude (iOS ClaudeBridge). */
interface ClaudeTransport {
    val connection: StateFlow<ConnectionState>
    val events: Flow<ServerEvent>

    /** Idempotent: closes any existing socket first, then connects to [endpoint]. */
    fun connect(endpoint: ServerEndpoint)

    /** Closes the socket and stops retrying. */
    fun disconnect()

    /** While waiting to reconnect, try now (for example, when the network comes back). */
    fun retryNow()

    /**
     * Sends [message] over the current connection, only once it is confirmed
     * (`connected`). Channel mode: a JPEG over 100 000 bytes goes to `POST /upload`,
     * falling back to the WebSocket if the upload fails (PROTOCOL.md §1.3).
     */
    suspend fun send(message: OutgoingMessage): SendResult

    /**
     * Forgets the server-side conversation (PARITY B9). Gateway mode drops its
     * `conversation_id` (Phase 7). In Channel mode the context lives in the Claude
     * Code session, so there is nothing to reset.
     */
    fun resetConversation()
}
