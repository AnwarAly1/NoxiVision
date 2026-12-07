package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.AudioInterruption
import com.noxideus.noxivision.core.model.BuiltInModes
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.SpeechItem
import com.noxideus.noxivision.core.model.SpeechNotice
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.model.SttError
import com.noxideus.noxivision.core.model.SttEvent
import com.noxideus.noxivision.core.model.TurnState
import com.noxideus.noxivision.core.model.wireText
import com.noxideus.noxivision.core.network.ServerEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Phase 4: listening, sending what was said, reading replies aloud, and the hands-free loop (PARITY E, F, G4). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionVoiceTest {

    private val transport = FakeTransport()
    private val settings = FakeSettingsRepository(CONFIGURED.copy(speech = SpeechSettings("fr-FR", 1_500, heyMeta = false)))
    private val permissions = FakePermissionChecker()
    private val requester = PermissionCoordinator()
    private val stt = FakeSpeechToText()
    private val output = FakeSpeechOutput()
    private val router = FakeAudioRouter()

    private fun TestScope.controller(connected: Boolean = true, uiVisible: Boolean = true): SessionController {
        val controller = SessionController(
            transport, settings, FakeModesRepository(), permissions, requester, FakeNetworkMonitor(), FakeBackgroundSession(startsService = false),
            FakeFrameSource(), FakeFrameSource(FrameSourceType.GLASSES), FakeGlassesManager(), FakeCodeReader(), stt, output, router, FakeWakeWordListener(), FakeEarcons(), FakeLocationSource(), FakeNavigator(), FakeClock(now = 1_000), backgroundScope, AssistantPort.None,
        )
        if (connected) transport.connection.value = ConnectionState.Connected
        if (uiVisible) controller.onUiStarted()
        return controller
    }

    private fun runVoiceTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    private fun sentTexts() = transport.sent.map { it.text }

    private fun wire(text: String) = BuiltInModes.General.wireText(text)

    // ---------------------------------------------------------------------------------------
    // Listening and sending (E1, E3, E4, E5, E7)
    // ---------------------------------------------------------------------------------------

    @Test
    fun `a tap opens the mic in the speech language with focus held`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()

        assertThat(stt.starts).containsExactly("fr-FR" to 1_500L + SessionController.END_SILENCE_MARGIN_MS)
        assertThat(router.calls).containsExactly("listen")
        assertThat(controller.state.value.listening).isTrue()
        assertThat(controller.state.value.turn).isEqualTo(TurnState.LISTENING)
    }

    @Test
    fun `the reply voice gets ready while the user speaks and when a message goes`() = runVoiceTest {
        val controller = controller()
        assertThat(output.prepares).isEqualTo(0)
        controller.onMicTap()
        assertThat(output.prepares).isEqualTo(1)
        controller.sendText("typed instead")
        assertThat(output.prepares).isEqualTo(2)
    }

    @Test
    fun `silence after the last words sends them`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Partial("Qu'est-ce"))
        assertThat(controller.state.value.partial).isEqualTo("Qu'est-ce")
        advanceTimeBy(1_000)
        stt.emit(SttEvent.Partial("Qu'est-ce que c'est ?"))
        advanceTimeBy(1_499)
        assertThat(transport.sent).isEmpty()

        advanceTimeBy(2)
        assertThat(sentTexts()).containsExactly(wire("Qu'est-ce que c'est ?"))
        assertThat(stt.cancels).isEqualTo(1)
        val state = controller.state.value
        assertThat(state.listening).isFalse()
        assertThat(state.partial).isEmpty()
        assertThat(state.turn).isEqualTo(TurnState.THINKING)
    }

    @Test
    fun `a final result at a short pause does not end the utterance - the parts are joined`() = runVoiceTest {
        // On the API 36 emulator the on-device recognizer ends its session 0.65 s into a pause.
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Partial("Hello"))
        stt.emit(SttEvent.Final("Hello, Claude."))
        assertThat(stt.starts).hasSize(2)
        assertThat(controller.state.value.listening).isTrue()
        assertThat(controller.state.value.partial).isEqualTo("Hello, Claude.")
        assertThat(transport.sent).isEmpty()

        advanceTimeBy(1_000)
        stt.emit(SttEvent.Partial("What do"))
        assertThat(controller.state.value.partial).isEqualTo("Hello, Claude. What do")
        stt.emit(SttEvent.Final("What do you see?"))
        advanceTimeBy(1_499)
        assertThat(transport.sent).isEmpty()
        advanceTimeBy(2)
        assertThat(sentTexts()).containsExactly(wire("Hello, Claude. What do you see?"))
        assertThat(controller.state.value.listening).isFalse()
    }

    @Test
    fun `a segmented session joins its parts and sends when it ends`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Partial("Hello"))
        stt.emit(SttEvent.Segment("Hello, Claude."))
        stt.emit(SttEvent.Partial("What do"))
        assertThat(controller.state.value.partial).isEqualTo("Hello, Claude. What do")
        stt.emit(SttEvent.Segment("What do you see?"))
        // The recognizer keeps listening by itself: no new session.
        assertThat(stt.starts).hasSize(1)
        stt.emit(SttEvent.End)
        assertThat(sentTexts()).containsExactly(wire("Hello, Claude. What do you see?"))
        assertThat(controller.state.value.listening).isFalse()
    }

    @Test
    fun `a segmented session that ends with nothing heard goes back to ready`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.End)
        assertThat(controller.state.value.turn).isEqualTo(TurnState.READY)
        assertThat(transport.sent).isEmpty()
    }

    @Test
    fun `the pause is counted from the last words, not from the final result`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Partial("Hello"))
        advanceTimeBy(650)
        stt.emit(SttEvent.Final("Hello."))
        advanceTimeBy(851)
        assertThat(sentTexts()).containsExactly(wire("Hello."))
    }

    @Test
    fun `speech beginning again after a part holds the send until its words arrive`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Partial("Hello"))
        stt.emit(SttEvent.Final("Hello."))
        advanceTimeBy(1_200)
        stt.emit(SttEvent.SpeechBegan)
        advanceTimeBy(1_000)
        assertThat(transport.sent).isEmpty()
        stt.emit(SttEvent.Partial("What do you see"))
        advanceTimeBy(1_501)
        assertThat(sentTexts()).containsExactly(wire("Hello. What do you see"))
    }

    @Test
    fun `speech beginning before any words does not start the pause timer`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.SpeechBegan)
        advanceTimeBy(5_000)
        assertThat(controller.state.value.listening).isTrue()
        assertThat(transport.sent).isEmpty()
    }

    @Test
    fun `a mic that hears no words closes quietly`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        advanceTimeBy(SessionController.NO_SPEECH_TIMEOUT_MS - 1)
        assertThat(controller.state.value.listening).isTrue()
        advanceTimeBy(2)
        assertThat(controller.state.value.listening).isFalse()
        assertThat(controller.state.value.banner).isNull()
        assertThat(stt.cancels).isEqualTo(1)
        assertThat(transport.sent).isEmpty()
    }

    @Test
    fun `words before the no-speech timeout keep the mic open`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        advanceTimeBy(7_000)
        stt.emit(SttEvent.Partial("Wait"))
        advanceTimeBy(1_200)
        assertThat(controller.state.value.listening).isTrue()
        advanceTimeBy(400)
        assertThat(sentTexts()).containsExactly(wire("Wait"))
    }

    @Test
    fun `a held mic never times out for lack of speech`() = runVoiceTest {
        val controller = controller()
        controller.startHoldToTalk()
        advanceTimeBy(30_000)
        assertThat(controller.state.value.listening).isTrue()
    }

    @Test
    fun `an utterance ending on its own closes the mic`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Segment("Hello."))
        stt.emit(SttEvent.End)
        assertThat(stt.cancels).isEqualTo(1)
    }

    @Test
    fun `nothing more heard after a part sends the parts`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Final("Just this."))
        stt.emit(SttEvent.Error(SttError.NO_SPEECH))
        assertThat(sentTexts()).containsExactly(wire("Just this."))
        assertThat(controller.state.value.banner).isNull()
    }

    @Test
    fun `an empty final result with nothing heard closes the mic`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Final(""))
        assertThat(controller.state.value.listening).isFalse()
        assertThat(stt.starts).hasSize(1)
        assertThat(transport.sent).isEmpty()
    }

    @Test
    fun `a tap while listening closes the mic without sending, as on iOS`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Partial("never mind"))
        controller.onMicTap()

        assertThat(controller.state.value.listening).isFalse()
        assertThat(controller.state.value.turn).isEqualTo(TurnState.READY)
        advanceTimeBy(5_000)
        assertThat(transport.sent).isEmpty()
    }

    @Test
    fun `nothing heard goes back to ready without a banner`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Error(SttError.NO_SPEECH))

        assertThat(controller.state.value.turn).isEqualTo(TurnState.READY)
        assertThat(controller.state.value.banner).isNull()
        assertThat(transport.sent).isEmpty()
    }

    @Test
    fun `an error shows Mic, but words already heard are still sent`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        stt.emit(SttEvent.Error(SttError.NETWORK))
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.SpeechError(SttError.NETWORK))

        controller.onMicTap()
        assertThat(controller.state.value.banner).isNull()
        stt.emit(SttEvent.Partial("hello there"))
        stt.emit(SttEvent.Error(SttError.SERVER))
        assertThat(sentTexts()).containsExactly(wire("hello there"))
    }

    @Test
    fun `a typed message closes the open mic`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        controller.sendText("typed instead")
        assertThat(controller.state.value.listening).isFalse()
        assertThat(stt.cancels).isEqualTo(1)
        assertThat(sentTexts()).containsExactly(wire("typed instead"))
    }

    @Test
    fun `no recognizer - a banner, no prompt, typing still works`() = runVoiceTest {
        stt.available = false
        val controller = controller()
        controller.onMicTap()

        assertThat(stt.starts).isEmpty()
        assertThat(requester.pending.value).isNull()
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.SpeechUnavailable)
        assertThat(controller.state.value.speechAvailable).isFalse()
    }

    @Test
    fun `the mic does nothing while disconnected, and a lost connection closes it`() = runVoiceTest {
        val controller = controller(connected = false)
        controller.onMicTap()
        assertThat(stt.starts).isEmpty()

        transport.connection.value = ConnectionState.Connected
        controller.onMicTap()
        transport.connection.value = ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Dropped)
        assertThat(controller.state.value.listening).isFalse()
        assertThat(stt.cancels).isEqualTo(1)
    }

    @Test
    fun `without the session service, leaving the app closes the mic`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        controller.onUiStopped()
        assertThat(controller.state.value.listening).isFalse()
        assertThat(stt.cancels).isEqualTo(1)
    }

    // ---------------------------------------------------------------------------------------
    // Microphone permission (E8)
    // ---------------------------------------------------------------------------------------

    @Test
    fun `the first tap asks for the mic, then listens`() = runVoiceTest {
        permissions.micGranted = false
        val controller = controller()
        controller.onMicTap()
        assertThat(requester.pending.value).isEqualTo(AppPermission.MICROPHONE)
        assertThat(stt.starts).isEmpty()

        permissions.micGranted = true
        requester.onResult(AppPermission.MICROPHONE, PermissionResult.GRANTED)
        assertThat(controller.state.value.micAccess).isEqualTo(PermissionAccess.GRANTED)
        assertThat(stt.starts).hasSize(1)
    }

    @Test
    fun `a refused mic shows why, with app settings once the system stops asking`() = runVoiceTest {
        permissions.micGranted = false
        val controller = controller()
        controller.onMicTap()
        requester.onResult(AppPermission.MICROPHONE, PermissionResult.DENIED)
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.MicDenied(permanently = false))

        controller.onMicTap()
        requester.onResult(AppPermission.MICROPHONE, PermissionResult.DENIED_PERMANENTLY)
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.MicDenied(permanently = true))
        assertThat(controller.state.value.micAccess).isEqualTo(PermissionAccess.DENIED_PERMANENTLY)
        assertThat(stt.starts).isEmpty()

        // Granted in system settings: the banner goes when the app comes back.
        permissions.micGranted = true
        controller.onUiStopped()
        controller.onUiStarted()
        assertThat(controller.state.value.banner).isNull()
        assertThat(controller.state.value.micAccess).isEqualTo(PermissionAccess.GRANTED)
    }

    @Test
    fun `a hold asks for the mic but does not listen after the prompt`() = runVoiceTest {
        permissions.micGranted = false
        val controller = controller()
        controller.startHoldToTalk()
        controller.endHoldToTalk()
        permissions.micGranted = true
        requester.onResult(AppPermission.MICROPHONE, PermissionResult.GRANTED)
        assertThat(stt.starts).isEmpty()
    }

    // ---------------------------------------------------------------------------------------
    // Hold to talk (E3)
    // ---------------------------------------------------------------------------------------

    @Test
    fun `hold to talk - silence does not end it, the release does`() = runVoiceTest {
        val controller = controller()
        controller.startHoldToTalk()
        assertThat(stt.starts).containsExactly("fr-FR" to SessionController.HOLD_END_SILENCE_MS)
        assertThat(controller.state.value.holdToTalk).isTrue()

        stt.emit(SttEvent.Partial("first part"))
        // The recognizer ends a part on its own; the hold goes on.
        stt.emit(SttEvent.Final("First part."))
        assertThat(stt.starts).hasSize(2)
        advanceTimeBy(5_000)
        assertThat(transport.sent).isEmpty()

        controller.endHoldToTalk()
        assertThat(stt.stops).isEqualTo(1)
        stt.emit(SttEvent.Final("And more."))
        assertThat(sentTexts()).containsExactly(wire("First part. And more."))
    }

    @Test
    fun `a released hold sends what was shown if the recognizer never answers`() = runVoiceTest {
        val controller = controller()
        controller.startHoldToTalk()
        stt.emit(SttEvent.Partial("stuck words"))
        controller.endHoldToTalk()
        advanceTimeBy(SessionController.FINAL_RESULT_WAIT_MS + 1)

        assertThat(sentTexts()).containsExactly(wire("stuck words"))
        assertThat(controller.state.value.listening).isFalse()
    }

    @Test
    fun `a released hold with nothing heard closes the mic`() = runVoiceTest {
        val controller = controller()
        controller.startHoldToTalk()
        controller.endHoldToTalk()
        advanceTimeBy(SessionController.FINAL_RESULT_WAIT_MS + 1)
        assertThat(controller.state.value.listening).isFalse()
        assertThat(transport.sent).isEmpty()
    }

    // ---------------------------------------------------------------------------------------
    // Replies read aloud, hands-free loop, interrupt (F1, F2, F7, E6, B11)
    // ---------------------------------------------------------------------------------------

    @Test
    fun `a new reply is read aloud, server audio first, and an edit is not`() = runVoiceTest {
        val controller = controller()
        controller.sendText("hi")
        transport.events.emit(ServerEvent.Reply("vc1", "Hello.", audioUrl = "http://192.168.1.20:18790/files/tts-1.mp3"))

        assertThat(output.queued).containsExactly(SpeechItem.RemoteAudio("http://192.168.1.20:18790/files/tts-1.mp3", "Hello."))
        assertThat(controller.state.value.turn).isEqualTo(TurnState.SPEAKING)
        assertThat(router.calls.last()).isEqualTo("speak")

        transport.events.emit(ServerEvent.Reply("vc1", "Hello, edited.", audioUrl = null))
        transport.events.emit(ServerEvent.Reply("vc2", "A second reply.", audioUrl = null))
        assertThat(output.queued).containsExactly(
            SpeechItem.RemoteAudio("http://192.168.1.20:18790/files/tts-1.mp3", "Hello."),
            SpeechItem.Text("A second reply."),
        ).inOrder()
    }

    @Test
    fun `when the reply ends, the app listens again after 300 ms`() = runVoiceTest {
        val controller = controller()
        controller.sendText("hi")
        transport.events.emit(ServerEvent.Reply("vc1", "Hello.", audioUrl = null))
        output.finish()

        assertThat(controller.state.value.speaking).isFalse()
        assertThat(controller.state.value.turn).isEqualTo(TurnState.READY)
        advanceTimeBy(SessionController.AUDIO_SETTLE_MS - 1)
        assertThat(stt.starts).isEmpty()
        advanceTimeBy(2)
        assertThat(stt.starts).hasSize(1)
        assertThat(controller.state.value.turn).isEqualTo(TurnState.LISTENING)
    }

    @Test
    fun `the hands-free loop never prompts, and without the session service needs the app on screen`() = runVoiceTest {
        permissions.micGranted = false
        val controller = controller()
        transport.events.emit(ServerEvent.Reply("vc1", "Hello.", audioUrl = null))
        output.finish()
        advanceTimeBy(1_000)
        assertThat(requester.pending.value).isNull()
        assertThat(stt.starts).isEmpty()

        permissions.micGranted = true
        controller.onUiStopped()
        transport.events.emit(ServerEvent.Reply("vc2", "Again.", audioUrl = null))
        output.finish()
        advanceTimeBy(1_000)
        assertThat(stt.starts).isEmpty()
    }

    @Test
    fun `no hands-free listening while a newer message waits for its reply`() = runVoiceTest {
        val controller = controller()
        transport.events.emit(ServerEvent.Reply("vc1", "Hello.", audioUrl = null))
        controller.sendText("another question")
        assertThat(controller.state.value.turn).isEqualTo(TurnState.THINKING)
        output.finish()
        advanceTimeBy(1_000)
        assertThat(stt.starts).isEmpty()
    }

    @Test
    fun `a tap while speaking stops the reply and listens after 300 ms`() = runVoiceTest {
        val controller = controller()
        transport.events.emit(ServerEvent.Reply("vc1", "A long answer.", audioUrl = null))
        controller.onMicTap()

        assertThat(output.stops).isEqualTo(1)
        assertThat(controller.state.value.speaking).isFalse()
        advanceTimeBy(SessionController.AUDIO_SETTLE_MS + 1)
        assertThat(stt.starts).hasSize(1)
        // Stopped by the user: the hands-free loop does not start a second session.
        advanceTimeBy(1_000)
        assertThat(stt.starts).hasSize(1)
    }

    @Test
    fun `a reply arriving while listening closes the mic and is read`() = runVoiceTest {
        val controller = controller()
        controller.onMicTap()
        transport.events.emit(ServerEvent.Reply("vc1", "Late answer.", audioUrl = null))

        assertThat(controller.state.value.listening).isFalse()
        assertThat(stt.cancels).isEqualTo(1)
        assertThat(output.queued).containsExactly(SpeechItem.Text("Late answer."))
    }

    // ---------------------------------------------------------------------------------------
    // Interruptions, reset, notices, focus (G4, B9, F5, F6)
    // ---------------------------------------------------------------------------------------

    @Test
    fun `a call stops listening and speaking, and nothing restarts`() = runVoiceTest {
        val controller = controller()
        transport.events.emit(ServerEvent.Reply("vc1", "Hello.", audioUrl = null))
        router.interruptions.emit(AudioInterruption.CALL)
        assertThat(output.stops).isEqualTo(1)
        assertThat(controller.state.value.turn).isEqualTo(TurnState.READY)

        controller.onMicTap()
        router.interruptions.emit(AudioInterruption.FOCUS_LOST)
        assertThat(controller.state.value.listening).isFalse()
        advanceTimeBy(5_000)
        assertThat(stt.starts).hasSize(1)
    }

    @Test
    fun `reset stops the voice`() = runVoiceTest {
        val controller = controller()
        transport.events.emit(ServerEvent.Reply("vc1", "Hello.", audioUrl = null))
        controller.reset()
        assertThat(output.stops).isEqualTo(1)
        assertThat(controller.state.value.speaking).isFalse()
    }

    @Test
    fun `voice notices become banners`() = runVoiceTest {
        val controller = controller()
        output.notices.emit(SpeechNotice.ElevenLabsFailed(401))
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.ElevenLabsFailed(401))
        output.notices.emit(SpeechNotice.SystemVoiceFallback("ar-MA"))
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.SystemVoiceFallback("ar-MA"))
        output.notices.emit(SpeechNotice.NoVoice)
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.NoVoice)
    }

    @Test
    fun `audio focus is kept between a reply and listening again, then given back`() = runVoiceTest {
        val controller = controller()
        transport.events.emit(ServerEvent.Reply("vc1", "Hello.", audioUrl = null))
        output.finish()
        advanceTimeBy(SessionController.AUDIO_SETTLE_MS + 1)
        assertThat(router.calls).containsExactly("speak", "listen").inOrder()

        stt.emit(SttEvent.Error(SttError.NO_SPEECH))
        advanceTimeBy(SessionController.AUDIO_RELEASE_DELAY_MS + 1)
        runCurrent()
        assertThat(router.calls).containsExactly("speak", "listen", "release").inOrder()
        assertThat(controller.state.value.turn).isEqualTo(TurnState.READY)
    }
}
