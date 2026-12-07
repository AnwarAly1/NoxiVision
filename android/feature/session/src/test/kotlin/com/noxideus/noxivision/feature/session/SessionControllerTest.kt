package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.AppSettings
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionMode
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.ServerEndpoint
import com.noxideus.noxivision.core.model.ServerSettings
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.TurnState
import com.noxideus.noxivision.core.model.UnreachableReason
import com.noxideus.noxivision.core.network.health.ServerKind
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
    private val background = FakeBackgroundSession()
    private val clock = FakeClock()

    private fun TestScope.controller(settings: AppSettings = CONFIGURED, scope: CoroutineScope = backgroundScope) =
        SessionController(
            transport, FakeSettingsRepository(settings), FakeModesRepository(), permissions, requester, network, background,
            FakeFrameSource(), FakeFrameSource(FrameSourceType.GLASSES), FakeGlassesManager(), FakeCodeReader(), FakeSpeechToText(), FakeSpeechOutput(), FakeAudioRouter(), FakeWakeWordListener(), FakeEarcons(), FakeLocationSource(), FakeNavigator(), clock, scope, AssistantPort.None,
        )

    private fun runControllerTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    @Test
    fun `auto-connects once at launch when configured and permitted`() = runControllerTest {
        val controller = controller()
        controller.onAppStart()
        controller.onAppStart()

        assertThat(transport.connects).containsExactly(ServerEndpoint("192.168.1.20", 18790, "tok"))
        assertThat(controller.state.value.host).isEqualTo("192.168.1.20")
    }

    @Test
    fun `no auto-connect and no banner when not configured`() = runControllerTest {
        val controller = controller(settings = AppSettings(speech = NO_CALLS))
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
        val controller = controller(settings = AppSettings(speech = NO_CALLS))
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
    fun `connect passes the mode and the gateway key to the transport`() = runControllerTest {
        val settings = AppSettings(
            server = ServerSettings(host = "192.168.1.20", port = 18790, token = "", mode = ConnectionMode.GATEWAY, gatewayKey = " gk "),
        )
        val controller = controller(settings)
        controller.connect()

        assertThat(transport.connects.single())
            .isEqualTo(ServerEndpoint("192.168.1.20", 18790, "", ConnectionMode.GATEWAY, "gk"))
        assertThat(controller.state.value.banner).isNull()
    }

    @Test
    fun `channel mode without a token asks for setup, auto and gateway modes do not`() = runControllerTest {
        val noToken = ServerSettings(host = "192.168.1.20", port = 18790, token = "")
        controller(AppSettings(server = noToken.copy(mode = ConnectionMode.CHANNEL))).connect()
        assertThat(transport.connects).isEmpty()

        controller(AppSettings(server = noToken.copy(mode = ConnectionMode.AUTO))).connect()
        assertThat(transport.connects).hasSize(1)
    }

    @Test
    fun `the server kind comes from the transport, and settings see which server it is`() = runControllerTest {
        val controller = controller()
        transport.serverKind.value = ServerKind.Gateway(12.0)
        assertThat(controller.state.value.serverKind).isEqualTo(ServerKind.Gateway(12.0))
        assertThat(controller.serverType.value).isEqualTo(ServerType.GATEWAY)

        transport.serverKind.value = ServerKind.Channel(0, true, true)
        assertThat(controller.serverType.value).isEqualTo(ServerType.CHANNEL)

        transport.serverKind.value = null
        assertThat(controller.serverType.value).isNull()
    }

    @Test
    fun `a rejected key or the wrong server shows its banner, and a connection clears it`() = runControllerTest {
        val controller = controller()

        transport.connection.value = ConnectionState.KeyRejected
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.GatewayKeyRejected)

        transport.connection.value = ConnectionState.WrongServer(ServerType.GATEWAY)
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.WrongServer(ServerType.GATEWAY))
        assertThat(controller.state.value.turn).isEqualTo(TurnState.DISCONNECTED)

        transport.connection.value = ConnectionState.Connected
        assertThat(controller.state.value.banner).isNull()
    }

    @Test
    fun `reconnectIfActive also retries a connection stopped on a setting`() = runControllerTest {
        val controller = controller()
        transport.connection.value = ConnectionState.KeyRejected
        controller.reconnectIfActive()
        transport.connection.value = ConnectionState.WrongServer(found = null)
        controller.reconnectIfActive()
        assertThat(transport.connects).hasSize(2)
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
