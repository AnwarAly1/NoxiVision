package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.Earcon
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.GlassesInfo
import com.noxideus.noxivision.core.model.GlassesRegistration
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.model.SttEvent
import com.noxideus.noxivision.feature.session.SessionController.Companion.CONVERSATION_QUIET_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.GLASSES_AUTO_LISTEN_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.GLASSES_LISTEN_SETTLE_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.GLASSES_ROUTE_SETTLE_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.NO_SPEECH_TIMEOUT_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * "Hey Meta, start Noxi Vision" (ARCHITECTURE.md §6.6): Meta AI on the glasses hears it, so the
 * phone's mic stays closed between conversations, and the camera rests.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionHeyMetaTest {

    private val transport = FakeTransport()
    private val settings = FakeSettingsRepository(CONFIGURED.copy(speech = SpeechSettings("en-US", PAUSE_MS)))
    private val permissions = FakePermissionChecker()
    private val background = FakeBackgroundSession(startsService = false)
    private val phone = FakeFrameSource()
    private val glassesFrames = FakeFrameSource(FrameSourceType.GLASSES)
    private val glasses = FakeGlassesManager()
    private val stt = FakeSpeechToText()
    private val router = FakeAudioRouter()
    private val wake = FakeWakeWordListener(stt)
    private val earcons = FakeEarcons()
    private val heyMeta = FakeHeyMeta()

    private fun TestScope.controller(connected: Boolean = true): SessionController {
        val controller = SessionController(
            transport, settings, FakeModesRepository(), permissions, PermissionCoordinator(), FakeNetworkMonitor(), background,
            phone, glassesFrames, glasses, FakeCodeReader(), stt, FakeSpeechOutput(), router, wake, earcons, FakeLocationSource(),
            FakeNavigator(), FakeClock(now = 1_000), backgroundScope, AssistantPort.None, CameraHold.None, heyMeta,
        )
        if (connected) transport.connection.value = ConnectionState.Connected
        controller.onUiStarted()
        return controller
    }

    private fun runHeyMetaTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    private fun setSpeech(heyMeta: Boolean, heyClaude: Boolean = false) {
        settings.state.value = settings.state.value.copy(speech = SpeechSettings("en-US", PAUSE_MS, wakeWord = heyClaude, heyMeta = heyMeta))
    }

    private fun micRoutes() = router.calls.filter { it.endsWith("-mic") }

    /** The call, and the moment the glasses' mic takes to come. */
    private fun TestScope.call() {
        heyMeta.call()
        advanceTimeBy(GLASSES_LISTEN_SETTLE_MS + 1)
    }

    // ---------------------------------------------------------------------------------------
    // Between conversations
    // ---------------------------------------------------------------------------------------

    @Test
    fun `between conversations nothing listens and the camera rests`() = runHeyMetaTest {
        val controller = controller()
        assertThat(heyMeta.enabled).isTrue()
        assertThat(controller.state.value.wakeMode).isTrue()
        assertThat(controller.state.value.heyClaude).isFalse()
        assertThat(wake.calls).isEmpty()
        assertThat(stt.starts).isEmpty()
        assertThat(phone.running).isFalse()
    }

    @Test
    fun `without registered glasses nothing can call, so the camera does not rest`() = runHeyMetaTest {
        glasses.info.value = GlassesInfo(registration = GlassesRegistration.NOT_REGISTERED)
        val controller = controller()
        assertThat(controller.state.value.wakeMode).isFalse()
        assertThat(phone.running).isTrue()
        assertThat(wake.calls).isEmpty()
    }

    @Test
    fun `the glasses restored at start don't open the mic when resting begins a moment later`() = runHeyMetaTest {
        settings.state.value = settings.state.value.copy(source = FrameSourceType.GLASSES)
        glasses.info.value = GlassesInfo(registration = GlassesRegistration.UNAVAILABLE)
        val controller = controller()
        assertThat(controller.state.value.source).isEqualTo(FrameSourceType.GLASSES)
        // Meta AI's registration is read a moment after the settings.
        glasses.info.value = GlassesInfo(registration = GlassesRegistration.REGISTERED)
        advanceTimeBy(GLASSES_AUTO_LISTEN_MS + 1)

        assertThat(controller.state.value.wakeMode).isTrue()
        assertThat(controller.state.value.listening).isFalse()
        assertThat(stt.starts).isEmpty()
    }

    @Test
    fun `turned off in Settings, the line closes and the camera runs again`() = runHeyMetaTest {
        val controller = controller()
        setSpeech(heyMeta = false)
        assertThat(heyMeta.enabled).isFalse()
        assertThat(controller.state.value.wakeMode).isFalse()
        assertThat(phone.running).isTrue()

        heyMeta.call()
        advanceTimeBy(GLASSES_LISTEN_SETTLE_MS + 1)
        assertThat(stt.starts).isEmpty()
    }

    @Test
    fun `the state says when the glasses can call`() = runHeyMetaTest {
        val controller = controller()
        assertThat(controller.state.value.heyMetaReady).isFalse()
        heyMeta.ready.value = true
        assertThat(controller.state.value.heyMetaReady).isTrue()
    }

    // ---------------------------------------------------------------------------------------
    // A call
    // ---------------------------------------------------------------------------------------

    @Test
    fun `a call makes the glasses the source, gives them the mic, then chimes and listens`() = runHeyMetaTest {
        val controller = controller()
        heyMeta.call()
        assertThat(controller.state.value.source).isEqualTo(FrameSourceType.GLASSES)
        assertThat(micRoutes().last()).isEqualTo("glasses-mic")
        assertThat(controller.state.value.listening).isFalse()

        advanceTimeBy(GLASSES_LISTEN_SETTLE_MS + 1)
        assertThat(controller.state.value.listening).isTrue()
        assertThat(controller.state.value.conversation).isTrue()
        assertThat(earcons.played).containsExactly(Earcon.LISTENING)
        // Nothing was recorded before the call: the recognizer hears from now on.
        assertThat(stt.audioSince).containsExactly(null)
    }

    @Test
    fun `the glasses' video starts once their mic is settled`() = runHeyMetaTest {
        controller()
        call()
        assertThat(glassesFrames.running).isFalse()
        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS)
        assertThat(glassesFrames.running).isTrue()
    }

    @Test
    fun `the glasses' mic goes back when the conversation is over`() = runHeyMetaTest {
        val controller = controller()
        call()
        advanceTimeBy(NO_SPEECH_TIMEOUT_MS + 1)
        assertThat(controller.state.value.listening).isFalse()
        advanceTimeBy(CONVERSATION_QUIET_MS + 1)

        assertThat(controller.state.value.conversation).isFalse()
        assertThat(micRoutes().takeLast(2)).containsExactly("glasses-mic", "phone-mic").inOrder()
    }

    @Test
    fun `a call with the session stopped connects, then listens`() = runHeyMetaTest {
        val controller = controller(connected = false)
        val before = transport.connects.size
        transport.connection.value = ConnectionState.Idle
        heyMeta.call()
        assertThat(transport.connects).hasSize(before + 1)
        assertThat(controller.state.value.listening).isFalse()

        transport.connection.value = ConnectionState.Connected
        advanceTimeBy(GLASSES_LISTEN_SETTLE_MS + 1)
        assertThat(controller.state.value.listening).isTrue()
    }

    @Test
    fun `a call while listening changes nothing`() = runHeyMetaTest {
        controller()
        call()
        call()
        assertThat(stt.starts).hasSize(1)
        assertThat(earcons.played).containsExactly(Earcon.LISTENING)
    }

    @Test
    fun `the question is sent as it was said`() = runHeyMetaTest {
        controller()
        call()
        glassesFrames.status.value = FrameSourceStatus.Connected
        glassesFrames.jpeg = byteArrayOf(1, 2, 3)
        stt.emit(SttEvent.Partial("What am I looking at?"))
        advanceTimeBy(PAUSE_MS + 1)
        assertThat(transport.sent.map { it.text }.single()).endsWith("What am I looking at?")
    }

    @Test
    fun `with Hey Claude on too, the phone's mic stays, as it listens for the phrase`() = runHeyMetaTest {
        setSpeech(heyMeta = true, heyClaude = true)
        val controller = controller()
        assertThat(wake.calls).containsExactly("start")
        heyMeta.call()
        assertThat(micRoutes()).doesNotContain("glasses-mic")
        assertThat(controller.state.value.listening).isTrue()
    }

    private companion object {
        const val PAUSE_MS = 1_500L
    }
}
