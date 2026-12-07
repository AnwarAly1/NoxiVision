package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.AppSettings
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.BuiltInModes
import com.noxideus.noxivision.core.model.CodeType
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.DetectedCode
import com.noxideus.noxivision.core.model.ModesState
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.ServerSettings
import com.noxideus.noxivision.core.model.wireText
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Phase 5: vision modes on every message, and codes read by the camera (PARITY B2, D2–D4, I2–I4). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionModesTest {

    private val transport = FakeTransport()
    private val codes = FakeCodeReader()
    private val qr = DetectedCode(CodeType.QR, "https://example.com/menu")

    private fun TestScope.controller(modes: FakeModesRepository = FakeModesRepository(), connected: Boolean = true): SessionController {
        val controller = SessionController(
            transport, FakeSettingsRepository(CONFIGURED), modes, FakePermissionChecker(), PermissionCoordinator(),
            FakeNetworkMonitor(), FakeBackgroundSession(), FakeFrameSource(), FakeFrameSource(FrameSourceType.GLASSES), FakeGlassesManager(), codes, FakeSpeechToText(), FakeSpeechOutput(),
            FakeAudioRouter(), FakeWakeWordListener(), FakeEarcons(), FakeLocationSource(), FakeNavigator(), FakeClock(now = 1_000), backgroundScope, AssistantPort.None,
        )
        if (connected) transport.connection.value = ConnectionState.Connected
        return controller
    }

    private fun runModesTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    private fun sentTexts() = transport.sent.map { it.text }

    // ---------------------------------------------------------------------------------------
    // Modes (B2, I2, I4)
    // ---------------------------------------------------------------------------------------

    @Test
    fun `a message carries the active mode's prompt`() = runModesTest {
        val controller = controller(FakeModesRepository(ModesState(activeId = "mechanic")))
        controller.sendText("What part is this?")
        assertThat(sentTexts()).containsExactly(BuiltInModes.Mechanic.wireText("What part is this?"))
    }

    @Test
    fun `a tapped pill applies at once and is saved`() = runModesTest {
        val modes = FakeModesRepository()
        val controller = controller(modes)
        controller.selectMode("electrician")
        assertThat(controller.state.value.modes.active).isEqualTo(BuiltInModes.Electrician)
        assertThat(modes.activations).containsExactly("electrician")
        controller.sendText("Read this panel")
        assertThat(sentTexts()).containsExactly(BuiltInModes.Electrician.wireText("Read this panel"))
    }

    @Test
    fun `an unknown or already active mode is not saved again`() = runModesTest {
        val modes = FakeModesRepository()
        val controller = controller(modes)
        controller.selectMode("general")
        controller.selectMode("custom_missing")
        assertThat(modes.activations).isEmpty()
        assertThat(controller.state.value.modes.active).isEqualTo(BuiltInModes.General)
    }

    @Test
    fun `a change made in Settings is followed`() = runModesTest {
        val modes = FakeModesRepository(ModesState(activeId = "plumber"))
        val controller = controller(modes)
        assertThat(controller.state.value.modes.active).isEqualTo(BuiltInModes.Plumber)
        // Deleting the active custom mode in Settings makes General active.
        modes.state.value = ModesState()
        controller.sendText("Hi")
        assertThat(sentTexts()).containsExactly(BuiltInModes.General.wireText("Hi"))
    }

    // ---------------------------------------------------------------------------------------
    // Codes (D2, D3, D4)
    // ---------------------------------------------------------------------------------------

    @Test
    fun `in QR Scanner mode a code goes to Claude at once`() = runModesTest {
        val controller = controller(FakeModesRepository(ModesState(activeId = BuiltInModes.QR_SCANNER_ID)))
        codes.codes.emit(qr)
        assertThat(sentTexts()).containsExactly(
            BuiltInModes.QrScanner.wireText("I scanned a QR code: https://example.com/menu. What is this?"),
        )
        assertThat(controller.state.value.codeToast).isNull()
        assertThat(controller.state.value.codesRead).isEqualTo(1)
    }

    @Test
    fun `in QR Scanner mode a code read while a reply is awaited is offered instead`() = runModesTest {
        val controller = controller(FakeModesRepository(ModesState(activeId = BuiltInModes.QR_SCANNER_ID)))
        controller.sendText("Hello")
        codes.codes.emit(qr)
        assertThat(transport.sent).hasSize(1)
        assertThat(controller.state.value.codeToast).isEqualTo(CodeToast(qr))
    }

    @Test
    fun `in QR Scanner mode a code read while disconnected is offered instead`() = runModesTest {
        val controller = controller(FakeModesRepository(ModesState(activeId = BuiltInModes.QR_SCANNER_ID)), connected = false)
        codes.codes.emit(qr)
        assertThat(transport.sent).isEmpty()
        assertThat(controller.state.value.codeToast).isEqualTo(CodeToast(qr))
    }

    @Test
    fun `in other modes a code shows the banner for 5 s`() = runModesTest {
        val controller = controller()
        codes.codes.emit(qr)
        assertThat(transport.sent).isEmpty()
        assertThat(controller.state.value.codeToast).isEqualTo(CodeToast(qr))
        advanceTimeBy(SessionController.CODE_TOAST_MS - 1)
        assertThat(controller.state.value.codeToast).isNotNull()
        advanceTimeBy(2)
        assertThat(controller.state.value.codeToast).isNull()
    }

    @Test
    fun `a newer code replaces the banner and gets its own 5 s`() = runModesTest {
        val controller = controller()
        codes.codes.emit(qr)
        advanceTimeBy(4_000)
        val ean = DetectedCode(CodeType.EAN_13, "6111242100015")
        codes.codes.emit(ean)
        advanceTimeBy(4_000)
        assertThat(controller.state.value.codeToast).isEqualTo(CodeToast(ean))
        assertThat(controller.state.value.codesRead).isEqualTo(2)
    }

    @Test
    fun `Send from the banner sends the iOS sentence with the mode prompt`() = runModesTest {
        val controller = controller(FakeModesRepository(ModesState(activeId = "inventory")))
        codes.codes.emit(DetectedCode(CodeType.EAN_13, "6111242100015"))
        controller.sendScannedCode()
        assertThat(sentTexts()).containsExactly(
            BuiltInModes.Inventory.wireText("I scanned a EAN-13 code: 6111242100015. What is this?"),
        )
        assertThat(controller.state.value.codeToast).isNull()
    }

    @Test
    fun `Copy marks the banner copied and closes it after 1_5 s`() = runModesTest {
        val controller = controller()
        codes.codes.emit(qr)
        advanceTimeBy(4_000)
        controller.onCodeCopied()
        assertThat(controller.state.value.codeToast).isEqualTo(CodeToast(qr, copied = true))
        // The 5 s no longer apply: 1.5 s from the copy.
        advanceTimeBy(1_499)
        assertThat(controller.state.value.codeToast).isNotNull()
        advanceTimeBy(2)
        assertThat(controller.state.value.codeToast).isNull()
    }

    @Test
    fun `the banner can be closed, and Reset closes it`() = runModesTest {
        val controller = controller()
        codes.codes.emit(qr)
        controller.dismissCodeToast()
        assertThat(controller.state.value.codeToast).isNull()
        codes.codes.emit(qr)
        controller.reset()
        assertThat(controller.state.value.codeToast).isNull()
        // Nothing left to send or copy.
        controller.sendScannedCode()
        controller.onCodeCopied()
        assertThat(transport.sent).isEmpty()
        assertThat(controller.state.value.codeToast).isNull()
    }

    private companion object {
        val CONFIGURED = AppSettings(server = ServerSettings(host = "192.168.1.20", token = "secret-token"), speech = NO_CALLS)
    }
}
