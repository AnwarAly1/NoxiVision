package com.noxideus.visionclaude.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.AppSettings
import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.PermissionCoordinator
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
            FakeNetworkMonitor(), FakeHealthChecker(), backgroundScope,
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
        assertThat(vm.uiState.value.primaryAction).isEqualTo(PrimaryAction.OPEN_SETTINGS)
        assertThat(vm.uiState.value.configured).isFalse()
    }

    @Test
    fun `primary action follows the connection`() = runTest(dispatcher) {
        val vm = viewModel()

        transport.connection.value = ConnectionState.Idle
        assertThat(vm.uiState.value.primaryAction).isEqualTo(PrimaryAction.CONNECT)

        transport.connection.value = ConnectionState.Connecting(0)
        assertThat(vm.uiState.value.primaryAction).isEqualTo(PrimaryAction.DISCONNECT)

        transport.connection.value = ConnectionState.Connected
        assertThat(vm.uiState.value.primaryAction).isEqualTo(PrimaryAction.DISCONNECT)
        assertThat(vm.uiState.value.canRetryNow).isFalse()

        transport.connection.value = ConnectionState.Reconnecting(2, 2_000, ConnectionFailure.Dropped)
        assertThat(vm.uiState.value.primaryAction).isEqualTo(PrimaryAction.DISCONNECT)
        assertThat(vm.uiState.value.canRetryNow).isTrue()

        transport.connection.value = ConnectionState.AuthFailed
        assertThat(vm.uiState.value.primaryAction).isEqualTo(PrimaryAction.CONNECT)
        assertThat(vm.uiState.value.banner).isEqualTo(SessionBanner.TokenRejected)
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
