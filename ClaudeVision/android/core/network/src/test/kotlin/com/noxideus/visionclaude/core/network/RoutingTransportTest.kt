package com.noxideus.visionclaude.core.network

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.ConnectionMode
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.ServerEndpoint
import com.noxideus.visionclaude.core.model.ServerType
import com.noxideus.visionclaude.core.model.UnreachableReason
import com.noxideus.visionclaude.core.network.health.HealthChecker
import com.noxideus.visionclaude.core.network.health.HealthResult
import com.noxideus.visionclaude.core.network.health.ServerKind
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RoutingTransportTest {

    private class Fake(val name: String) : ClaudeTransport {
        override val connection = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
        override val events = MutableSharedFlow<ServerEvent>(extraBufferCapacity = 8)
        val connects = mutableListOf<ServerEndpoint>()
        var disconnects = 0
        var retries = 0
        var resets = 0
        val sent = mutableListOf<OutgoingMessage>()

        override fun connect(endpoint: ServerEndpoint) {
            connects += endpoint
            connection.value = ConnectionState.Connecting(0)
        }

        override fun disconnect() {
            disconnects++
            connection.value = ConnectionState.Idle
        }

        override fun retryNow() {
            retries++
        }

        override suspend fun send(message: OutgoingMessage): SendResult {
            sent += message
            return SendResult.SENT
        }

        override fun resetConversation() {
            resets++
        }
    }

    private class FakeHealth(var results: MutableList<HealthResult>) : HealthChecker {
        var calls = 0
        override suspend fun check(endpoint: ServerEndpoint): HealthResult {
            calls++
            return if (results.size > 1) results.removeAt(0) else results.first()
        }
    }

    private val channel = Fake("channel")
    private val gateway = Fake("gateway")

    private fun endpoint(mode: ConnectionMode) = ServerEndpoint("192.168.1.20", 18790, "tok", mode, "key")

    private fun TestScope.router(vararg health: HealthResult) = FakeHealth(health.toMutableList()).let { checker ->
        checker to RoutingTransport(
            channel,
            gateway,
            checker,
            backgroundScope,
            Backoff(baseMs = 1_000, maxMs = 30_000, jitter = 0.0),
        )
    }

    private fun runRouterTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    @Test
    fun `auto connects to the channel server that health finds`() = runRouterTest {
        val (_, router) = router(HealthResult.Ok(CHANNEL))
        router.connect(endpoint(ConnectionMode.AUTO))

        assertThat(channel.connects).hasSize(1)
        assertThat(gateway.connects).isEmpty()
        assertThat(router.serverKind.value).isEqualTo(CHANNEL)

        channel.connection.value = ConnectionState.Connected
        assertThat(router.connection.value).isEqualTo(ConnectionState.Connected)
        router.send(OutgoingMessage("m1", "hi", FrameSourceType.PHONE))
        assertThat(channel.sent).hasSize(1)
    }

    @Test
    fun `auto connects to the gateway that health finds`() = runRouterTest {
        val (_, router) = router(HealthResult.Ok(GATEWAY))
        router.connect(endpoint(ConnectionMode.AUTO))

        assertThat(gateway.connects.single().gatewayKey).isEqualTo("key")
        assertThat(channel.connects).isEmpty()
        gateway.connection.value = ConnectionState.Connected
        assertThat(router.connection.value).isEqualTo(ConnectionState.Connected)
        router.send(OutgoingMessage("m1", "hi", FrameSourceType.PHONE))
        assertThat(gateway.sent).hasSize(1)
    }

    @Test
    fun `auto keeps asking with backoff while nothing answers`() = runRouterTest {
        val (health, router) = router(
            HealthResult.Unreachable(UnreachableReason.REFUSED),
            HealthResult.Unreachable(UnreachableReason.REFUSED),
            HealthResult.Ok(GATEWAY),
        )
        router.connect(endpoint(ConnectionMode.AUTO))

        assertThat(router.connection.value)
            .isEqualTo(ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Unreachable(UnreachableReason.REFUSED)))
        advanceTimeBy(1_001)
        assertThat(router.connection.value)
            .isEqualTo(ConnectionState.Reconnecting(2, 2_000, ConnectionFailure.Unreachable(UnreachableReason.REFUSED)))

        // The network came back: no need to wait out the 2 s.
        router.retryNow()
        runCurrent()
        assertThat(health.calls).isEqualTo(3)
        assertThat(gateway.connects).hasSize(1)
    }

    @Test
    fun `auto stops on something that is not a visionclaude server`() = runRouterTest {
        val (health, router) = router(HealthResult.Ok(ServerKind.Unknown))
        router.connect(endpoint(ConnectionMode.AUTO))

        assertThat(router.connection.value).isEqualTo(ConnectionState.WrongServer(found = null))
        advanceTimeBy(60_000)
        assertThat(health.calls).isEqualTo(1)
        assertThat(channel.connects + gateway.connects).isEmpty()
    }

    @Test
    fun `auto treats a client error on health as another server, and a server error as a retry`() = runRouterTest {
        val (_, notFound) = router(HealthResult.HttpError(404))
        notFound.connect(endpoint(ConnectionMode.AUTO))
        assertThat(notFound.connection.value).isEqualTo(ConnectionState.WrongServer(found = null))

        val (_, unavailable) = router(HealthResult.HttpError(503))
        unavailable.connect(endpoint(ConnectionMode.AUTO))
        assertThat(unavailable.connection.value)
            .isEqualTo(ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.HttpError(503)))
    }

    @Test
    fun `channel mode connects at once and stops if the gateway answers there`() = runRouterTest {
        val (_, router) = router(HealthResult.Ok(GATEWAY))
        router.connect(endpoint(ConnectionMode.CHANNEL))

        assertThat(channel.connects).hasSize(1)
        assertThat(channel.disconnects).isEqualTo(1)
        assertThat(router.connection.value).isEqualTo(ConnectionState.WrongServer(ServerType.GATEWAY))
        assertThat(router.serverKind.value).isEqualTo(GATEWAY)
    }

    @Test
    fun `channel mode keeps connecting when health fails (PARITY A5 is only a check)`() = runRouterTest {
        val (_, router) = router(HealthResult.Unreachable(UnreachableReason.TIMEOUT))
        router.connect(endpoint(ConnectionMode.CHANNEL))

        assertThat(channel.connects).hasSize(1)
        assertThat(channel.disconnects).isEqualTo(0)
        assertThat(router.connection.value).isEqualTo(ConnectionState.Connecting(0))
        assertThat(router.serverKind.value).isNull()
    }

    @Test
    fun `gateway mode connects the gateway at once`() = runRouterTest {
        val (_, router) = router(HealthResult.Ok(GATEWAY))
        router.connect(endpoint(ConnectionMode.GATEWAY))

        assertThat(gateway.connects).hasSize(1)
        assertThat(channel.connects).isEmpty()
        assertThat(router.serverKind.value).isEqualTo(GATEWAY)
    }

    @Test
    fun `a new connect stops the transport in use, and disconnect stops everything`() = runRouterTest {
        val (health, router) = router(HealthResult.Ok(CHANNEL), HealthResult.Ok(GATEWAY))
        router.connect(endpoint(ConnectionMode.AUTO))
        assertThat(channel.connects).hasSize(1)

        router.connect(endpoint(ConnectionMode.AUTO))
        assertThat(channel.disconnects).isEqualTo(1)
        assertThat(gateway.connects).hasSize(1)

        router.disconnect()
        assertThat(gateway.disconnects).isEqualTo(1)
        assertThat(router.connection.value).isEqualTo(ConnectionState.Idle)
        assertThat(router.serverKind.value).isNull()
        assertThat(router.send(OutgoingMessage("m", "x", FrameSourceType.PHONE))).isEqualTo(SendResult.NOT_CONNECTED)
        assertThat(health.calls).isEqualTo(2)
    }

    @Test
    fun `disconnect during detection stops asking`() = runRouterTest {
        val (health, router) = router(HealthResult.Unreachable(UnreachableReason.REFUSED))
        router.connect(endpoint(ConnectionMode.AUTO))
        router.disconnect()

        advanceTimeBy(120_000)
        assertThat(health.calls).isEqualTo(1)
        assertThat(router.connection.value).isEqualTo(ConnectionState.Idle)
    }

    @Test
    fun `retry and reset reach the transports`() = runRouterTest {
        val (_, router) = router(HealthResult.Ok(GATEWAY))
        router.connect(endpoint(ConnectionMode.AUTO))
        router.retryNow()
        router.resetConversation()

        assertThat(gateway.retries).isEqualTo(1)
        assertThat(channel.retries).isEqualTo(0)
        assertThat(gateway.resets).isEqualTo(1)
        assertThat(channel.resets).isEqualTo(1)
    }

    @Test
    fun `events from either transport come through`() = runRouterTest {
        val (_, router) = router(HealthResult.Ok(GATEWAY))
        val received = mutableListOf<ServerEvent>()
        backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) { router.events.collect { received += it } }

        channel.events.emit(ServerEvent.Thinking("a"))
        gateway.events.emit(ServerEvent.Reply("gw-1", "b", null, listOf("t")))

        assertThat(received).containsExactly(ServerEvent.Thinking("a"), ServerEvent.Reply("gw-1", "b", null, listOf("t"))).inOrder()
    }

    private companion object {
        val CHANNEL = ServerKind.Channel(clients = 0, tts = false, authRequired = true)
        val GATEWAY = ServerKind.Gateway(uptimeSeconds = 12.0)
    }
}
