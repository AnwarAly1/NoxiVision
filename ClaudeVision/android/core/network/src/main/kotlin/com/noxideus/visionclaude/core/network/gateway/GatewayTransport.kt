package com.noxideus.visionclaude.core.network.gateway

import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.ServerEndpoint
import com.noxideus.visionclaude.core.model.ServerType
import com.noxideus.visionclaude.core.model.UnreachableReason
import com.noxideus.visionclaude.core.network.Backoff
import com.noxideus.visionclaude.core.network.ClaudeTransport
import com.noxideus.visionclaude.core.network.EndpointUrls
import com.noxideus.visionclaude.core.network.FailureClassifier
import com.noxideus.visionclaude.core.network.OutgoingMessage
import com.noxideus.visionclaude.core.network.RequestFailure
import com.noxideus.visionclaude.core.network.SendResult
import com.noxideus.visionclaude.core.network.ServerEvent
import com.noxideus.visionclaude.core.network.await
import com.noxideus.visionclaude.core.network.health.HealthChecker
import com.noxideus.visionclaude.core.network.health.HealthResult
import com.noxideus.visionclaude.core.network.health.ServerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Gateway mode: REST to `server/` (PROTOCOL.md §2, PARITY K1–K5). There is no socket, so
 * "connected" means the last `/health` answered as the Gateway (PROTOCOL.md §2.4). It is asked
 * every [pollIntervalMs] while connected, and with backoff while not.
 *
 * - On each Connect the key is checked once (`GET /tools`, [GatewayKeyCheck]); 401 stops
 *   without retrying, as a rejected Channel token does.
 * - `/health` answering as the Channel server, or as something else, stops too ([ConnectionState.WrongServer]).
 * - [send] posts `/chat` and returns at once. The reply ([ServerEvent.Reply], spoken by the app,
 *   since the Gateway sends no audio), or why there is none ([ServerEvent.RequestFailed]),
 *   arrives as an event within [chatTimeoutMs].
 * - The `conversation_id` the server returns goes with the next message; Reset drops it
 *   (PARITY B9), and so does a Connect to another address.
 *
 * Changes are serialized by [lock]. A Connect or Disconnect bumps [generation]; a restarted
 * poll loop bumps [loopId]; work started for an older value is ignored.
 */
