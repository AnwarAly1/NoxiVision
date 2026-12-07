package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameConfig
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.network.ServerEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Phase 3: camera permission, when the camera runs, and the frame sent with each message (PARITY C3–C8). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionCameraTest {

    private val transport = FakeTransport()
    private val settings = FakeSettingsRepository(CONFIGURED)
    private val permissions = FakePermissionChecker()
    private val requester = PermissionCoordinator()
    private val frames = FakeFrameSource()

    private fun TestScope.controller() = SessionController(
        transport, settings, FakeModesRepository(), permissions, requester, FakeNetworkMonitor(), FakeBackgroundSession(), frames,
        FakeFrameSource(FrameSourceType.GLASSES), FakeGlassesManager(), FakeCodeReader(), FakeSpeechToText(), FakeSpeechOutput(), FakeAudioRouter(), FakeWakeWordListener(), FakeEarcons(), FakeLocationSource(), FakeNavigator(), FakeClock(now = 1_000), backgroundScope, AssistantPort.None,
    )

    private fun runCameraTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    @Test
    fun `the camera runs only while the UI is visible and access is granted`() = runCameraTest {
        val controller = controller()
        assertThat(controller.state.value.cameraAccess).isEqualTo(PermissionAccess.GRANTED)
        assertThat(frames.running).isFalse()

        controller.onUiStarted()
        assertThat(frames.running).isTrue()
        assertThat(frames.starts).containsExactly(FrameConfig())

        controller.onUiStopped()
        assertThat(frames.running).isFalse()

        controller.onUiStarted()
        assertThat(frames.running).isTrue()
    }

    @Test
    fun `a second UI starting before the first stops keeps the camera running`() = runCameraTest {
        // On the S26: a launch intent created a new activity on top; the old one stopped last.
        val controller = controller()
        controller.onUiStarted()
        controller.onUiStarted()
        controller.onUiStopped()
        assertThat(frames.running).isTrue()

        controller.onUiStopped()
        assertThat(frames.running).isFalse()

        // More stops than starts never goes below zero.
        controller.onUiStopped()
        controller.onUiStarted()
        assertThat(frames.running).isTrue()
    }

    @Test
    fun `new capture settings reach the running camera`() = runCameraTest {
        val controller = controller()
        controller.onUiStarted()

        settings.updateCamera(FrameConfig(frameIntervalMs = 2_000, jpegQuality = 50))
        assertThat(frames.starts.last()).isEqualTo(FrameConfig(2_000, 50))
        assertThat(frames.running).isTrue()

        // A server change does not touch the camera.
        val startsBefore = frames.starts.size
        settings.updateServer(CONFIGURED.server.copy(port = 18791))
        assertThat(frames.starts).hasSize(startsBefore)
    }

    @Test
    fun `the camera is asked for once, after the first connection while visible`() = runCameraTest {
        permissions.cameraGranted = false
        val controller = controller()
        assertThat(controller.state.value.cameraAccess).isEqualTo(PermissionAccess.NOT_REQUESTED)

        controller.onUiStarted()
        assertThat(requester.pending.value).isNull()

        transport.connection.value = ConnectionState.Connected
        assertThat(requester.pending.value).isEqualTo(AppPermission.CAMERA)

        permissions.cameraGranted = true
        requester.onResult(AppPermission.CAMERA, PermissionResult.GRANTED)
        assertThat(controller.state.value.cameraAccess).isEqualTo(PermissionAccess.GRANTED)
        assertThat(frames.running).isTrue()
    }

    @Test
    fun `no request while the app is in the background`() = runCameraTest {
        permissions.cameraGranted = false
        val controller = controller()

        transport.connection.value = ConnectionState.Connected
        assertThat(requester.pending.value).isNull()

        // Coming to the foreground while connected asks then.
        controller.onUiStarted()
        assertThat(requester.pending.value).isEqualTo(AppPermission.CAMERA)
    }

    @Test
    fun `a denial is not asked again automatically, but the notice can ask`() = runCameraTest {
        permissions.cameraGranted = false
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        requester.onResult(AppPermission.CAMERA, PermissionResult.DENIED)
        assertThat(controller.state.value.cameraAccess).isEqualTo(PermissionAccess.DENIED)
        assertThat(frames.running).isFalse()

        transport.connection.value = ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Dropped)
        transport.connection.value = ConnectionState.Connected
        controller.onUiStopped()
        controller.onUiStarted()
        assertThat(requester.pending.value).isNull()

        controller.requestCameraAccess()
        assertThat(requester.pending.value).isEqualTo(AppPermission.CAMERA)
        requester.onResult(AppPermission.CAMERA, PermissionResult.DENIED_PERMANENTLY)
        assertThat(controller.state.value.cameraAccess).isEqualTo(PermissionAccess.DENIED_PERMANENTLY)
    }

    @Test
    fun `access granted in system settings is picked up when the app returns`() = runCameraTest {
        permissions.cameraGranted = false
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        requester.onResult(AppPermission.CAMERA, PermissionResult.DENIED_PERMANENTLY)
        controller.onUiStopped()

        permissions.cameraGranted = true
        controller.onUiStarted()
        assertThat(controller.state.value.cameraAccess).isEqualTo(PermissionAccess.GRANTED)
        assertThat(frames.running).isTrue()
    }

    @Test
    fun `the latest frame goes with a message only while the camera is connected`() = runCameraTest {
        val controller = controller()
        controller.onUiStarted()
        transport.connection.value = ConnectionState.Connected
        val jpeg = byteArrayOf(1, 2, 3)
        frames.jpeg = jpeg

        frames.status.value = FrameSourceStatus.Error(FrameError.IN_USE)
        controller.sendText("first")
        assertThat(transport.sent.last().jpeg).isNull()
        assertThat(controller.state.value.transcript.last().withImage).isFalse()
        transport.events.emit(ServerEvent.Reply("vc1", "ok", null))

        frames.status.value = FrameSourceStatus.Connected
        controller.sendText("second")
        assertThat(transport.sent.last().jpeg).isEqualTo(jpeg)
        assertThat(controller.state.value.transcript.last().withImage).isTrue()
        assertThat(controller.state.value.frameStatus).isEqualTo(FrameSourceStatus.Connected)
    }
}
