package com.noxideus.visionclaude.core.network.channel

import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.ServerEndpoint
import com.noxideus.visionclaude.core.model.UnreachableReason
import com.noxideus.visionclaude.core.network.Backoff
import com.noxideus.visionclaude.core.network.ClaudeTransport
import com.noxideus.visionclaude.core.network.EndpointUrls
import com.noxideus.visionclaude.core.network.FailureClassifier
import com.noxideus.visionclaude.core.network.OutgoingMessage
import com.noxideus.visionclaude.core.network.SendResult
import com.noxideus.visionclaude.core.network.ServerEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/**
 * Channel-mode WebSocket to `server.ts` (PROTOCOL.md §1). Parity with iOS
 * ClaudeBridge, with the documented differences (PARITY A1–A10):
 * - token only in the `Authorization` header;
 * - connected only after `{"type":"status","status":"connected"}`;
 * - exponential backoff with jitter, reset on connected; no retry on 401;
 * - connect is idempotent (one socket at a time).
 *
 * Pings come from the [OkHttpClient] (`pingInterval`, 30 s in the app); a missed
 * pong fails the socket, which triggers a reconnect.
 *
 * Callbacks from OkHttp threads are serialized by [lock]. Each socket gets a
 * generation number; callbacks from an older socket are ignored.
 */
class ChannelTransport(
    private val client: OkHttpClient,
    private val scope: CoroutineScope,
    private val backoff: Backoff = Backoff(),
    private val handshakeTimeoutMs: Long = DEFAULT_HANDSHAKE_TIMEOUT_MS,
    private val log: (String) -> Unit = {},
) : ClaudeTransport {

    private val lock = Any()

    private val _connection = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    override val connection: StateFlow<ConnectionState> = _connection.asStateFlow()

    private val _events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = EVENT_BUFFER)
    override val events: Flow<ServerEvent> = _events.asSharedFlow()

    // All guarded by lock.
    private var endpoint: ServerEndpoint? = null
    private var baseUrl: HttpUrl? = null
    private var socket: WebSocket? = null
    private var generation = 0L
    private var failures = 0
    private var timer: Job? = null

    override fun connect(endpoint: ServerEndpoint) {
        synchronized(lock) {
            log("connect to ${endpoint.host}:${endpoint.port}")
            this.endpoint = endpoint
            this.baseUrl = EndpointUrls.httpBase(endpoint)
            failures = 0
            openLocked()
        }
    }

    override fun disconnect() {
        synchronized(lock) {
            log("disconnect")
            val old = socket
            generation++
            endpoint = null
            baseUrl = null
            socket = null
            failures = 0
            cancelTimerLocked()
            old?.close(NORMAL_CLOSURE, "client disconnect")
            _connection.value = ConnectionState.Idle
        }
    }

    override fun retryNow() {
        synchronized(lock) {
            if (endpoint != null && _connection.value is ConnectionState.Reconnecting) {
                log("retry now")
                openLocked()
            }
        }
    }

    override suspend fun send(message: OutgoingMessage): SendResult {
        val frame = ChannelCodec.encode(OutgoingFrame(message.id, message.text, message.source))
        synchronized(lock) {
            val ws = socket
            if (ws == null || _connection.value != ConnectionState.Connected) return SendResult.NOT_CONNECTED
            // false: the socket is closing or its outgoing buffer is full; its failure callback follows.
            if (!ws.send(frame)) return SendResult.NOT_CONNECTED
            log("sent ${message.id} (${message.text.length} chars)")
            return SendResult.SENT
        }
    }

    /** Channel mode keeps no conversation state on the client. */
    override fun resetConversation() = Unit

    private fun openLocked() {
        val ep = endpoint ?: return
        val old = socket
        val gen = ++generation
        socket = null
        cancelTimerLocked()
        old?.cancel()

        val base = baseUrl
        if (base == null) {
            failLocked(ConnectionFailure.Unreachable(UnreachableReason.DNS))
            return
        }
        _connection.value = ConnectionState.Connecting(attempt = failures)
        val request = Request.Builder()
            .url(EndpointUrls.webSocket(base))
            .header("Authorization", "Bearer ${ep.token}")
            .build()
        socket = client.newWebSocket(request, Listener(gen))
    }

    /** Schedules the next attempt. Bumps the generation so the failed socket's late callbacks are ignored. */
    private fun failLocked(failure: ConnectionFailure) {
        val old = socket
        socket = null
        old?.cancel()
        val gen = ++generation
        cancelTimerLocked()
        failures++
        val delayMs = backoff.delayFor(failures)
        log("connection failed ($failure); retry $failures in $delayMs ms")
        _connection.value = ConnectionState.Reconnecting(failures, delayMs, failure)
        timer = scope.launch {
            delay(delayMs)
            synchronized(lock) {
                if (gen == generation && endpoint != null) openLocked()
            }
        }
    }

    private fun authFailedLocked() {
        log("token rejected (401); not retrying")
        socket = null
        generation++
        cancelTimerLocked()
        endpoint = null
        baseUrl = null
        failures = 0
        _connection.value = ConnectionState.AuthFailed
    }

    private fun cancelTimerLocked() {
        timer?.cancel()
        timer = null
    }

    private inner class Listener(private val gen: Long) : WebSocketListener() {
        @Volatile
        private var opened = false

        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(lock) {
                if (gen != generation) {
                    webSocket.cancel()
                    return
                }
                opened = true
                cancelTimerLocked()
                timer = scope.launch {
                    delay(handshakeTimeoutMs)
                    synchronized(lock) {
                        if (gen == generation && _connection.value !is ConnectionState.Connected) {
                            failLocked(ConnectionFailure.HandshakeTimeout)
                        }
                    }
                }
            }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val frame = ChannelCodec.decode(text)
            synchronized(lock) {
                if (gen != generation) return
                when (frame) {
                    is ServerFrame.Status -> if (frame.status == STATUS_CONNECTED) {
                        cancelTimerLocked()
                        failures = 0
                        _connection.value = ConnectionState.Connected
                        log("connected")
                    }
                    is ServerFrame.Reply -> emitLocked(
                        ServerEvent.Reply(
                            id = frame.id,
                            text = frame.text,
                            audioUrl = frame.audioPath?.let { path -> baseUrl?.let { EndpointUrls.resolve(it, path) } },
                        ),
                    )
                    is ServerFrame.Thinking -> emitLocked(ServerEvent.Thinking(frame.text))
                    is ServerFrame.Unknown -> log("ignored frame type '${frame.type}'")
                    is ServerFrame.Malformed -> log("ignored malformed frame: ${frame.reason}")
                }
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(NORMAL_CLOSURE, null)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
            synchronized(lock) {
                if (gen == generation) failLocked(ConnectionFailure.Dropped)
            }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            synchronized(lock) {
                if (gen != generation) return
                if (response?.code == HTTP_UNAUTHORIZED) {
                    authFailedLocked()
                } else {
                    failLocked(FailureClassifier.classify(t, response, opened))
                }
            }
        }

        private fun emitLocked(event: ServerEvent) {
            if (!_events.tryEmit(event)) log("event buffer full; dropped $event")
        }
    }

    companion object {
        const val DEFAULT_HANDSHAKE_TIMEOUT_MS = 10_000L
        private const val STATUS_CONNECTED = "connected"
        private const val NORMAL_CLOSURE = 1000
        private const val HTTP_UNAUTHORIZED = 401
        private const val EVENT_BUFFER = 256
    }
}
