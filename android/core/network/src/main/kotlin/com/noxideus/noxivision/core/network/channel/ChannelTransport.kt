package com.noxideus.noxivision.core.network.channel

import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.Notice
import com.noxideus.noxivision.core.model.PhoneProfile
import com.noxideus.noxivision.core.model.ServerEndpoint
import com.noxideus.noxivision.core.model.UnreachableReason
import com.noxideus.noxivision.core.network.Backoff
import com.noxideus.noxivision.core.network.ClaudeTransport
import com.noxideus.noxivision.core.network.EndpointUrls
import com.noxideus.noxivision.core.network.FailureClassifier
import com.noxideus.noxivision.core.network.OutgoingMessage
import com.noxideus.noxivision.core.network.SendResult
import com.noxideus.noxivision.core.network.ServerEvent
import com.noxideus.noxivision.core.network.await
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.Base64

/**
 * Channel-mode WebSocket to `server.ts` (PROTOCOL.md §1). Parity with iOS
 * ClaudeBridge, with the documented differences (PARITY A1–A10):
 * - token only in the `Authorization` header;
 * - connected only after `{"type":"status","status":"connected"}`;
 * - exponential backoff with jitter, reset on connected; no retry on 401;
 * - connect is idempotent (one socket at a time).
 *
 * The assistant (PROTOCOL.md §1.8): once connected the phone says [hello] (which phone tools it
 * runs); the server's `confirm`, `confirm_closed` and `action` frames become [ServerEvent]s, and
 * [answerConfirm], [sendActionResult] and [sendNotice] answer over the same socket. With a
 * [device] key every request is signed (PROTOCOL.md §1.9); a server that takes only paired phones
 * answers 403 to others, retried with backoff ([ConnectionFailure.NotPaired]).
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
    private val device: DeviceAuth? = null,
    private val hello: PhoneFrame.Hello? = null,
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
    private var profile: PhoneProfile? = null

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
        val base: HttpUrl
        val token: String
        synchronized(lock) {
            val ep = endpoint
            val url = baseUrl
            if (socket == null || ep == null || url == null || _connection.value != ConnectionState.Connected) {
                return SendResult.NOT_CONNECTED
            }
            base = url
            token = ep.token
        }

        // PROTOCOL.md §1.3: strictly more than 100 000 bytes goes over HTTP; any failure falls back to the WebSocket.
        val jpeg = message.jpeg
        if (jpeg != null && jpeg.size > UPLOAD_THRESHOLD_BYTES) {
            if (upload(base, token, message, jpeg)) return SendResult.SENT
        }

        val frame = ChannelCodec.encode(
            OutgoingFrame(message.id, message.text, message.source, jpeg?.let { Base64.getEncoder().encodeToString(it) }),
        )
        synchronized(lock) {
            val ws = socket
            if (ws == null || _connection.value != ConnectionState.Connected) return SendResult.NOT_CONNECTED
            // false: the socket is closing or its outgoing buffer is full; its failure callback follows.
            if (!ws.send(frame)) return SendResult.NOT_CONNECTED
            log("sent ${message.id} over the WebSocket (${message.text.length} chars, image ${jpeg?.size ?: 0} B)")
            return SendResult.SENT
        }
    }

    /** `POST /upload` (PROTOCOL.md §1.4). True only on `204 No Content`. */
    private suspend fun upload(base: HttpUrl, token: String, message: OutgoingMessage, jpeg: ByteArray): Boolean {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("id", message.id)
            .addFormDataPart("text", message.text)
            .addFormDataPart("source", message.source.wire)
            .addFormDataPart("image", UPLOAD_FILENAME, jpeg.toRequestBody(JPEG))
            .build()
        val url = EndpointUrls.upload(base)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .signed("POST", url, withKey = false)
            .post(body)
            .build()
        return try {
            client.newCall(request).await().use { response ->
                (response.code == HTTP_NO_CONTENT).also { ok ->
                    if (ok) {
                        log("uploaded ${message.id} (${jpeg.size} B)")
                    } else {
                        log("upload of ${message.id} got HTTP ${response.code}; using the WebSocket")
                    }
                }
            }
        } catch (e: IOException) {
            log("upload of ${message.id} failed (${e.javaClass.simpleName}); using the WebSocket")
            false
        }
    }

    /** Channel mode keeps no conversation state on the client. */
    override fun resetConversation() = Unit

    override fun answerConfirm(id: String, allow: Boolean): Boolean = sendFrame(PhoneFrame.ConfirmAnswer(id, allow))

    override fun sendActionResult(id: String, ok: Boolean, text: String): Boolean = sendFrame(PhoneFrame.ActionResult(id, ok, text))

    override fun sendNotice(notice: Notice): Boolean = sendFrame(PhoneFrame.NoticeFrame(notice))

    override fun setProfile(profile: PhoneProfile) {
        val hello = hello ?: return
        val changed = synchronized(lock) {
            (this.profile != profile).also { this.profile = profile }
        }
        if (changed) sendFrame(hello.copy(profile = profile))
    }

    /** Over the confirmed connection only; false when there is none. */
    private fun sendFrame(frame: PhoneFrame): Boolean = synchronized(lock) {
        val ws = socket
        if (ws == null || _connection.value != ConnectionState.Connected) return false
        ws.send(ChannelCodec.encode(frame)).also { sent -> log("sent ${frame.javaClass.simpleName.lowercase()}${if (sent) "" else " failed"}") }
    }

    /** The phone's signature for [method] [url] (PROTOCOL.md §1.9); nothing without a key. */
    private fun Request.Builder.signed(method: String, url: HttpUrl, withKey: Boolean): Request.Builder = apply {
        device?.headers(method, url.encodedPath, withKey)?.forEach { (name, value) -> header(name, value) }
    }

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
        val url = EndpointUrls.webSocket(base)
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${ep.token}")
            .signed("GET", url, withKey = true)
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
                        hello?.let { webSocket.send(ChannelCodec.encode(it.copy(profile = profile))) }
                    }
                    is ServerFrame.Reply -> emitLocked(
                        ServerEvent.Reply(
                            id = frame.id,
                            text = frame.text,
                            audioUrl = frame.audioPath?.let { path -> baseUrl?.let { EndpointUrls.resolve(it, path) } },
                        ),
                    )
                    is ServerFrame.Thinking -> emitLocked(ServerEvent.Thinking(frame.text))
                    is ServerFrame.Confirm -> emitLocked(ServerEvent.ConfirmRequest(frame.prompt))
                    is ServerFrame.ConfirmClosed -> emitLocked(ServerEvent.ConfirmClosed(frame.id))
                    is ServerFrame.Action -> emitLocked(ServerEvent.ActionRequest(frame.id, frame.name, frame.args))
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
                } else if (response?.code == HTTP_FORBIDDEN) {
                    failLocked(ConnectionFailure.NotPaired)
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
        private const val HTTP_FORBIDDEN = 403
        private const val EVENT_BUFFER = 256
        private const val HTTP_NO_CONTENT = 204

        /** PROTOCOL.md §1.3 (iOS SessionViewModel.swift:356): larger JPEGs use `POST /upload`. */
        const val UPLOAD_THRESHOLD_BYTES = 100_000

        /** The server takes the saved file's extension from this name (PROTOCOL.md §1.4). */
        private const val UPLOAD_FILENAME = "frame.jpg"
        private val JPEG = "image/jpeg".toMediaType()
    }
}
