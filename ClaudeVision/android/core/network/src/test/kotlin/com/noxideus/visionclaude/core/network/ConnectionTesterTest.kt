package com.noxideus.visionclaude.core.network

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.ConnectionMode
import com.noxideus.visionclaude.core.model.ServerEndpoint
import com.noxideus.visionclaude.core.model.ServerType
import com.noxideus.visionclaude.core.model.UnreachableReason
import com.noxideus.visionclaude.core.network.health.HealthProbe
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class ConnectionTesterTest {

    private lateinit var server: MockWebServer
    private val client = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).build()
    private val tester = ConnectionTester(client, HealthProbe(client), handshakeTimeoutMs = 500)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun endpoint(mode: ConnectionMode = ConnectionMode.AUTO, key: String = "") =
        ServerEndpoint(server.hostName, server.port, "token-123", mode, key)

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun upgrade(sendStatus: Boolean) = MockResponse.Builder().webSocketUpgrade(
        object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (sendStatus) webSocket.send("""{"type":"status","status":"connected"}""")
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
        },
    ).build()

    @Test
    fun `channel server with a valid token`() = runBlocking {
        server.enqueue(json(CHANNEL_HEALTH))
        server.enqueue(upgrade(sendStatus = true))

        assertThat(tester.test(endpoint())).isEqualTo(ConnectionTestResult.ChannelOk(clients = 0, serverTts = false))

        val health = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertThat(health.url.encodedPath).isEqualTo("/health")
        val ws = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertThat(ws.url.encodedPath).isEqualTo("/ws")
        assertThat(ws.headers["Authorization"]).isEqualTo("Bearer token-123")
    }

    @Test
    fun `channel server with a wrong token`() = runBlocking {
        server.enqueue(json(CHANNEL_HEALTH))
        server.enqueue(json("""{"error":"unauthorized"}""", code = 401))

        assertThat(tester.test(endpoint())).isEqualTo(ConnectionTestResult.TokenRejected)
    }

    @Test
    fun `channel server that never confirms`() = runBlocking {
        server.enqueue(json(CHANNEL_HEALTH))
        server.enqueue(upgrade(sendStatus = false))

        assertThat(tester.test(endpoint())).isEqualTo(ConnectionTestResult.NoHandshake)
    }

    @Test
    fun `gateway server has its key checked on tools, without a websocket probe`() = runBlocking {
        server.enqueue(json(GATEWAY_HEALTH))
        server.enqueue(json("""{"count":0,"tools":[]}"""))

        assertThat(tester.test(endpoint(mode = ConnectionMode.GATEWAY, key = "gk-1"))).isEqualTo(ConnectionTestResult.GatewayOk)
        assertThat(server.takeRequest(1, TimeUnit.SECONDS)!!.url.encodedPath).isEqualTo("/health")
        val tools = server.takeRequest(1, TimeUnit.SECONDS)!!
        assertThat(tools.url.encodedPath).isEqualTo("/tools")
        assertThat(tools.headers["X-Gateway-Key"]).isEqualTo("gk-1")
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test
    fun `gateway server with a wrong key`() = runBlocking {
        server.enqueue(json(GATEWAY_HEALTH))
        server.enqueue(json("""{"error":"Unauthorized — provide X-Gateway-Key header"}""", code = 401))

        assertThat(tester.test(endpoint(mode = ConnectionMode.AUTO, key = "nope"))).isEqualTo(ConnectionTestResult.GatewayKeyRejected)
    }

    @Test
    fun `the mode asks for the other server`() = runBlocking {
        server.enqueue(json(GATEWAY_HEALTH))
        assertThat(tester.test(endpoint(mode = ConnectionMode.CHANNEL))).isEqualTo(ConnectionTestResult.WrongServer(ServerType.GATEWAY))

        server.enqueue(json(CHANNEL_HEALTH))
        assertThat(tester.test(endpoint(mode = ConnectionMode.GATEWAY))).isEqualTo(ConnectionTestResult.WrongServer(ServerType.CHANNEL))
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test
    fun `something else answering health`() = runBlocking {
        server.enqueue(MockResponse.Builder().body("<html>router</html>").build())

        assertThat(tester.test(endpoint())).isEqualTo(ConnectionTestResult.UnknownServer)
    }

    @Test
    fun `health http error`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(503).build())

        assertThat(tester.test(endpoint())).isEqualTo(ConnectionTestResult.HttpError(503))
    }

    @Test
    fun `nothing listening`() = runBlocking {
        val deadPort = MockWebServer().run { start(); val p = port; close(); p }

        assertThat(tester.test(ServerEndpoint(server.hostName, deadPort, "t")))
            .isEqualTo(ConnectionTestResult.Unreachable(UnreachableReason.REFUSED))
    }

    @Test
    fun `invalid address`() = runBlocking {
        assertThat(tester.test(ServerEndpoint("http://x", 18790, "t"))).isEqualTo(ConnectionTestResult.InvalidAddress)
    }

    private companion object {
        const val GATEWAY_HEALTH = """{"status":"ok","uptime":12.5,"mcp":{"servers":[],"totalTools":0}}"""
        const val CHANNEL_HEALTH = """{"status":"ok","mode":"channel","clients":0,"tts":false,"auth":"required"}"""
    }
}
