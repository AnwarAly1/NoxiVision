package com.noxideus.visionclaude.core.network.channel

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.ServerEndpoint
import com.noxideus.visionclaude.core.model.UnreachableReason
import com.noxideus.visionclaude.core.network.Backoff
import com.noxideus.visionclaude.core.network.OutgoingMessage
import com.noxideus.visionclaude.core.network.SendResult
import com.noxideus.visionclaude.core.network.ServerEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Real sockets against MockWebServer, so these run in real time with short
 * backoff delays.
 */
class ChannelTransportTest {

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private val client = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).build()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun endpoint(token: String = TOKEN) = ServerEndpoint(server.hostName, server.port, token)

    private fun transport(
        backoff: Backoff = Backoff(baseMs = 50, maxMs = 200, jitter = 0.0),
        handshakeTimeoutMs: Long = 5_000,
    ) = ChannelTransport(client, scope, backoff, handshakeTimeoutMs)

    /** Server side of an upgrade that sends the given frames as soon as it opens. */
    private fun upgrade(vararg frames: String, onOpen: (WebSocket) -> Unit = {}): MockResponse =
        MockResponse.Builder().webSocketUpgrade(
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    frames.forEach { webSocket.send(it) }
                    onOpen(webSocket)
                }

                // Answer the client's close frame, as the real server does.
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }
            },
        ).build()

    private suspend fun ChannelTransport.await(predicate: (ConnectionState) -> Boolean): ConnectionState =
        withTimeout(5_000) { connection.first(predicate) }

    @Test
    fun `sends the token as a Bearer header only, and connects after the status frame`() = runBlocking {
        server.enqueue(upgrade(STATUS_CONNECTED))
        val transport = transport()

        transport.connect(endpoint())
        transport.await { it == ConnectionState.Connected }

        val request = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertThat(request.headers["Authorization"]).isEqualTo("Bearer $TOKEN")
        assertThat(request.url.encodedPath).isEqualTo("/ws")
        assertThat(request.url.querySize).isEqualTo(0)
        assertThat(request.url.toString()).doesNotContain(TOKEN)
        transport.disconnect()
    }

    @Test
    fun `an open socket without the status frame is still connecting`() = runBlocking {
        val serverSocket = AtomicReference<WebSocket>()
        server.enqueue(upgrade { serverSocket.set(it) })
        val transport = transport()

        transport.connect(endpoint())
        withTimeout(5_000) { while (serverSocket.get() == null) delay(10) }
        delay(200)
        assertThat(transport.connection.value).isEqualTo(ConnectionState.Connecting(attempt = 0))

        serverSocket.get().send(STATUS_CONNECTED)
        transport.await { it == ConnectionState.Connected }
        transport.disconnect()
    }

    @Test
    fun `no status frame in time means a handshake timeout and a retry`() = runBlocking {
        server.enqueue(upgrade())
        server.enqueue(upgrade(STATUS_CONNECTED))
        val transport = transport(backoff = Backoff(baseMs = 300, maxMs = 300, jitter = 0.0), handshakeTimeoutMs = 200)

        transport.connect(endpoint())
        val reconnecting = transport.await { it is ConnectionState.Reconnecting } as ConnectionState.Reconnecting
        assertThat(reconnecting.cause).isEqualTo(ConnectionFailure.HandshakeTimeout)
        transport.await { it == ConnectionState.Connected }
        transport.disconnect()
    }

    @Test
    fun `401 means token rejected and no retry`() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(401)
                .addHeader("Content-Type", "application/json")
                .body("""{"error":"unauthorized","hint":"Set the channel token in iOS app Settings → Channel Token"}""")
                .build(),
        )
        val transport = transport()

        transport.connect(endpoint(token = "wrong"))
        transport.await { it == ConnectionState.AuthFailed }
        delay(500) // ten backoff periods
        assertThat(server.requestCount).isEqualTo(1)
        assertThat(transport.connection.value).isEqualTo(ConnectionState.AuthFailed)

        transport.retryNow() // network-regained fast path must not retry a rejected token
        delay(200)
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `server closing the socket triggers a reconnect, and the attempt counter resets`() = runBlocking {
        server.enqueue(upgrade(STATUS_CONNECTED) { it.close(1001, "server restarting") })
        server.enqueue(upgrade(STATUS_CONNECTED))
        val transport = transport(backoff = Backoff(baseMs = 300, maxMs = 300, jitter = 0.0))

        transport.connect(endpoint())
        val reconnecting = transport.await { it is ConnectionState.Reconnecting } as ConnectionState.Reconnecting
        assertThat(reconnecting.attempt).isEqualTo(1)
        assertThat(reconnecting.delayMs).isEqualTo(300)
        assertThat(reconnecting.cause).isEqualTo(ConnectionFailure.Dropped)

        transport.await { it == ConnectionState.Connected }
        assertThat(server.requestCount).isEqualTo(2)
        transport.disconnect()
    }

    @Test
    fun `unreachable server keeps retrying with growing attempt numbers`() = runBlocking {
        val deadPort = MockWebServer().run { start(); val p = port; close(); p }
        val transport = transport()

        transport.connect(ServerEndpoint(server.hostName, deadPort, TOKEN))
        val first = transport.await { it is ConnectionState.Reconnecting } as ConnectionState.Reconnecting
        assertThat(first.cause).isEqualTo(ConnectionFailure.Unreachable(UnreachableReason.REFUSED))
        transport.await { it is ConnectionState.Reconnecting && it.attempt >= 3 }
        transport.disconnect()
        assertThat(transport.connection.value).isEqualTo(ConnectionState.Idle)
    }

    @Test
    fun `retryNow skips the remaining backoff`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(500).body("boom").build())
        server.enqueue(upgrade(STATUS_CONNECTED))
        val transport = transport(backoff = Backoff(baseMs = 60_000, maxMs = 60_000, jitter = 0.0))

        transport.connect(endpoint())
        val reconnecting = transport.await { it is ConnectionState.Reconnecting } as ConnectionState.Reconnecting
        assertThat(reconnecting.cause).isEqualTo(ConnectionFailure.HttpError(500))

        transport.retryNow()
        transport.await { it == ConnectionState.Connected }
        transport.disconnect()
    }

    @Test
    fun `disconnect goes idle and stops retrying`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(500).build())
        server.enqueue(upgrade(STATUS_CONNECTED))
        val transport = transport(backoff = Backoff(baseMs = 100, maxMs = 100, jitter = 0.0))

        transport.connect(endpoint())
        transport.await { it is ConnectionState.Reconnecting }
        transport.disconnect()
        assertThat(transport.connection.value).isEqualTo(ConnectionState.Idle)
        delay(400)
        assertThat(server.requestCount).isEqualTo(1)
        assertThat(transport.connection.value).isEqualTo(ConnectionState.Idle)
    }

    @Test
    fun `reply and thinking frames become events, unknown and malformed frames are ignored`() = runBlocking {
        server.enqueue(
            upgrade(
                STATUS_CONNECTED,
                """{"type":"something_new","x":1}""",
                "not json",
                """{"type":"thinking","text":"Looking…"}""",
                """{"type":"reply","id":"vc1-1","text":"A red mug.","audio_url":"/files/tts-1.mp3"}""",
                """{"type":"reply","id":"vc1-1","text":"A red ceramic mug."}""",
            ),
        )
        val transport = transport()
        val events = async { withTimeout(5_000) { transport.events.take(3).toList() } }
        delay(50) // let the collector subscribe; events are not replayed

        transport.connect(endpoint())

        val base = "http://${server.hostName}:${server.port}"
        assertThat(events.await()).containsExactly(
            ServerEvent.Thinking("Looking…"),
            ServerEvent.Reply("vc1-1", "A red mug.", "$base/files/tts-1.mp3"),
            ServerEvent.Reply("vc1-1", "A red ceramic mug.", null),
        ).inOrder()
        assertThat(transport.connection.value).isEqualTo(ConnectionState.Connected)
        transport.disconnect()
    }

    @Test
    fun `connect is idempotent - only one socket stays open`() = runBlocking {
        val open = AtomicInteger(0)
        fun countingUpgrade() = MockResponse.Builder().webSocketUpgrade(
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    open.incrementAndGet()
                    webSocket.send(STATUS_CONNECTED)
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    open.decrementAndGet()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    open.decrementAndGet()
                }
            },
        ).build()
        repeat(3) { server.enqueue(countingUpgrade()) }
        val transport = transport()

        transport.connect(endpoint())
        transport.await { it == ConnectionState.Connected }
        transport.connect(endpoint())
        transport.connect(endpoint())
        transport.await { it == ConnectionState.Connected }

        withTimeout(5_000) { while (open.get() != 1) delay(20) }
        delay(200)
        assertThat(open.get()).isEqualTo(1)
        transport.disconnect()
    }

    @Test
    fun `send writes the client frame once connected`() = runBlocking {
        val received = LinkedBlockingQueue<String>()
        server.enqueue(
            MockResponse.Builder().webSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        webSocket.send(STATUS_CONNECTED)
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        received.put(text)
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                    }
                },
            ).build(),
        )
        val transport = transport()
        transport.connect(endpoint())
        transport.await { it == ConnectionState.Connected }

        val result = transport.send(OutgoingMessage("android-1-1", "[Mode: General] P\n\nUser: hi", FrameSourceType.PHONE))

        assertThat(result).isEqualTo(SendResult.SENT)
        assertThat(received.poll(2, TimeUnit.SECONDS))
            .isEqualTo("""{"id":"android-1-1","text":"[Mode: General] P\n\nUser: hi","source":"iphone"}""")
        transport.disconnect()
    }

    @Test
    fun `send before the status frame or after disconnect sends nothing`() = runBlocking {
        val serverSocket = AtomicReference<WebSocket>()
        server.enqueue(upgrade { serverSocket.set(it) })
        val transport = transport()
        val message = OutgoingMessage("android-1-1", "hi", FrameSourceType.PHONE)

        assertThat(transport.send(message)).isEqualTo(SendResult.NOT_CONNECTED)
        transport.connect(endpoint())
        withTimeout(5_000) { while (serverSocket.get() == null) delay(10) }
        assertThat(transport.send(message)).isEqualTo(SendResult.NOT_CONNECTED)

        transport.disconnect()
        assertThat(transport.send(message)).isEqualTo(SendResult.NOT_CONNECTED)
    }

    /** Server side that confirms the connection and records the client's text frames. */
    private fun recordingUpgrade(received: LinkedBlockingQueue<String>) = MockResponse.Builder().webSocketUpgrade(
        object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(STATUS_CONNECTED)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                received.put(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
        },
    ).build()

    private suspend fun connectedTransport(received: LinkedBlockingQueue<String>, vararg then: MockResponse): ChannelTransport {
        server.enqueue(recordingUpgrade(received))
        then.forEach(server::enqueue)
        val transport = transport()
        transport.connect(endpoint())
        transport.await { it == ConnectionState.Connected }
        server.takeRequest(1, TimeUnit.SECONDS) // the upgrade
        return transport
    }

    private fun jpegOf(size: Int) = ByteArray(size) { (it % 251).toByte() }

    @Test
    fun `a JPEG over 100 000 bytes is uploaded as multipart, not sent on the socket`() = runBlocking {
        val received = LinkedBlockingQueue<String>()
        val transport = connectedTransport(received, MockResponse.Builder().code(204).build())
        val jpeg = jpegOf(100_001)

        val result = transport.send(OutgoingMessage("android-1-1", "[Mode: General] P\n\nUser: hi", FrameSourceType.PHONE, jpeg))

        assertThat(result).isEqualTo(SendResult.SENT)
        val upload = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertThat(upload.method).isEqualTo("POST")
        assertThat(upload.url.encodedPath).isEqualTo("/upload")
        assertThat(upload.headers["Authorization"]).isEqualTo("Bearer $TOKEN")
        assertThat(upload.headers["Content-Type"]).startsWith("multipart/form-data; boundary=")
        val body = upload.body!!.toByteArray()
        val text = String(body, Charsets.ISO_8859_1)
        assertThat(text).contains("Content-Disposition: form-data; name=\"id\"\r\n\r\nandroid-1-1\r\n")
        assertThat(text).contains("name=\"source\"\r\n\r\niphone\r\n")
        assertThat(text).contains("[Mode: General] P\n\nUser: hi")
        assertThat(text).contains("Content-Disposition: form-data; name=\"image\"; filename=\"frame.jpg\"\r\nContent-Type: image/jpeg")
        assertThat(String(jpeg, Charsets.ISO_8859_1) in text).isTrue()
        assertThat(received.poll(300, TimeUnit.MILLISECONDS)).isNull()
        transport.disconnect()
    }

    @Test
    fun `exactly 100 000 bytes still goes over the socket as base64`() = runBlocking {
        val received = LinkedBlockingQueue<String>()
        val transport = connectedTransport(received)
        val jpeg = jpegOf(100_000)

        assertThat(transport.send(OutgoingMessage("android-1-2", "hi", FrameSourceType.PHONE, jpeg))).isEqualTo(SendResult.SENT)

        val frame = received.poll(2, TimeUnit.SECONDS)!!
        val expected = Base64.getEncoder().encodeToString(jpeg)
        assertThat(frame).isEqualTo("""{"id":"android-1-2","text":"hi","source":"iphone","image":"$expected"}""")
        assertThat(server.takeRequest(300, TimeUnit.MILLISECONDS)).isNull()
        transport.disconnect()
    }

    @Test
    fun `a failed upload falls back to the socket with the image`() = runBlocking {
        val received = LinkedBlockingQueue<String>()
        val transport = connectedTransport(received, MockResponse.Builder().code(500).build())
        val jpeg = jpegOf(150_000)

        assertThat(transport.send(OutgoingMessage("android-1-3", "hi", FrameSourceType.GLASSES, jpeg))).isEqualTo(SendResult.SENT)

        assertThat(server.takeRequest(2, TimeUnit.SECONDS)!!.url.encodedPath).isEqualTo("/upload")
        val frame = received.poll(2, TimeUnit.SECONDS)!!
        assertThat(frame).startsWith("""{"id":"android-1-3","text":"hi","source":"rayban","image":"""")
        assertThat(frame).contains(Base64.getEncoder().encodeToString(jpeg))
        transport.disconnect()
    }

    private companion object {
        const val TOKEN = "0123456789abcdef0123456789abcdef"
        const val STATUS_CONNECTED = """{"type":"status","status":"connected"}"""
    }
}