class GatewayTransport(
    client: OkHttpClient,
    private val health: HealthChecker,
    private val scope: CoroutineScope,
    private val backoff: Backoff = Backoff(),
    private val pollIntervalMs: Long = POLL_INTERVAL_MS,
    chatTimeoutMs: Long = CHAT_TIMEOUT_MS,
    private val log: (String) -> Unit = {},
) : ClaudeTransport {

    private val lock = Any()

    /** The key check uses the shared client's short timeouts. */
    private val keyClient = client

    /** The server answers `/chat` only when the whole turn (tools included) is over. */
    private val chatClient = client.newBuilder()
        .readTimeout(chatTimeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(chatTimeoutMs, TimeUnit.MILLISECONDS)
        .build()

    private val _connection = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    override val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    private val _events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = EVENT_BUFFER)
    override val events: Flow<ServerEvent> = _events.asSharedFlow()

    // All guarded by lock.
    private var endpoint: ServerEndpoint? = null
    private var baseUrl: HttpUrl? = null
    private var generation = 0L
    private var loopId = 0L
    private var loop: Job? = null
    private var failures = 0
    private var keyChecked = false
    private val chats = mutableSetOf<Job>()
    private var conversationId: String? = null
    private var conversationGeneration = 0L

    /** `host:port` that [conversationId] belongs to. */
    private var conversationServer: String? = null

    override fun connect(endpoint: ServerEndpoint) {
        synchronized(lock) {
            log("gateway: connect to ${endpoint.host}:${endpoint.port}")
            val server = "${endpoint.host}:${endpoint.port}"
            if (server != conversationServer) {
                conversationId = null
                conversationGeneration++
                conversationServer = server
            }
            this.endpoint = endpoint
            baseUrl = EndpointUrls.httpBase(endpoint)
            generation++
            failures = 0
            keyChecked = false
            _connection.value = ConnectionState.Connecting(attempt = 0)
            startLoopLocked()
        }
    }

    /** Stops polling and drops the requests still waiting for Claude (their replies would come after the user left). */
    override fun disconnect() {
        synchronized(lock) {
            log("gateway: disconnect")
            stopLocked()
            chats.toList().forEach(Job::cancel)
            chats.clear()
            _connection.value = ConnectionState.Idle
        }
    }

    override fun retryNow() {
        synchronized(lock) {
            if (endpoint != null && _connection.value is ConnectionState.Reconnecting) {
                log("gateway: retry now")
                startLoopLocked()
            }
        }
    }

    override suspend fun send(message: OutgoingMessage): SendResult {
        val chat: PendingChat
        synchronized(lock) {
            val ep = endpoint
            val base = baseUrl
            if (ep == null || base == null || _connection.value != ConnectionState.Connected) return SendResult.NOT_CONNECTED
            chat = PendingChat(base, ep.gatewayKey, generation, conversationId, conversationGeneration)
        }
        // PROTOCOL.md §2.3: at most one image, the latest frame, as plain base64.
        val images = listOfNotNull(message.jpeg?.let { Base64.getEncoder().encodeToString(it) })
        val body = GatewayCodec.encode(ChatRequestDto(message.text, images, chat.conversationId))
        synchronized(lock) {
            if (chat.generation != generation) return SendResult.NOT_CONNECTED
            val job = scope.launch { post(message.id, chat, body) }
            chats += job
            job.invokeOnCompletion { synchronized(lock) { chats -= job } }
        }
        log("gateway: sent ${message.id} (${message.text.length} chars, image ${message.jpeg?.size ?: 0} B)")
        return SendResult.SENT
    }

    override fun resetConversation() {
        synchronized(lock) {
            if (conversationId != null) log("gateway: conversation reset")
            conversationId = null
            conversationGeneration++
        }
    }

    // -----------------------------------------------------------------------------------------
    // /chat
    // -----------------------------------------------------------------------------------------

    private suspend fun post(messageId: String, chat: PendingChat, body: String) {
        val request = Request.Builder()
            .url(EndpointUrls.chat(chat.base))
            .apply { if (chat.key.isNotEmpty()) header(GatewayKeyCheck.HEADER, chat.key) }
            .post(body.toRequestBody(JSON))
            .build()
        val event = try {
            chatClient.newCall(request).await().use { response ->
                val text = withContext(Dispatchers.IO) { response.body.string() }
                when (response.code) {
                    HTTP_OK -> reply(messageId, chat, text)
                    HTTP_UNAUTHORIZED -> {
                        keyRejected(chat.generation)
                        ServerEvent.RequestFailed(messageId, RequestFailure.KeyRejected)
                    }
                    HTTP_TOO_MANY_REQUESTS -> {
                        val seconds = GatewayCodec.decodeError(text)?.retryAfter
                            ?: response.header("Retry-After")?.trim()?.toIntOrNull()
                            ?: DEFAULT_RETRY_AFTER_S
                        log("gateway: $messageId rate limited for $seconds s")
                        ServerEvent.RequestFailed(messageId, RequestFailure.RateLimited(seconds.coerceAtLeast(1)))
                    }
                    else -> {
                        log("gateway: $messageId got HTTP ${response.code}")
                        val error = GatewayCodec.decodeError(text)?.error?.takeIf { it.isNotBlank() }
                        ServerEvent.RequestFailed(messageId, RequestFailure.ServerError(response.code, error))
                    }
                }
            }
        } catch (e: IOException) {
            if (e is InterruptedIOException && !e.isConnectFailure()) {
                log("gateway: $messageId timed out")
                ServerEvent.RequestFailed(messageId, RequestFailure.Timeout)
            } else {
                val reason = FailureClassifier.unreachableReason(e)
                log("gateway: $messageId failed ($reason)")
                // Ask /health now rather than at the next poll: the server may be gone.
                synchronized(lock) { if (chat.generation == generation && endpoint != null) startLoopLocked() }
                ServerEvent.RequestFailed(messageId, RequestFailure.Unreachable(reason))
            }
        }
        if (!_events.tryEmit(event)) log("gateway: event buffer full; dropped $event")
    }

    private fun reply(messageId: String, chat: PendingChat, body: String): ServerEvent {
        val dto = GatewayCodec.decodeResponse(body)
            ?: return ServerEvent.RequestFailed(messageId, RequestFailure.InvalidResponse).also {
                log("gateway: $messageId got a body that is not a chat response")
            }
        synchronized(lock) {
            // A Reset while Claude was answering wins: the next message starts a new conversation.
            if (chat.conversationGeneration == conversationGeneration && dto.conversationId != null) {
                conversationId = dto.conversationId
            }
        }
        val tools = dto.toolCalls.map { it.name }.filter { it.isNotBlank() }
        log("gateway: reply to $messageId (${dto.text.length} chars, ${tools.size} tool calls)")
        return ServerEvent.Reply(id = replyId(messageId), text = dto.text, audioUrl = null, toolNames = tools)
    }

    private fun keyRejected(gen: Long) {
        synchronized(lock) {
            if (gen != generation) return
            log("gateway: key rejected (401); not retrying")
            stopLocked()
            _connection.value = ConnectionState.KeyRejected
        }
    }

    // -----------------------------------------------------------------------------------------
    // /health poll
    // -----------------------------------------------------------------------------------------

    /** (Re)starts the poll loop with a probe now. */
    private fun startLoopLocked() {
        loop?.cancel()
        val gen = generation
        val id = ++loopId
        loop = scope.launch {
            while (true) {
                val ep: ServerEndpoint
                val checkKey: Boolean
                synchronized(lock) {
                    if (gen != generation || id != loopId) return@launch
                    ep = endpoint ?: return@launch
                    checkKey = !keyChecked
                    if (_connection.value is ConnectionState.Reconnecting) _connection.value = ConnectionState.Connecting(failures)
                }
                val outcome = probe(ep, checkKey)
                val wait = synchronized(lock) {
                    if (gen != generation || id != loopId) return@launch
                    applyLocked(outcome, checkKey) ?: return@launch
                }
                delay(wait)
            }
        }
    }

    /** Applies a probe's outcome. Returns the wait before the next probe, or null to stop. */
    private fun applyLocked(outcome: Probe, checkedKey: Boolean): Long? = when (outcome) {
        Probe.Ok -> {
            if (checkedKey) keyChecked = true
            failures = 0
            if (_connection.value != ConnectionState.Connected) {
                log("gateway: connected")
                _connection.value = ConnectionState.Connected
            }
            pollIntervalMs
        }
        Probe.KeyRejected -> {
            log("gateway: key rejected (401); not retrying")
            stopLocked()
            _connection.value = ConnectionState.KeyRejected
            null
        }
        is Probe.WrongServer -> {
            log("gateway: /health answers as ${outcome.found ?: "another server"}; stopping")
            stopLocked()
            _connection.value = ConnectionState.WrongServer(outcome.found)
            null
        }
        is Probe.Failed -> {
            failures++
            val delayMs = backoff.delayFor(failures)
            log("gateway: not reachable (${outcome.failure}); retry $failures in $delayMs ms")
            _connection.value = ConnectionState.Reconnecting(failures, delayMs, outcome.failure)
            delayMs
        }
    }

    private suspend fun probe(endpoint: ServerEndpoint, checkKey: Boolean): Probe {
        val base = EndpointUrls.httpBase(endpoint) ?: return Probe.Failed(ConnectionFailure.Unreachable(UnreachableReason.DNS))
        return when (val result = health.check(endpoint)) {
            HealthResult.InvalidAddress -> Probe.Failed(ConnectionFailure.Unreachable(UnreachableReason.DNS))
            is HealthResult.Unreachable -> Probe.Failed(ConnectionFailure.Unreachable(result.reason))
            is HealthResult.HttpError -> Probe.Failed(ConnectionFailure.HttpError(result.code))
            is HealthResult.Ok -> when (result.kind) {
                is ServerKind.Gateway -> if (checkKey) keyProbe(base, endpoint.gatewayKey) else Probe.Ok
                is ServerKind.Channel -> Probe.WrongServer(ServerType.CHANNEL)
                ServerKind.Unknown -> Probe.WrongServer(null)
            }
        }
    }

    private suspend fun keyProbe(base: HttpUrl, key: String): Probe = when (val result = GatewayKeyCheck.check(keyClient, base, key)) {
        KeyCheckResult.Accepted -> Probe.Ok
        KeyCheckResult.Rejected -> Probe.KeyRejected
        is KeyCheckResult.HttpError -> Probe.Failed(ConnectionFailure.HttpError(result.code))
        is KeyCheckResult.Unreachable -> Probe.Failed(ConnectionFailure.Unreachable(result.reason))
    }

    /** No more polling or retries until the next Connect. */
    private fun stopLocked() {
        generation++
        loop?.cancel()
        loop = null
        endpoint = null
        baseUrl = null
        failures = 0
    }

    private fun IOException.isConnectFailure(): Boolean =
        this is ConnectException || this is UnknownHostException || this is NoRouteToHostException ||
            message.orEmpty().contains("connect", ignoreCase = true)

    private sealed interface Probe {
        data object Ok : Probe
        data object KeyRejected : Probe
        data class WrongServer(val found: ServerType?) : Probe
        data class Failed(val failure: ConnectionFailure) : Probe
    }

    /** What a `/chat` request needs, taken when it was sent. */
    private class PendingChat(
        val base: HttpUrl,
        val key: String,
        val generation: Long,
        val conversationId: String?,
        val conversationGeneration: Long,
    )

    companion object {
        /** PROTOCOL.md §2.4: "connected" is re-checked every 15 s. */
        const val POLL_INTERVAL_MS = 15_000L

        /** PARITY K1: iOS waits 60 s; tool loops can take longer, so Android waits 120 s. */
        const val CHAT_TIMEOUT_MS = 120_000L

        /** When a 429 carries no `retryAfter`: the server's whole window. */
        const val DEFAULT_RETRY_AFTER_S = 60

        /** Gateway replies have no server id; this one is unique per message and never matches a user entry. */
        fun replyId(messageId: String): String = "gw-$messageId"

        private const val EVENT_BUFFER = 64
        private const val HTTP_OK = 200
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
