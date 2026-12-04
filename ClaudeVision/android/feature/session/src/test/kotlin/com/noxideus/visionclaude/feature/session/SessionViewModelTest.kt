package com.noxideus.visionclaude.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.AppSettings
import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.PermissionCoordinator
import com.noxideus.visionclaude.core.network.ServerEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private val transport = FakeTransport()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(settings: AppSettings = CONFIGURED): SessionViewModel {
        val controller = SessionController(
            transport, FakeSettingsRepository(settings), FakePermissionChecker(), PermissionCoordinator(),
            FakeNetworkMonitor(), FakeHealthChecker(), FakeClock(), backgroundScope,
        )
        return SessionViewModel(controller).also { vm ->
            backgroundScope.launch { vm.uiState.collect {} }
        }
    }

    @Test
    fun `creating the screen triggers the launch auto-connect`() = runTest(dispatcher) {
        viewModel()
        assertThat(transport.connects).hasSize(1)
    }

    @Test
    fun `not configured offers Settings`() = runTest(dispatcher) {
        val vm = viewModel(settings = AppSettings())
        assertThat(vm.uiState.value.mainButton).isEqualTo(MainButton.SETUP)
        assertThat(vm.uiState.value.configured).isFalse()
        assertThat(vm.uiState.value.canConnect).isFalse()
    }

    @Test
    fun `main button follows the connection and the wait`() = runTest(dispatcher) {
        val vm = viewModel()

        transport.connection.value = ConnectionState.Idle
        assertThat(vm.uiState.value.mainButton).isEqualTo(MainButton.CONNECT)
        assertThat(vm.uiState.value.canConnect).isTrue()

        transport.connection.value = ConnectionState.Connecting(0)
        assertThat(vm.uiState.value.mainButton).isEqualTo(MainButton.CONNECTING)

        transport.connection.value = ConnectionState.Reconnecting(2, 2_000, ConnectionFailure.Dropped)
        assertThat(vm.uiState.value.mainButton).isEqualTo(MainButton.RETRY)
        assertThat(vm.uiState.value.canRetryNow).isTrue()

        transport.connection.value = ConnectionState.Connected
        assertThat(vm.uiState.value.mainButton).isEqualTo(MainButton.TALK)
        assertThat(vm.uiState.value.canRetryNow).isFalse()

        vm.onDraftChange("hi")
        vm.send()
        assertThat(vm.uiState.value.mainButton).isEqualTo(MainButton.CANCEL)

        vm.cancelAwaitingReply()
        assertThat(vm.uiState.value.mainButton).isEqualTo(MainButton.TALK)

        transport.connection.value = ConnectionState.AuthFailed
        assertThat(vm.uiState.value.mainButton).isEqualTo(MainButton.CONNECT)
        assertThat(vm.uiState.value.banner).isEqualTo(SessionBanner.TokenRejected)
    }

    @Test
    fun `the draft is cleared only when the message was accepted`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.onDraftChange("hello")
        vm.send()
        assertThat(vm.draft).isEqualTo("hello")
        assertThat(vm.uiState.value.banner).isEqualTo(SessionBanner.NotSent)

        transport.connection.value = ConnectionState.Connected
        vm.send()
        assertThat(vm.draft).isEmpty()
        assertThat(vm.uiState.value.transcript.single().text).isEqualTo("hello")

        vm.onDraftChange("next")
        vm.send()
        assertThat(vm.draft).isEqualTo("next")
    }

    @Test
    fun `replies and reset reach the screen`() = runTest(dispatcher) {
        val vm = viewModel()
        transport.connection.value = ConnectionState.Connected
        vm.onDraftChange("hi")
        vm.send()
        transport.events.emit(ServerEvent.Reply("vc1-1", "Hello.", null))
        assertThat(vm.uiState.value.transcript.map { it.text }).containsExactly("hi", "Hello.").inOrder()
        assertThat(vm.uiState.value.awaitingReply).isFalse()

        vm.reset()
        assertThat(vm.uiState.value.transcript).isEmpty()
    }

    @Test
    fun `actions reach the transport`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.disconnect()
        assertThat(transport.disconnects).isEqualTo(1)
        vm.connect()
        assertThat(transport.connects).hasSize(2)
        vm.retryNow()
        assertThat(transport.retries).isEqualTo(1)
    }
}
