package com.noxideus.visionclaude.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.AppPermission
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.AppSettings
import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.PermissionCoordinator
import com.noxideus.visionclaude.core.model.PermissionResult
import com.noxideus.visionclaude.core.model.ServerEndpoint
import com.noxideus.visionclaude.core.model.TurnState
import com.noxideus.visionclaude.core.model.UnreachableReason
import com.noxideus.visionclaude.core.network.health.HealthResult
import com.noxideus.visionclaude.core.network.health.ServerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Phase 1 rows of the state table in ARCHITECTURE.md §5. Phase 2 tests: [SessionMessagingTest]. */
class SessionControllerTest {

    private val transport = FakeTransport()
    private val permissions = FakePermissionChecker()
    private val requester = PermissionCoordinator()
    private val network = FakeNetworkMonitor()
    private val health = FakeHealthChecker()
    private val clock = FakeClock()

    private fun TestScope.controller(settings: AppSettings = CONFIGURED, scope: CoroutineScope = backgroundScope) =
        SessionController(
            transport, FakeSettingsRepository(settings), FakeModesRepository(), permissions, requester, network, health,
            FakeFrameSource(), FakeFrameSource(FrameSourceType.GLASSES), FakeGlassesManager(), FakeCodeReader(), FakeSpeechToText(), FakeSpeechOutput(), FakeAudioRouter(), clock, scope,
        )

    private fun runControllerTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    @Test
    fun `auto-connects once at launch when configured and permitted`() = runControllerTest {
        val controller = controller()
        controller.onAppStart()
        controller.onAppStart()

        assertThat(transport.connects).containsExactly(ServerEndpoint("192.168.1.20", 18790, "tok"))
        assertThat(controller.state.value.host).isEqualTo("192.168.1.20")
        assertThat(health.checked).hasSize(1)
    }

    @Test
    fun `no auto-connect and no banner when not configured`() = runControllerTest {
        val controller = controller(settings = AppSettings())
        controller.onAppStart()

        assertThat(transport.connects).isEmpty()
        assertThat(controller.state.value.banner).isNull()
        assertThat(controller.state.value.configured).isFalse()
    }

