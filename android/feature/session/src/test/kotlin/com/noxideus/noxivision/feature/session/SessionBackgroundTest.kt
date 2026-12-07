package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.UnreachableReason
import com.noxideus.noxivision.core.network.ServerEvent
import com.noxideus.noxivision.feature.session.SessionController.Companion.GLASSES_ROUTE_SETTLE_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Phase 7: the session service and the session with the screen off (PARITY L7, ARCHITECTURE.md §8). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionBackgroundTest {

    private val transport = FakeTransport()
    private val permissions = FakePermissionChecker()
    private val requester = PermissionCoordinator()
    private val background = FakeBackgroundSession()
    private val phone = FakeFrameSource()
    private val glassesFrames = FakeFrameSource(FrameSourceType.GLASSES)
    private val stt = FakeSpeechToText()
    private val output = FakeSpeechOutput()

    private fun TestScope.controller() = SessionController(
        transport, FakeSettingsRepository(CONFIGURED), FakeModesRepository(), permissions, requester, FakeNetworkMonitor(), background,
        phone, glassesFrames, FakeGlassesManager(), FakeCodeReader(), stt, output, FakeAudioRouter(),
        FakeWakeWordListener(), FakeEarcons(), FakeLocationSource(), FakeNavigator(), FakeClock(now = 1_000), backgroundScope, AssistantPort.None,
    )

    private fun runBackgroundTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    @Test
    fun `the service starts with a connection while the app is visible, and stops with it`() = runBackgroundTest {
        val controller = controller()
        controller.onUiStarted()
        assertThat(background.starts).isEqualTo(0)

        transport.connection.value = ConnectionState.Connecting(0)
        assertThat(background.active.value).isTrue()

        // Retries keep it running.
        transport.connection.value = ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Unreachable(UnreachableReason.REFUSED))
        transport.connection.value = ConnectionState.Connected
        assertThat(background.active.value).isTrue()

        transport.connection.value = ConnectionState.Idle
        assertThat(background.active.value).isFalse()
    }

    @Test
    fun `a session that stopped on a setting stops the service`() = runBackgroundTest {
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        transport.connection.value = ConnectionState.KeyRejected
        assertThat(background.active.value).isFalse()
    }

    @Test
    fun `the service does not start from the background`() = runBackgroundTest {
        controller()
        transport.connection.value = ConnectionState.Connected
        assertThat(background.starts).isEqualTo(0)
    }

    @Test
    fun `a camera granted later is passed to the running service`() = runBackgroundTest {
        permissions.cameraGranted = false
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        val starts = background.starts

        permissions.cameraGranted = true
        controller.onUiStarted() // back from the permission prompt or system settings
        assertThat(background.starts).isGreaterThan(starts)
    }

    @Test
    fun `with the service, the mic goes on with the screen off and the phone camera stops until the app is back`() = runBackgroundTest {
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        controller.onMicTap()
        assertThat(controller.state.value.listening).isTrue()
        assertThat(phone.running).isTrue()

        controller.onUiStopped()

        assertThat(phone.running).isFalse()
        assertThat(controller.state.value.listening).isTrue()

        controller.onUiStarted()
        assertThat(phone.running).isTrue()
    }

    @Test
    fun `with the service, the glasses go on with the screen off`() = runBackgroundTest {
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        controller.selectFrameSource(FrameSourceType.GLASSES)
        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS + 1)
        assertThat(glassesFrames.running).isTrue()

        controller.onUiStopped()

        assertThat(glassesFrames.running).isTrue()
        assertThat(phone.running).isFalse()
    }

    @Test
    fun `with the service, the hands-free loop listens again after a reply with the screen off`() = runBackgroundTest {
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        controller.onUiStopped()

        controller.sendText("hi")
        transport.events.emit(ServerEvent.Reply("vc1", "Hello.", null))
        output.finish()
        advanceTimeBy(SessionController.AUDIO_SETTLE_MS + 1)

        assertThat(controller.state.value.listening).isTrue()
        assertThat(stt.listening).isTrue()
    }

    @Test
    fun `without the service, leaving the app stops the camera and closes the mic`() = runBackgroundTest {
        background.startsService = false // Android refused it
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        controller.onMicTap()

        controller.onUiStopped()

        assertThat(phone.running).isFalse()
        assertThat(controller.state.value.listening).isFalse()
    }

    @Test
    fun `the service ending while the app is away closes the mic and stops the camera`() = runBackgroundTest {
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        controller.onMicTap()
        controller.onUiStopped()

        background.active.value = false // the notification's Stop, or Android

        assertThat(controller.state.value.listening).isFalse()
        assertThat(phone.running).isFalse()
    }

    @Test
    fun `closing the app ends the session`() = runBackgroundTest {
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        controller.onUiStopped()

        controller.onAppClosed() // swiped away from Recents, without "Hey Claude"

        assertThat(transport.disconnects).isEqualTo(1)
        assertThat(background.active.value).isFalse()
    }

    @Test
    fun `notifications are asked once, at a Connect tap, and the answer does not matter`() = runBackgroundTest {
        permissions.notificationsGranted = false
        val controller = controller()
        controller.connect()
        assertThat(requester.pending.value).isEqualTo(AppPermission.NOTIFICATIONS)
        requester.onResult(AppPermission.NOTIFICATIONS, PermissionResult.DENIED)
        assertThat(transport.connects).hasSize(1)

        controller.connect()
        assertThat(requester.pending.value).isNull()
        assertThat(transport.connects).hasSize(2)
    }

    @Test
    fun `auto-connect at launch never asks for notifications`() = runBackgroundTest {
        permissions.notificationsGranted = false
        val controller = controller()
        controller.onAppStart()
        assertThat(requester.pending.value).isNull()
        assertThat(transport.connects).hasSize(1)
    }
}
