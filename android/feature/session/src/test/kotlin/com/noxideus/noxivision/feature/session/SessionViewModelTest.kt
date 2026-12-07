package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.AppSettings
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.HeyMeta
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.ServerType
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.network.ServerEvent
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
    private val glasses = FakeGlassesManager()

    private val wake = FakeWakeWordListener()
    private lateinit var controller: SessionController

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(settings: AppSettings = CONFIGURED, heyMeta: HeyMeta = HeyMeta.None): SessionViewModel {
        val controller = SessionController(
            transport, FakeSettingsRepository(settings), FakeModesRepository(), permissions, requester,
            FakeNetworkMonitor(), FakeBackgroundSession(), frames, glassesFrames, glasses, FakeCodeReader(),
            FakeSpeechToText(), FakeSpeechOutput(), FakeAudioRouter(),
            wake, FakeEarcons(), FakeLocationSource(), FakeNavigator(), FakeClock(), backgroundScope, AssistantPort.None,
            CameraHold.None, heyMeta,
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
    fun `resting with Hey Meta says to call through the glasses, or to tap while they can't`() = runTest(dispatcher) {
        val heyMeta = FakeHeyMeta()
        val vm = viewModel(settings = CONFIGURED.copy(speech = SpeechSettings()), heyMeta = heyMeta)
        transport.connection.value = ConnectionState.Connected
        assertThat(vm.uiState.value.wakeHint).isEqualTo(WakeHint.TAP)

        heyMeta.ready.value = true
        assertThat(vm.uiState.value.wakeHint).isEqualTo(WakeHint.HEY_META)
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
        val vm = viewModel(settings = AppSettings(speech = NO_CALLS))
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
    fun `glasses problems offer Try again, an unregistered app Settings, an update Meta AI`() = runTest(dispatcher) {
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

        // Meta's version guide: each update opens its own Meta AI page; an outdated build can't be retried.
        glassesFrames.status.value = FrameSourceStatus.Error(FrameError.GLASSES_APP_UPDATE_REQUIRED)
        assertThat(vm.uiState.value.cameraNotice)
            .isEqualTo(CameraNotice.Unavailable(FrameError.GLASSES_APP_UPDATE_REQUIRED, NoticeAction.UPDATE_IN_META_AI))
        vm.openGlassesUpdate(FrameError.GLASSES_APP_UPDATE_REQUIRED)
        assertThat(glasses.updatesOpened).containsExactly(FrameError.GLASSES_APP_UPDATE_REQUIRED)
        glassesFrames.status.value = FrameSourceStatus.Error(FrameError.GLASSES_UPDATE_REQUIRED)
        assertThat((vm.uiState.value.cameraNotice as CameraNotice.Unavailable).action).isEqualTo(NoticeAction.UPDATE_IN_META_AI)
        glassesFrames.status.value = FrameSourceStatus.Error(FrameError.GLASSES_SDK_OUTDATED)
        assertThat((vm.uiState.value.cameraNotice as CameraNotice.Unavailable).action).isNull()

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