    @Test
    fun `auto-connect without the permission shows a banner instead of a prompt`() = runControllerTest {
        permissions.granted = false
        val controller = controller()
        controller.onAppStart()

        assertThat(requester.pending.value).isNull()
        assertThat(transport.connects).isEmpty()
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.LocalNetworkNeeded)
    }

    @Test
    fun `user connect asks for the permission and connects when granted`() = runControllerTest {
        permissions.granted = false
        val controller = controller()
        controller.connect()

        assertThat(requester.pending.value).isEqualTo(AppPermission.LOCAL_NETWORK)
        assertThat(transport.connects).isEmpty()

        requester.onResult(AppPermission.LOCAL_NETWORK, PermissionResult.GRANTED)
        assertThat(transport.connects).hasSize(1)
        assertThat(controller.state.value.banner).isNull()
    }

    @Test
    fun `denied permission shows the matching banner and does not connect`() = runControllerTest {
        permissions.granted = false
        val controller = controller()

        controller.connect()
        requester.onResult(AppPermission.LOCAL_NETWORK, PermissionResult.DENIED)
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.LocalNetworkDenied(permanently = false))

        controller.connect()
        requester.onResult(AppPermission.LOCAL_NETWORK, PermissionResult.DENIED_PERMANENTLY)
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.LocalNetworkDenied(permanently = true))
        assertThat(transport.connects).isEmpty()
    }

    @Test
    fun `connect without settings asks for setup`() = runControllerTest {
        val controller = controller(settings = AppSettings())
        controller.connect()

        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.SetupNeeded)
        assertThat(transport.connects).isEmpty()
    }

    @Test
    fun `turn state follows the connection`() = runControllerTest {
        val controller = controller()
        assertThat(controller.state.value.turn).isEqualTo(TurnState.DISCONNECTED)

        transport.connection.value = ConnectionState.Connected
        assertThat(controller.state.value.turn).isEqualTo(TurnState.READY)

        transport.connection.value = ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Unreachable(UnreachableReason.TIMEOUT))
        assertThat(controller.state.value.turn).isEqualTo(TurnState.DISCONNECTED)
        assertThat(controller.state.value.connection).isInstanceOf(ConnectionState.Reconnecting::class.java)
    }

    @Test
    fun `401 shows token rejected, and a later connection clears it`() = runControllerTest {
        val controller = controller()

        transport.connection.value = ConnectionState.AuthFailed
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.TokenRejected)
        assertThat(controller.state.value.turn).isEqualTo(TurnState.DISCONNECTED)

        transport.connection.value = ConnectionState.Connected
        assertThat(controller.state.value.banner).isNull()
    }

    @Test
    fun `network coming back skips the backoff`() = runControllerTest {
        controller()
        network.isOnline.emit(false)
        assertThat(transport.retries).isEqualTo(0)
        network.isOnline.emit(true)
        assertThat(transport.retries).isEqualTo(1)
    }

    @Test
    fun `coming back to the foreground skips a pending backoff`() = runControllerTest {
        val controller = controller()
        transport.connection.value = ConnectionState.Connected
        controller.onUiStarted()
        assertThat(transport.retries).isEqualTo(0)
        controller.onUiStopped()

        // In the background Android blocked the network and the backoff grew.
        transport.connection.value = ConnectionState.Reconnecting(5, 30_000, ConnectionFailure.Unreachable(UnreachableReason.TIMEOUT))
        controller.onUiStarted()
        assertThat(transport.retries).isEqualTo(1)
    }

    @Test
    fun `a gateway server on this address is reported and disconnected`() = runControllerTest {
        health.result = HealthResult.Ok(ServerKind.Gateway(12.0))
        val controller = controller()
        controller.connect()

        assertThat(transport.disconnects).isEqualTo(1)
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.GatewayServer)
        assertThat(controller.state.value.serverKind).isEqualTo(ServerKind.Gateway(12.0))
    }

    @Test
    fun `health on connect records the channel server details`() = runControllerTest {
        val controller = controller()
        controller.connect()
        assertThat(controller.state.value.serverKind).isEqualTo(ServerKind.Channel(0, true, true))
    }

    @Test
    fun `health failure does not stop the connection attempt`() = runControllerTest {
        health.result = HealthResult.Unreachable(UnreachableReason.REFUSED)
        val controller = controller()
        controller.connect()
        assertThat(transport.connects).hasSize(1)
        assertThat(transport.disconnects).isEqualTo(0)
        assertThat(controller.state.value.serverKind).isNull()
    }

    @Test
    fun `reconnectIfActive restarts active or rejected connections only`() = runControllerTest {
        val controller = controller()

        controller.reconnectIfActive()
        assertThat(transport.connects).isEmpty()

        transport.connection.value = ConnectionState.Connected
        controller.reconnectIfActive()
        assertThat(transport.connects).hasSize(1)

        transport.connection.value = ConnectionState.AuthFailed
        controller.reconnectIfActive()
        assertThat(transport.connects).hasSize(2)
    }

    @Test
    fun `disconnect cancels a pending permission request`() = runControllerTest {
        permissions.granted = false
        val controller = controller()
        controller.connect()
        assertThat(requester.pending.value).isEqualTo(AppPermission.LOCAL_NETWORK)

        controller.disconnect()
        assertThat(requester.pending.value).isNull()
        assertThat(transport.disconnects).isEqualTo(1)
        assertThat(transport.connects).isEmpty()
    }

    @Test
    fun `dismissing the banner keeps the connection state`() = runControllerTest {
        val controller = controller()
        transport.connection.value = ConnectionState.AuthFailed
        controller.dismissBanner()
        assertThat(controller.state.value.banner).isNull()
        assertThat(controller.state.value.connection).isEqualTo(ConnectionState.AuthFailed)
    }
}
