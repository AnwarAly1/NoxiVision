package com.noxideus.visionclaude.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.AppPermission
import com.noxideus.visionclaude.core.model.AppSettings
import com.noxideus.visionclaude.core.model.ConnectionFailure
import com.noxideus.visionclaude.core.model.ConnectionState
import com.noxideus.visionclaude.core.model.FrameError
import com.noxideus.visionclaude.core.model.FrameSourceStatus
import com.noxideus.visionclaude.core.model.FrameSourceType
import com.noxideus.visionclaude.core.model.PermissionCoordinator
import com.noxideus.visionclaude.core.model.PermissionResult
import com.noxideus.visionclaude.core.model.ServerType
import com.noxideus.visionclaude.core.model.SpeechSettings
import com.noxideus.visionclaude.core.network.ServerEvent
import com.noxideus.visionclaude.core.network.health.ServerKind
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
    private val permissions = FakePermissionChecker()
    private val requester = PermissionCoordinator()
    private val frames = FakeFrameSource()
    private val glassesFrames = FakeFrameSource(FrameSourceType.GLASSES)

    private val wake = FakeWakeWordListener()
    private lateinit var controller: SessionController

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(settings: AppSettings = CONFIGURED): SessionViewModel {
        val controller = SessionController(
            transport, FakeSettingsRepository(settings), FakeModesRepository(), permissions, requester,
            FakeNetworkMonitor(), FakeBackgroundSession(), frames, glassesFrames, FakeGlassesManager(), FakeCodeReader(),
            FakeSpeechToText(), FakeSpeechOutput(), FakeAudioRouter(),
            wake, FakeWakeTone(), FakeClock(), backgroundScope,
        )
        this@SessionViewModelTest.controller = controller
        return SessionViewModel(controller, FakePreviewHost(), FakeGlassesPreviewHost()).also { vm ->
            backgroundScope.launch { vm.uiState.collect {} }
        }
    }

    @Test
    fun `wake mode between conversations says to call Claude, and nothing during one`() = runTest(dispatcher) {
        val vm = viewModel(settings = CONFIGURED.copy(speech = SpeechSettings(wakeWord = true)))
        transport.connection.value = ConnectionState.Connected
        controller.onUiStarted()
        assertThat(vm.uiState.value.wakeHint).isEqualTo(WakeHint.LISTENING)

        wake.hear(atMs = 50_000)
        assertThat(vm.uiState.value.wakeHint).isNull()
        assertThat(vm.uiState.value.mainButton).isEqualTo(MainButton.LISTENING)
    }

    @Test
    fun `wake mode without the microphone says what it needs`() = runTest(dispatcher) {
        permissions.micGranted = false
        val vm = viewModel(settings = CONFIGURED.copy(speech = SpeechSettings(wakeWord = true)))
        transport.connection.value = ConnectionState.Connected
        assertThat(vm.uiState.value.wakeHint).isEqualTo(WakeHint.MIC_NEEDED)
    }

    @Test
    fun `no wake hint without wake mode or while disconnected`() = runTest(dispatcher) {
        val vm = viewModel()
        transport.connection.value = ConnectionState.Connected
        assertThat(vm.uiState.value.wakeHint).isNull()

        val wakeVm = viewModel(settings = CONFIGURED.copy(speech = SpeechSettings(wakeWord = true)))
        transport.connection.value = ConnectionState.Idle
        assertThat(wakeVm.uiState.value.wakeHint).isNull()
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
    fun `a session stopped on the gateway key or the wrong server offers Connect`() = runTest(dispatcher) {
        val vm = viewModel()
        for (stopped in listOf(ConnectionState.KeyRejected, ConnectionState.WrongServer(ServerType.CHANNEL), ConnectionState.WrongServer(null))) {
            transport.connection.value = ConnectionState.Connected
            transport.connection.value = stopped
            assertThat(vm.uiState.value.mainButton).isEqualTo(MainButton.CONNECT)
            assertThat(vm.uiState.value.canConnect).isTrue()
        }
    }

    @Test
    fun `the top bar knows which server answered`() = runTest(dispatcher) {
        val vm = viewModel()
        assertThat(vm.uiState.value.serverType).isNull()

        transport.serverKind.value = ServerKind.Gateway(uptimeSeconds = 12.0)
        assertThat(vm.uiState.value.serverType).isEqualTo(ServerType.GATEWAY)

        transport.serverKind.value = ServerKind.Channel(clients = 1, tts = false, authRequired = true)
        assertThat(vm.uiState.value.serverType).isEqualTo(ServerType.CHANNEL)

        transport.serverKind.value = ServerKind.Unknown
        assertThat(vm.uiState.value.serverType).isNull()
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
    fun `the camera notice shows only when connected and Claude cannot see`() = runTest(dispatcher) {
        permissions.cameraGranted = false
        val vm = viewModel()
        controller.onUiStarted()
        assertThat(vm.uiState.value.showCameraPreview).isFalse()
        assertThat(vm.uiState.value.cameraNotice).isNull()

        transport.connection.value = ConnectionState.Connected
        assertThat(vm.uiState.value.cameraNotice).isEqualTo(CameraNotice.AccessNeeded(permanently = false))

        requester.onResult(AppPermission.CAMERA, PermissionResult.DENIED_PERMANENTLY)
        assertThat(vm.uiState.value.cameraNotice).isEqualTo(CameraNotice.AccessNeeded(permanently = true))

        permissions.cameraGranted = true
        controller.onUiStopped()
        controller.onUiStarted()
        assertThat(vm.uiState.value.showCameraPreview).isTrue()
        assertThat(vm.uiState.value.cameraNotice).isNull()

        frames.status.value = FrameSourceStatus.Error(FrameError.IN_USE)
        assertThat(vm.uiState.value.cameraNotice).isEqualTo(CameraNotice.Unavailable(FrameError.IN_USE))
        assertThat(vm.uiState.value.frameStatus).isEqualTo(FrameSourceStatus.Error(FrameError.IN_USE))

        transport.connection.value = ConnectionState.Idle
        assertThat(vm.uiState.value.cameraNotice).isNull()
    }

    @Test
    fun `the toggle switches to the glasses and back, and their preview replaces the phone's`() = runTest(dispatcher) {
        val vm = viewModel()
        controller.onUiStarted()
        assertThat(vm.uiState.value.source).isEqualTo(FrameSourceType.PHONE)
        assertThat(vm.uiState.value.showCameraPreview).isTrue()
        assertThat(vm.uiState.value.showGlassesPreview).isFalse()

        vm.toggleSource()
        assertThat(vm.uiState.value.source).isEqualTo(FrameSourceType.GLASSES)
        assertThat(vm.uiState.value.showCameraPreview).isFalse()
        assertThat(vm.uiState.value.showGlassesPreview).isTrue()

        vm.toggleSource()
        assertThat(vm.uiState.value.source).isEqualTo(FrameSourceType.PHONE)
        assertThat(vm.uiState.value.showCameraPreview).isTrue()
    }

    @Test
    fun `glasses problems offer Try again, an unregistered app offers Settings`() = runTest(dispatcher) {
        val vm = viewModel()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        vm.toggleSource()
        assertThat(vm.uiState.value.cameraNotice).isNull()

        glassesFrames.status.value = FrameSourceStatus.Error(FrameError.GLASSES_NOT_FOUND)
        assertThat(vm.uiState.value.cameraNotice)
            .isEqualTo(CameraNotice.Unavailable(FrameError.GLASSES_NOT_FOUND, NoticeAction.RETRY))

        glassesFrames.status.value = FrameSourceStatus.Error(FrameError.GLASSES_NOT_REGISTERED)
        assertThat(vm.uiState.value.cameraNotice)
            .isEqualTo(CameraNotice.Unavailable(FrameError.GLASSES_NOT_REGISTERED, NoticeAction.OPEN_SETTINGS))

        // The phone camera's permission does not matter while the glasses are the source.
        permissions.cameraGranted = false
        glassesFrames.status.value = FrameSourceStatus.Connected
        assertThat(vm.uiState.value.cameraNotice).isNull()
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
