package com.noxideus.noxivision.core.network

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.BuiltInModes
import com.noxideus.noxivision.core.model.Clock
import com.noxideus.noxivision.core.model.CodeType
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.DetectedCode
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.ModeDraft
import com.noxideus.noxivision.core.model.Notice
import com.noxideus.noxivision.core.model.ServerEndpoint
import com.noxideus.noxivision.core.model.scanMessage
import com.noxideus.noxivision.core.model.wireText
import com.noxideus.noxivision.core.network.channel.ChannelTransport
import com.noxideus.noxivision.core.network.channel.DeviceAuth
import com.noxideus.noxivision.core.network.channel.JvmDeviceKey
import com.noxideus.noxivision.core.network.channel.PhoneFrame
import com.noxideus.noxivision.core.network.health.HealthProbe
import com.noxideus.noxivision.core.network.health.HealthResult
import com.noxideus.noxivision.core.network.health.ServerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Runs the transport against the real channel server (`channel/server.ts`),
 * playing Claude's side over MCP stdio: it reads the channel notifications and
 * calls the `reply` and `edit_message` tools.
 *
 * Opt-in, needs Bun:
 *   ./gradlew :core:network:test -PchannelServer=/abs/path/channel/server.ts
 *
 * Isolated: temporary HOME (nothing under ~/.claude), fixed token (no token file),
 * empty ElevenLabs key (no TTS calls), NOXIVISION_NO_BROWSER and no-op `open`/`xdg-open` (never a browser window).
 */
class ChannelServerIntegrationTest {

    private val serverTs: String? = System.getProperty("vc.channelServer")
    private val client = OkHttpClient.Builder().connectTimeout(2, TimeUnit.SECONDS).build()
    private lateinit var scope: CoroutineScope
    private lateinit var home: File
    private var server: RealServer? = null

    @Before
    fun setUp() {
        assumeTrue("set -PchannelServer=/abs/path/server.ts to run", !serverTs.isNullOrBlank())
        assumeTrue("bun not found on PATH", bunPath() != null)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        home = Files.createTempDirectory("vc-it-home").toFile()
    }

    @After
    fun tearDown() {
        if (!::scope.isInitialized) return
        scope.cancel()
        server?.stop()
        home.deleteRecursively()
    }

    @Test
    fun `health identifies the channel server`() = runBlocking {
        val server = start()
        val result = HealthProbe(client).check(server.endpoint())
        assertThat(result).isEqualTo(
            HealthResult.Ok(
                ServerKind.Channel(
                    clients = 0,
                    tts = false,
                    authRequired = true,
                    features = setOf("confirm", "actions", "notices", "devices"),
                    deviceKeys = "off",
                ),
            ),
        )
    }

    @Test
    fun `with device keys required, the first phone pairs and signs, others are refused`() = runBlocking {
        // The server trusts callers on its own loopback without a key (`noxivision.sh ask` in the
        // box's container); a phone comes from elsewhere, here this machine's own network address.
        val host = lanAddress()
        assumeTrue("no network address other than loopback", host != null)
        val server = start(deviceKeys = "required")
        val phone = DeviceAuth(JvmDeviceKey("Galaxy S26"), Clock(System::currentTimeMillis))
        val paired = transport(device = phone)
        paired.connect(server.endpoint(host = host!!))
        paired.await { it == ConnectionState.Connected }

        // A large frame goes by POST /upload, signed for that path.
        val jpeg = ByteArray(150_000) { (it % 251).toByte() }
        assertThat(paired.send(OutgoingMessage("android-1-1", "What is this?", FrameSourceType.PHONE, jpeg))).isEqualTo(SendResult.SENT)
        val meta = server.awaitNotification("notifications/claude/channel")["params"]!!.jsonObject["meta"]!!.jsonObject
        assertThat(File(meta["file_path"]!!.jsonPrimitive.content).length()).isEqualTo(150_000L)

        val unsigned = transport()
        unsigned.connect(server.endpoint(host = host!!))
        val refused = unsigned.await { it is ConnectionState.Reconnecting } as ConnectionState.Reconnecting
        assertThat(refused.cause).isEqualTo(ConnectionFailure.NotPaired)
        unsigned.disconnect()

        // Pairing closed with the first phone: a second one is refused too.
        val other = transport(device = DeviceAuth(JvmDeviceKey("Pixel"), Clock(System::currentTimeMillis)))
        other.connect(server.endpoint(host = host!!))
        assertThat((other.await { it is ConnectionState.Reconnecting } as ConnectionState.Reconnecting).cause).isEqualTo(ConnectionFailure.NotPaired)
        assertThat(ConnectionTester(client, HealthProbe(client), device = DeviceAuth(JvmDeviceKey("Pixel"), Clock(System::currentTimeMillis))).test(server.endpoint(host = host!!)))
            .isEqualTo(ConnectionTestResult.NotPaired)
        other.disconnect()
        paired.disconnect()
    }

