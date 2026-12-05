package com.noxideus.visionclaude.core.network.gateway

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.ConnectionMode
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.ServerEndpoint
import com.noxideus.visionclaude.core.model.ServerType
import com.noxideus.visionclaude.core.network.Backoff
import com.noxideus.visionclaude.core.network.OutgoingMessage
import com.noxideus.visionclaude.core.network.RequestFailure
import com.noxideus.visionclaude.core.network.SendResult
import com.noxideus.visionclaude.core.network.ServerEvent
import com.noxideus.visionclaude.core.network.health.HealthProbe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** Real sockets against MockWebServer, so these run in real time with short intervals. */
class GatewayTransportTest {

    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private val client = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).build()

    /** Every request the server saw, in order. */
    private val requests = CopyOnWriteArrayList<RecordedRequest>()

    @Volatile private var healthResponse: () -> MockResponse = { json(GATEWAY_HEALTH) }

    @Volatile private var toolsResponse: () -> MockResponse = { json("""{"count":0,"tools":[]}""") }

    private val chatResponses = java.util.concurrent.LinkedBlockingQueue<MockResponse>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return when (request.url.encodedPath) {
                    "/health" -> healthResponse()
                    "/tools" -> toolsResponse()
                    "/chat" -> chatResponses.poll(5, TimeUnit.SECONDS) ?: MockResponse.Builder().code(599).build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun endpoint(key: String = "") =
        ServerEndpoint(server.hostName, server.port, token = "", mode = ConnectionMode.GATEWAY, gatewayKey = key)

    private fun transport(pollIntervalMs: Long = 60_000, chatTimeoutMs: Long = 5_000) = GatewayTransport(
        client = client,
        health = HealthProbe(client, timeoutMs = 2_000),
        scope = scope,
        backoff = Backoff(baseMs = 50, maxMs = 200, jitter = 0.0),
        pollIntervalMs = pollIntervalMs,
        chatTimeoutMs = chatTimeoutMs,
    )

    private suspend fun GatewayTransport.awaitState(predicate: (ConnectionState) -> Boolean): ConnectionState =
        withTimeout(5_000) { connection.first(predicate) }

    private suspend fun GatewayTransport.connected(key: String = ""): GatewayTransport = apply {
        connect(endpoint(key))
        awaitState { it == ConnectionState.Connected }
    }

    private fun paths() = requests.map { it.url.encodedPath }

    private fun RecordedRequest.json(): JsonObject = Json.parseToJsonElement(body!!.utf8()).jsonObject

    private fun message(id: String = "android-1-1", text: String = "[Mode: General] …\n\nUser: hi", jpeg: ByteArray? = null) =
        OutgoingMessage(id, text, FrameSourceType.PHONE, jpeg)

    // -----------------------------------------------------------------------------------------
    // Connecting
    // -----------------------------------------------------------------------------------------

    @Test
    fun `connects once health answers as the gateway and the key is accepted`() = runBlocking {
        val transport = transport()
        transport.connect(endpoint(key = "k-123"))
        assertThat(transport.connection.value).isEqualTo(ConnectionState.Connecting(0))

        transport.awaitState { it == ConnectionState.Connected }

        assertThat(paths()).containsExactly("/health", "/tools").inOrder()
        assertThat(requests[0].headers["X-Gateway-Key"]).isNull() // /health needs no key
        assertThat(requests[1].headers["X-Gateway-Key"]).isEqualTo("k-123")
    }

    @Test
    fun `no key, no header`() = runBlocking {
        transport().connected()

        assertThat(requests.last().url.encodedPath).isEqualTo("/tools")
        assertThat(requests.last().headers["X-Gateway-Key"]).isNull()
    }

    @Test
    fun `a rejected key stops without retrying`() = runBlocking {
        toolsResponse = { json("""{"error":"Unauthorized — provide X-Gateway-Key header"}""", code = 401) }
        val transport = transport()
        transport.connect(endpoint(key = "wrong"))

        transport.awaitState { it == ConnectionState.KeyRejected }
        delay(300)

        assertThat(transport.connection.value).isEqualTo(ConnectionState.KeyRejected)
        assertThat(paths()).containsExactly("/health", "/tools").inOrder()
    }

    @Test
    fun `the channel server at this address stops with wrong server`() = runBlocking {
        healthResponse = { json("""{"status":"ok","mode":"channel","clients":1,"tts":false,"auth":"required"}""") }
        val transport = transport()
        transport.connect(endpoint())

        assertThat(transport.awaitState { it is ConnectionState.WrongServer })
            .isEqualTo(ConnectionState.WrongServer(ServerType.CHANNEL))
        delay(300)
        assertThat(paths()).containsExactly("/health")
        Unit
    }

    @Test
    fun `an unreachable gateway is retried with backoff until it answers`() = runBlocking {
        var calls = 0
        healthResponse = { if (++calls <= 2) MockResponse.Builder().code(503).build() else json(GATEWAY_HEALTH) }
        val transport = transport()
        transport.connect(endpoint())

        val reconnecting = transport.awaitState { it is ConnectionState.Reconnecting } as ConnectionState.Reconnecting
        assertThat(reconnecting.cause).isEqualTo(ConnectionFailure.HttpError(503))
        transport.awaitState { it == ConnectionState.Connected }
        assertThat(paths()).containsExactly("/health", "/health", "/health", "/tools").inOrder()
    }

    @Test
    fun `the health poll notices a gateway that went away`() = runBlocking {
        val transport = transport(pollIntervalMs = 100).connected()

        healthResponse = { MockResponse.Builder().code(502).build() }
        val reconnecting = transport.awaitState { it is ConnectionState.Reconnecting } as ConnectionState.Reconnecting
        assertThat(reconnecting.cause).isEqualTo(ConnectionFailure.HttpError(502))

        healthResponse = { json(GATEWAY_HEALTH) }
        transport.awaitState { it == ConnectionState.Connected }
        // The key was checked once for this Connect, not again after the outage.
        assertThat(paths().count { it == "/tools" }).isEqualTo(1)
    }

    @Test
    fun `disconnect stops polling`() = runBlocking {
        val transport = transport(pollIntervalMs = 50).connected()
        transport.disconnect()
        assertThat(transport.connection.value).isEqualTo(ConnectionState.Idle)
        val count = requests.size

        delay(300)
        assertThat(requests.size).isEqualTo(count)
    }

    // -----------------------------------------------------------------------------------------
    // /chat
    // -----------------------------------------------------------------------------------------

    @Test
    fun `first turn has the image and no conversation id, the next one keeps the id (PROTOCOL 5)`() = runBlocking {
        val transport = transport().connected(key = "k-123")
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
        chatResponses += json(
            """{"text":"A red mug.","tool_calls":[{"name":"slack_send","result":{"ok":true}},{"name":"calendar_list","result":[1,2]}],"conversation_id":"6f1c-uuid"}""",
        )

        val reply = async { withTimeout(5_000) { transport.events.first() } }
        delay(50) // let the collector subscribe
        assertThat(transport.send(message(jpeg = jpeg))).isEqualTo(SendResult.SENT)

        assertThat(reply.await()).isEqualTo(
            ServerEvent.Reply("gw-android-1-1", "A red mug.", audioUrl = null, toolNames = listOf("slack_send", "calendar_list")),
        )
        val first = requests.last { it.url.encodedPath == "/chat" }
        assertThat(first.method).isEqualTo("POST")
        assertThat(first.headers["X-Gateway-Key"]).isEqualTo("k-123")
        assertThat(first.headers["Content-Type"]).startsWith("application/json")
        val firstBody = first.json()
        assertThat(firstBody.keys).containsExactly("text", "images").inOrder()
        assertThat(firstBody["text"]!!.jsonPrimitive.content).isEqualTo("[Mode: General] …\n\nUser: hi")
        assertThat(firstBody["images"]!!.jsonArray.map { it.jsonPrimitive.content })
            .containsExactly(Base64.getEncoder().encodeToString(jpeg))

        chatResponses += json("""{"text":"Still a mug.","tool_calls":[],"conversation_id":"6f1c-uuid"}""")
        val second = async { withTimeout(5_000) { transport.events.first() } }
        delay(50)
        transport.send(message(id = "android-1-2"))
        assertThat((second.await() as ServerEvent.Reply).toolNames).isEmpty()

        val secondBody = requests.last { it.url.encodedPath == "/chat" }.json()
        assertThat(secondBody.keys).containsExactly("text", "images", "conversation_id").inOrder()
        assertThat(secondBody["images"]!!.jsonArray).isEmpty()
        assertThat(secondBody["conversation_id"]!!.jsonPrimitive.content).isEqualTo("6f1c-uuid")
    }

    @Test
    fun `reset drops the conversation id`() = runBlocking {
        val transport = transport().connected()
        chatResponses += json("""{"text":"One.","tool_calls":[],"conversation_id":"conv-1"}""")
        val first = async { withTimeout(5_000) { transport.events.first() } }
        delay(50)
        transport.send(message())
        first.await()

        transport.resetConversation()
        chatResponses += json("""{"text":"Two.","tool_calls":[],"conversation_id":"conv-2"}""")
        val second = async { withTimeout(5_000) { transport.events.first() } }
        delay(50)
        transport.send(message(id = "android-1-2"))
        second.await()

        assertThat(requests.last { it.url.encodedPath == "/chat" }.json().keys).doesNotContain("conversation_id")
    }

    @Test
    fun `429 reports the wait the server asks for`() = runBlocking {
        val transport = transport().connected()
        chatResponses += json("""{"error":"Too many requests — try again later","retryAfter":17}""", code = 429)

        val event = async { withTimeout(5_000) { transport.events.first() } }
        delay(50)
        transport.send(message())

        assertThat(event.await()).isEqualTo(ServerEvent.RequestFailed("android-1-1", RequestFailure.RateLimited(17)))
        assertThat(transport.connection.value).isEqualTo(ConnectionState.Connected)
    }

    @Test
    fun `500 carries the server's error text`() = runBlocking {
        val transport = transport().connected()
        chatResponses += json("""{"error":"MCP server slack crashed"}""", code = 500)

        val event = async { withTimeout(5_000) { transport.events.first() } }
        delay(50)
        transport.send(message())

        assertThat(event.await())
            .isEqualTo(ServerEvent.RequestFailed("android-1-1", RequestFailure.ServerError(500, "MCP server slack crashed")))
    }

    @Test
    fun `401 on chat stops the connection`() = runBlocking {
        val transport = transport().connected()
        chatResponses += json("""{"error":"Unauthorized — provide X-Gateway-Key header"}""", code = 401)

        val event = async { withTimeout(5_000) { transport.events.first() } }
        delay(50)
        transport.send(message())

        assertThat(event.await()).isEqualTo(ServerEvent.RequestFailed("android-1-1", RequestFailure.KeyRejected))
        assertThat(transport.connection.value).isEqualTo(ConnectionState.KeyRejected)
    }

    @Test
    fun `a 200 that is not a chat response`() = runBlocking {
        val transport = transport().connected()
        chatResponses += MockResponse.Builder().code(200).body("<html>proxy</html>").build()

        val event = async { withTimeout(5_000) { transport.events.first() } }
        delay(50)
        transport.send(message())

        assertThat(event.await()).isEqualTo(ServerEvent.RequestFailed("android-1-1", RequestFailure.InvalidResponse))
    }

    @Test
    fun `no answer within the timeout`() = runBlocking {
        val transport = transport(chatTimeoutMs = 300).connected()
        chatResponses += json("""{"text":"late","tool_calls":[]}""").newBuilder().headersDelay(2, TimeUnit.SECONDS).build()

        val event = async { withTimeout(5_000) { transport.events.first() } }
        delay(50)
        transport.send(message())

        assertThat(event.await()).isEqualTo(ServerEvent.RequestFailed("android-1-1", RequestFailure.Timeout))
    }

    @Test
    fun `nothing is sent before the gateway answered`() = runBlocking {
        healthResponse = { MockResponse.Builder().code(503).build() }
        val transport = transport()
        transport.connect(endpoint())

        assertThat(transport.send(message())).isEqualTo(SendResult.NOT_CONNECTED)
        assertThat(paths()).doesNotContain("/chat")
    }

    private companion object {
        const val GATEWAY_HEALTH =
            """{"status":"ok","uptime":123.4,"mcp":{"servers":[],"totalTools":0},"skills":{"count":0,"loaded":[]},"conversations":0}"""
    }
}
