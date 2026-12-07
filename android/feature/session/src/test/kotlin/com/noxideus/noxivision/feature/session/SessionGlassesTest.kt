package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.GlassesInfo
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.feature.session.SessionController.Companion.GLASSES_AUTO_LISTEN_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.GLASSES_ROUTE_SETTLE_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Phase 6: the source toggle, the glasses' mic route before their video, and retries (PARITY H11, H12, G6). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionGlassesTest {

    private val transport = FakeTransport()
    private val permissions = FakePermissionChecker()
    private val requester = PermissionCoordinator()
    private val phone = FakeFrameSource()
    private val glassesFrames = FakeFrameSource(FrameSourceType.GLASSES)
    private val glasses = FakeGlassesManager()
    private val stt = FakeSpeechToText()
    private val router = FakeAudioRouter()

    private val settings = FakeSettingsRepository(CONFIGURED)
    private val hold = object : CameraHold {
        override val glassesWanted = kotlinx.coroutines.flow.MutableStateFlow(false)
    }

    private fun TestScope.controller(connected: Boolean = true): SessionController {
        val controller = SessionController(
            transport, settings, FakeModesRepository(), permissions, requester, FakeNetworkMonitor(),
            FakeBackgroundSession(startsService = false), phone, glassesFrames, glasses, FakeCodeReader(), stt, FakeSpeechOutput(), router,
            FakeWakeWordListener(), FakeEarcons(), FakeLocationSource(), FakeNavigator(), FakeClock(now = 1_000), backgroundScope, AssistantPort.None,
            hold,
        )
        if (connected) transport.connection.value = ConnectionState.Connected
        controller.onUiStarted()
        return controller
    }

    private fun runGlassesTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    @Test
    fun `switching routes the mic to the glasses first and starts their video once the route settled`() = runGlassesTest {
        val controller = controller(connected = false)
        assertThat(phone.running).isTrue()

        controller.selectFrameSource(FrameSourceType.GLASSES)
        assertThat(controller.frameSource.value).isEqualTo(FrameSourceType.GLASSES)
        assertThat(controller.state.value.source).isEqualTo(FrameSourceType.GLASSES)
        assertThat(router.calls).contains("glasses-mic")
        assertThat(phone.running).isFalse()
        assertThat(glassesFrames.running).isFalse()
        assertThat(glasses.promptsAllowed).isEqualTo(1)

        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS + 1)
        assertThat(glassesFrames.running).isTrue()
        assertThat(glassesFrames.starts).containsExactly(FrameConfig())
    }

    @Test
    fun `back to the phone stops the glasses and gives the mic back to the phone`() = runGlassesTest {
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS + 1)

        controller.selectFrameSource(FrameSourceType.PHONE)
        assertThat(glassesFrames.running).isFalse()
        assertThat(phone.running).isTrue()
        assertThat(router.calls.last()).isEqualTo("phone-mic")
        assertThat(controller.state.value.source).isEqualTo(FrameSourceType.PHONE)
    }

    @Test
    fun `without the session service, the glasses run only while the UI is visible`() = runGlassesTest {
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS + 1)

        controller.onUiStopped()
        assertThat(glassesFrames.running).isFalse()
        assertThat(phone.running).isFalse()

        controller.onUiStarted()
        assertThat(glassesFrames.running).isTrue()
        assertThat(phone.running).isFalse()
    }

    @Test
    fun `Nearby devices refused keeps the phone and shows the banner`() = runGlassesTest {
        permissions.bluetoothGranted = false
        val controller = controller()

        controller.selectFrameSource(FrameSourceType.GLASSES)
        assertThat(requester.pending.value).isEqualTo(AppPermission.BLUETOOTH)
        requester.onResult(AppPermission.BLUETOOTH, PermissionResult.DENIED)

        assertThat(controller.frameSource.value).isEqualTo(FrameSourceType.PHONE)
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.BluetoothDenied(permanently = false))
        assertThat(router.calls).doesNotContain("glasses-mic")
        assertThat(phone.running).isTrue()
    }

    @Test
    fun `Nearby devices granted switches and clears the banner`() = runGlassesTest {
        permissions.bluetoothGranted = false
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        requester.onResult(AppPermission.BLUETOOTH, PermissionResult.DENIED_PERMANENTLY)
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.BluetoothDenied(permanently = true))

        permissions.bluetoothGranted = true
        controller.selectFrameSource(FrameSourceType.GLASSES)
        assertThat(controller.frameSource.value).isEqualTo(FrameSourceType.GLASSES)
    }

    @Test
    fun `the status shown is the active source's`() = runGlassesTest {
        val controller = controller()
        phone.status.value = FrameSourceStatus.Connected
        assertThat(controller.frameStatus.value).isEqualTo(FrameSourceStatus.Connected)

        controller.selectFrameSource(FrameSourceType.GLASSES)
        assertThat(controller.frameStatus.value).isEqualTo(FrameSourceStatus.Disconnected)
        glassesFrames.status.value = FrameSourceStatus.Error(FrameError.GLASSES_NOT_FOUND)
        assertThat(controller.state.value.frameStatus).isEqualTo(FrameSourceStatus.Error(FrameError.GLASSES_NOT_FOUND))
    }

    @Test
    fun `a message on the glasses carries their frame as rayban`() = runGlassesTest {
        val controller = controller()
        phone.jpeg = byteArrayOf(1)
        glassesFrames.jpeg = byteArrayOf(2, 3)
        controller.selectFrameSource(FrameSourceType.GLASSES)
        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS + 1)
        glassesFrames.status.value = FrameSourceStatus.Connected

        controller.sendText("What do you see?")
        val sent = transport.sent.single()
        assertThat(sent.source).isEqualTo(FrameSourceType.GLASSES)
        assertThat(sent.source.wire).isEqualTo("rayban")
        assertThat(sent.jpeg).isEqualTo(byteArrayOf(2, 3))
    }

    @Test
    fun `no frame goes out while the glasses are not streaming`() = runGlassesTest {
        val controller = controller()
        glassesFrames.jpeg = byteArrayOf(2, 3)
        controller.selectFrameSource(FrameSourceType.GLASSES)
        glassesFrames.status.value = FrameSourceStatus.Error(FrameError.GLASSES_DISCONNECTED)

        controller.sendText("Hello")
        assertThat(transport.sent.single().jpeg).isNull()
    }

    @Test
    fun `listens 2 s after switching when connected and idle`() = runGlassesTest {
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        assertThat(stt.starts).isEmpty()

        advanceTimeBy(GLASSES_AUTO_LISTEN_MS + 1)
        assertThat(stt.starts).hasSize(1)
        assertThat(controller.state.value.listening).isTrue()
    }

    @Test
    fun `no auto-listen when disconnected or without the mic permission`() = runGlassesTest {
        val offline = controller(connected = false)
        offline.selectFrameSource(FrameSourceType.GLASSES)
        advanceTimeBy(GLASSES_AUTO_LISTEN_MS + 1)
        assertThat(stt.starts).isEmpty()

        offline.selectFrameSource(FrameSourceType.PHONE)
        transport.connection.value = ConnectionState.Connected
        permissions.micGranted = false
        offline.selectFrameSource(FrameSourceType.GLASSES)
        advanceTimeBy(GLASSES_AUTO_LISTEN_MS + 1)
        assertThat(stt.starts).isEmpty()
        assertThat(requester.pending.value).isNull()
    }

    @Test
    fun `switching back before 2 s cancels the auto-listen and the glasses start`() = runGlassesTest {
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        advanceTimeBy(500)
        controller.selectFrameSource(FrameSourceType.PHONE)
        advanceTimeBy(GLASSES_AUTO_LISTEN_MS + 1)

        assertThat(stt.starts).isEmpty()
        assertThat(glassesFrames.starts).isEmpty()
        assertThat(phone.running).isTrue()
    }

    @Test
    fun `Try again restarts the glasses and lets Meta AI ask for the camera again`() = runGlassesTest {
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS + 1)
        assertThat(glassesFrames.starts).hasSize(1)

        controller.retryFrameSource()
        assertThat(glassesFrames.starts).hasSize(2)
        assertThat(glassesFrames.running).isTrue()
        assertThat(glasses.promptsAllowed).isEqualTo(2)
    }

    @Test
    fun `registering in Settings restarts glasses that were waiting for it`() = runGlassesTest {
        glasses.info.value = GlassesInfo(registration = GlassesRegistration.NOT_REGISTERED)
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS + 1)
        glassesFrames.status.value = FrameSourceStatus.Error(FrameError.GLASSES_NOT_REGISTERED)
        assertThat(glassesFrames.starts).hasSize(1)

        glasses.info.value = GlassesInfo(registration = GlassesRegistration.REGISTERED)
        assertThat(glassesFrames.starts).hasSize(2)
        assertThat(glassesFrames.running).isTrue()
    }

    @Test
    fun `registering does not restart glasses that are streaming, nor the phone`() = runGlassesTest {
        glasses.info.value = GlassesInfo(registration = GlassesRegistration.NOT_REGISTERED)
        val controller = controller()
        glasses.info.value = GlassesInfo(registration = GlassesRegistration.REGISTERED)
        assertThat(glassesFrames.starts).isEmpty()

        controller.selectFrameSource(FrameSourceType.GLASSES)
        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS + 1)
        glassesFrames.status.value = FrameSourceStatus.Connected
        glasses.info.value = GlassesInfo(registration = GlassesRegistration.REGISTERING)
        glasses.info.value = GlassesInfo(registration = GlassesRegistration.REGISTERED)
        assertThat(glassesFrames.starts).hasSize(1)
    }

    @Test
    fun `Try again does nothing on the phone`() = runGlassesTest {
        val controller = controller()
        controller.retryFrameSource()
        assertThat(glasses.promptsAllowed).isEqualTo(0)
        assertThat(phone.starts).hasSize(1)
    }

    @Test
    fun `the source picked is kept, and the glasses come back at the next start`() = runGlassesTest {
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        assertThat(settings.state.value.source).isEqualTo(FrameSourceType.GLASSES)

        val next = controller()
        assertThat(next.frameSource.value).isEqualTo(FrameSourceType.GLASSES)
        next.selectFrameSource(FrameSourceType.PHONE)
        assertThat(settings.state.value.source).isEqualTo(FrameSourceType.PHONE)
    }

    @Test
    fun `without Nearby devices the saved glasses wait for a tap, and nothing is asked`() = runGlassesTest {
        settings.state.value = settings.state.value.copy(source = FrameSourceType.GLASSES)
        permissions.bluetoothGranted = false
        val controller = controller()
        assertThat(controller.frameSource.value).isEqualTo(FrameSourceType.PHONE)
        assertThat(requester.pending.value).isNull()
    }

    @Test
    fun `a photo or a video makes the glasses the source`() = runGlassesTest {
        val controller = controller()
        assertThat(controller.frameSource.value).isEqualTo(FrameSourceType.PHONE)
        hold.glassesWanted.value = true
        assertThat(controller.frameSource.value).isEqualTo(FrameSourceType.GLASSES)
        assertThat(settings.state.value.source).isEqualTo(FrameSourceType.GLASSES)
        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS + 1)
        assertThat(glassesFrames.running).isTrue()
    }
}
