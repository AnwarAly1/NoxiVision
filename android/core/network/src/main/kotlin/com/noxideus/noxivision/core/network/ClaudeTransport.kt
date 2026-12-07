package com.noxideus.noxivision.core.network

import com.noxideus.noxivision.core.model.Clock
import com.noxideus.noxivision.core.model.ConfirmPrompt
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.Notice
import com.noxideus.noxivision.core.model.PhoneProfile
import com.noxideus.noxivision.core.model.ServerEndpoint
import com.noxideus.noxivision.core.model.UnreachableReason
import com.noxideus.noxivision.core.network.health.ServerKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicLong

/** Events from the server (PROTOCOL.md §1.2, §2.3). */
sealed interface ServerEvent {
    /**
     * New reply, or an edit of an earlier one with the same [id]. [audioUrl] is absolute.
     * [toolNames]: the tools a Gateway reply used, in order (PARITY B8); Channel replies have none.
     */
    data class Reply(
        val id: String,
        val text: String,
        val audioUrl: String?,
        val toolNames: List<String> = emptyList(),
    ) : ServerEvent

    data class Thinking(val text: String) : ServerEvent

    /** Gateway: the `POST /chat` for message [messageId] got no reply (PARITY K5). */
    data class RequestFailed(val messageId: String, val failure: RequestFailure) : ServerEvent

    /** Channel: Claude Code asks whether a tool may run (PROTOCOL.md §1.8). */
    data class ConfirmRequest(val prompt: ConfirmPrompt) : ServerEvent

    /** Channel: the prompt [id] was answered (here or on another phone) or timed out. */
    data class ConfirmClosed(val id: String) : ServerEvent

    /** Channel: Claude asks the phone to run one of its tools (PROTOCOL.md §1.8). */
    data class ActionRequest(val id: String, val name: String, val args: Map<String, String>) : ServerEvent
}

/** Why a Gateway request got no reply (PROTOCOL.md §2.3, PARITY K5). */
sealed interface RequestFailure {
    /** 401: the gateway key is missing or wrong. The connection stops too. */
    data object KeyRejected : RequestFailure

    /** 429: wait [retryAfterSeconds] before the next message (PROTOCOL.md §2.2). */
    data class RateLimited(val retryAfterSeconds: Int) : RequestFailure

    /** Any other HTTP error, with the server's `error` text when it sent one (500: Claude or a tool failed). */
    data class ServerError(val code: Int, val message: String?) : RequestFailure

    /** 200, but the body is not a chat response. */
    data object InvalidResponse : RequestFailure

    /** No answer within the timeout (120 s, PARITY K1). The server may still finish the turn. */
    data object Timeout : RequestFailure

    /** The request never reached the server. */
    data class Unreachable(val reason: UnreachableReason) : RequestFailure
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
     * falling back to the WebSocket if the upload fails (PROTOCOL.md §1.3). Gateway
     * mode: returns once the request is on its way; the answer, or why there is none,
     * comes as an event (PROTOCOL.md §2.3).
     */
    suspend fun send(message: OutgoingMessage): SendResult

    /**
     * Forgets the server-side conversation (PARITY B9). Gateway mode drops its
     * `conversation_id`. In Channel mode the context lives in the Claude Code
     * session, so there is nothing to reset.
     */
    fun resetConversation()

    /** Channel: the user's answer to a [ServerEvent.ConfirmRequest]. False when it could not be sent. */
    fun answerConfirm(id: String, allow: Boolean): Boolean = false

    /** Channel: what came of a [ServerEvent.ActionRequest]; [text] goes to Claude as the tool's result. */
    fun sendActionResult(id: String, ok: Boolean, text: String): Boolean = false

    /** Channel: a message that arrived on the phone, for Claude to read out. */
    fun sendNotice(notice: Notice): Boolean = false

    /** Channel: what Claude is told about the phone, sent in `hello` now and on every connect. */
    fun setProfile(profile: PhoneProfile) = Unit
}

/**
 * The session's connection: Channel or Gateway, picked on each [connect] from the endpoint's
 * mode, asking `/health` in Auto mode (PROTOCOL.md §3).
 */
interface SessionTransport : ClaudeTransport {
    /** What `/health` said for the current connection (PARITY A5), or null before it answered. */
    val serverKind: StateFlow<ServerKind?>
}