    @Test
    fun `a phone tool runs on the phone and its result goes back to Claude`() = runBlocking {
        val server = start()
        val transport = transport(hello = PhoneFrame.Hello("android", listOf("call", "find_contact")))
        transport.connect(server.endpoint())
        transport.await { it == ConnectionState.Connected }
        delay(300) // the hello frame arrives

        val action = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(10_000) { transport.events.first { it is ServerEvent.ActionRequest } as ServerEvent.ActionRequest } }
        val result = async(Dispatchers.IO) { server.callTool("call", """{"to":"Sara"}""") }
        val request = action.await()
        assertThat(request.name).isEqualTo("call")
        assertThat(request.args).isEqualTo(mapOf("to" to "Sara"))
        assertThat(transport.sendActionResult(request.id, ok = true, text = "Calling +212600000000 now.")).isTrue()
        assertThat(result.await()).contains("Calling +212600000000 now.")
        transport.disconnect()
    }

    @Test
    fun `a permission prompt reaches the phone and its answer reaches Claude Code`() = runBlocking {
        val server = start()
        val transport = transport()
        transport.connect(server.endpoint())
        transport.await { it == ConnectionState.Connected }

        val prompt = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(10_000) { transport.events.first { it is ServerEvent.ConfirmRequest } as ServerEvent.ConfirmRequest } }
        server.notify(
            "notifications/claude/channel/permission_request",
            """{"request_id":"abcde","tool_name":"mcp__claude_ai_Gmail__send_message","description":"Send an email","input_preview":"{\"to\":\"sara@example.com\",\"subject\":\"Dinner\"}"}""",
        )
        val confirm = prompt.await().prompt
        assertThat(confirm.app).isEqualTo("Gmail")
        assertThat(confirm.action).isEqualTo("Send message")
        assertThat(confirm.fields.map { it.name to it.value }).containsExactly("To" to "sara@example.com", "Subject" to "Dinner").inOrder()

        assertThat(transport.answerConfirm(confirm.id, allow = true)).isTrue()
        val answer = server.awaitNotification("notifications/claude/channel/permission")["params"]!!.jsonObject
        assertThat(answer["request_id"]!!.jsonPrimitive.content).isEqualTo("abcde")
        assertThat(answer["behavior"]!!.jsonPrimitive.content).isEqualTo("allow")
        transport.disconnect()
    }

    @Test
    fun `a message notice reaches Claude as a notification`() = runBlocking {
        val server = start()
        val transport = transport()
        transport.connect(server.endpoint())
        transport.await { it == ConnectionState.Connected }

        assertThat(transport.sendNotice(Notice("m1", "WhatsApp", "Ali", "are you coming?", "Family"))).isTrue()
        val params = server.awaitNotification("notifications/claude/channel")["params"]!!.jsonObject
        assertThat(params["content"]!!.jsonPrimitive.content)
            .isEqualTo("[Notification] New WhatsApp message from Ali in \"Family\": \"are you coming?\" (message_id m1)")
        assertThat(params["meta"]!!.jsonObject["kind"]!!.jsonPrimitive.content).isEqualTo("notification")
        transport.disconnect()
    }

    @Test
    fun `valid token connects, wrong token is rejected without retries`() = runBlocking {
        val server = start()
        val good = transport()
        good.connect(server.endpoint())
        good.await { it == ConnectionState.Connected }

        val bad = transport()
        bad.connect(server.endpoint(token = "wrong-token"))
        bad.await { it == ConnectionState.AuthFailed }
        delay(600)
        assertThat(bad.connection.value).isEqualTo(ConnectionState.AuthFailed)
        good.disconnect()
    }

    @Test
    fun `test connection reports ok and token rejected`() = runBlocking {
        val server = start()
        val tester = ConnectionTester(client, HealthProbe(client))
        assertThat(tester.test(server.endpoint())).isEqualTo(ConnectionTestResult.ChannelOk(clients = 0, serverTts = false))
        assertThat(tester.test(server.endpoint(token = "nope"))).isEqualTo(ConnectionTestResult.TokenRejected)
    }

    @Test
    fun `reply and edit_message from Claude arrive as events with the same id`() = runBlocking {
        val server = start()
        val transport = transport()
        val events = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(10_000) { transport.events.take(2).toList() } }
        transport.connect(server.endpoint())
        transport.await { it == ConnectionState.Connected }

        val sent = server.callTool("reply", """{"text":"A red mug."}""")
        val id = Regex("""sent (vc\d+-\d+)""").find(sent)!!.groupValues[1]
        server.callTool("edit_message", """{"message_id":"$id","text":"A red ceramic mug."}""")

        assertThat(events.await()).containsExactly(
            ServerEvent.Reply(id, "A red mug.", null),
            ServerEvent.Reply(id, "A red ceramic mug.", null),
        ).inOrder()
        transport.disconnect()
    }

    @Test
    fun `a message sent from the phone reaches Claude as a channel notification`() = runBlocking {
        val server = start()
        val transport = transport()
        transport.connect(server.endpoint())
        transport.await { it == ConnectionState.Connected }

        val text = BuiltInModes.General.wireText("What is this?")
        val result = transport.send(OutgoingMessage("android-1764859200000-1", text, FrameSourceType.PHONE))
        assertThat(result).isEqualTo(SendResult.SENT)

        val params = server.awaitNotification("notifications/claude/channel")["params"]!!.jsonObject
        val meta = params["meta"]!!.jsonObject
        assertThat(params["content"]!!.jsonPrimitive.content).isEqualTo(text)
        assertThat(meta["message_id"]!!.jsonPrimitive.content).isEqualTo("android-1764859200000-1")
        assertThat(meta["source"]!!.jsonPrimitive.content).isEqualTo("iphone")
        assertThat(meta["chat_id"]!!.jsonPrimitive.content).isEqualTo("iphone")
        assertThat(meta).doesNotContainKey("file_path")
        transport.disconnect()
    }

    @Test
    fun `mode prefixes reach Claude unchanged - built-in, custom and a scanned code`() = runBlocking {
        val server = start()
        val transport = transport()
        transport.connect(server.endpoint())
        transport.await { it == ConnectionState.Connected }

        val custom = ModeDraft(
            name = "مساعد الطبخ",
            icon = "fork.knife",
            systemPrompt = "You are a chef.\nAnswer in Arabic when asked in Arabic. Use \"quotes\" & symbols: <ok>.",
        ).toMode("custom_1a2b3c4d")
        val texts = listOf(
            BuiltInModes.Mechanic.wireText("What part is this?"),
            custom.wireText("ماذا أطبخ بهذا؟"),
            BuiltInModes.QrScanner.wireText(DetectedCode(CodeType.QR, "https://example.com/menu?a=1&b=2").scanMessage()),
        )
        texts.forEachIndexed { i, text ->
            assertThat(transport.send(OutgoingMessage("android-1764859200000-${i + 1}", text, FrameSourceType.PHONE)))
                .isEqualTo(SendResult.SENT)
            val params = server.awaitNotification("notifications/claude/channel")["params"]!!.jsonObject
            assertThat(params["content"]!!.jsonPrimitive.content).isEqualTo(text)
        }
        assertThat(texts[0]).startsWith("[Mode: Mechanic] You are an expert automotive mechanic assistant. ")
        assertThat(texts[2]).endsWith("\n\nUser: I scanned a QR code: https://example.com/menu?a=1&b=2. What is this?")
        transport.disconnect()
    }

    @Test
    fun `frames reach Claude as inbox files - large ones by upload, small ones on the socket`() = runBlocking {
        val server = start()
        val transport = transport()
        transport.connect(server.endpoint())
        transport.await { it == ConnectionState.Connected }

        for ((id, size) in listOf("android-1-1" to 250_000, "android-1-2" to 40_000)) {
            val jpeg = ByteArray(size) { (it * 7 % 256).toByte() }
            val text = BuiltInModes.General.wireText("What is this?")
            assertThat(transport.send(OutgoingMessage(id, text, FrameSourceType.PHONE, jpeg))).isEqualTo(SendResult.SENT)

            val params = server.awaitNotification("notifications/claude/channel")["params"]!!.jsonObject
            val meta = params["meta"]!!.jsonObject
            assertThat(meta["message_id"]!!.jsonPrimitive.content).isEqualTo(id)
            assertThat(params["content"]!!.jsonPrimitive.content).isEqualTo(text)
            val saved = File(meta["file_path"]!!.jsonPrimitive.content)
            assertThat(saved.name).matches("""\d+-iphone\.jpg""")
            assertThat(saved.parentFile).isEqualTo(File(home, ".claude/channels/noxivision/inbox"))
            assertThat(saved.readBytes().contentEquals(jpeg)).isTrue()
        }
        transport.disconnect()
    }

    @Test
    fun `server stop means reconnecting, server restart means connected again`() = runBlocking {
        val first = start()
        val transport = transport()
        transport.connect(first.endpoint())
        transport.await { it == ConnectionState.Connected }

        first.stop()
        val reconnecting = transport.await { it is ConnectionState.Reconnecting } as ConnectionState.Reconnecting
        assertThat(reconnecting.cause).isAnyOf(
            ConnectionFailure.Dropped,
            ConnectionFailure.Unreachable(com.noxideus.noxivision.core.model.UnreachableReason.REFUSED),
        )

        start(port = first.port)
        transport.await { it == ConnectionState.Connected }
        transport.disconnect()
    }

    // --- helpers ---

    private fun transport(device: DeviceAuth? = null, hello: PhoneFrame.Hello? = null) =
        ChannelTransport(client, scope, Backoff(baseMs = 100, maxMs = 400, jitter = 0.0), device = device, hello = hello)

    private suspend fun ChannelTransport.await(predicate: (ConnectionState) -> Boolean): ConnectionState =
        withTimeout(15_000) { connection.first(predicate) }

    private fun start(port: Int = freePort(), deviceKeys: String = "off"): RealServer =
        RealServer(File(serverTs!!), port, home, deviceKeys).also { it.start(); server = it }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    /** An IPv4 address of this machine other than loopback, which the server listens on too (0.0.0.0). */
    private fun lanAddress(): String? = NetworkInterface.getNetworkInterfaces().toList()
        .filter { it.isUp && !it.isLoopback }
        .flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
        ?.hostAddress

    private fun bunPath(): String? = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        .map { File(it, "bun") }.firstOrNull { it.canExecute() }?.absolutePath

    private inner class RealServer(private val script: File, val port: Int, private val home: File, private val deviceKeys: String) {
        val token = "it-token-0123456789abcdef"
        private lateinit var process: Process
        private val responses = LinkedBlockingQueue<JsonObject>()
        private val notifications = LinkedBlockingQueue<JsonObject>()
        private var nextId = 1

        fun endpoint(token: String = this.token, host: String = "127.0.0.1") = ServerEndpoint(host, port, token)

        fun start() {
            val noopBin = File(home, "bin").apply { mkdirs() }
            for (opener in listOf("open", "xdg-open")) File(noopBin, opener).apply { writeText("#!/bin/sh\nexit 0\n"); setExecutable(true) }
            val builder = ProcessBuilder(bunPath()!!, script.absolutePath)
                .directory(script.parentFile)
                .redirectError(File(home, "server-$port.log"))
            builder.environment().apply {
                put("NOXIVISION_PORT", port.toString())
                put("NOXIVISION_TOKEN", token)
                put("ELEVENLABS_API_KEY", "")
                put("HOME", home.absolutePath)
                put("NOXIVISION_DEVICE_KEYS", deviceKeys)
                // No browser window for the dashboard (server.ts opens one on start).
                put("NOXIVISION_NO_BROWSER", "1")
                put("PATH", noopBin.absolutePath + File.pathSeparator + System.getenv("PATH"))
            }
            process = builder.start()
            thread(isDaemon = true) {
                process.inputStream.bufferedReader().forEachLine { line ->
                    val obj = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@forEachLine
                    if (obj.containsKey("id")) responses.put(obj) else if (obj.containsKey("method")) notifications.put(obj)
                }
            }
            rpc("initialize", """{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"android-it","version":"1"}}""")
            send("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
            waitForHealth()
        }

        fun stop() {
            if (!::process.isInitialized || !process.isAlive) return
            process.destroy()
            if (!process.waitFor(5, TimeUnit.SECONDS)) process.destroyForcibly().waitFor()
        }

        /** Calls an MCP tool as Claude would and returns the text result. */
        fun callTool(name: String, argumentsJson: String): String {
            val result = rpc("tools/call", """{"name":"$name","arguments":$argumentsJson}""")
            return result["content"].toString()
        }

        /** An MCP notification to the server, as Claude Code sends one. */
        fun notify(method: String, paramsJson: String) = send("""{"jsonrpc":"2.0","method":"$method","params":$paramsJson}""")

        private fun rpc(method: String, paramsJson: String): JsonObject {
            val id = nextId++
            send("""{"jsonrpc":"2.0","id":$id,"method":"$method","params":$paramsJson}""")
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (System.nanoTime() < deadline) {
                val obj = responses.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (obj["id"]?.jsonPrimitive?.int == id) {
                    obj["error"]?.let { error("MCP $method failed: $it") }
                    return obj["result"]!!.jsonObject
                }
            }
            error("no MCP response to $method; see ${File(home, "server-$port.log")}")
        }

        /** The next MCP notification from the server with this [method]. */
        fun awaitNotification(method: String): JsonObject {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (System.nanoTime() < deadline) {
                val obj = notifications.poll(200, TimeUnit.MILLISECONDS) ?: continue
                if (obj["method"]?.jsonPrimitive?.content == method) return obj
            }
            error("no $method notification; see ${File(home, "server-$port.log")}")
        }

        @Synchronized
        private fun send(json: String) {
            process.outputStream.write((json + "\n").toByteArray())
            process.outputStream.flush()
        }

        private fun waitForHealth() = runBlocking {
            withTimeout(15_000) {
                while (HealthProbe(client, timeoutMs = 500).check(endpoint()) !is HealthResult.Ok) delay(100)
            }
        }
    }
}
