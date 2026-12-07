package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.BuiltInModes
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.Earcon
import com.noxideus.noxivision.core.model.FrameError
import com.noxideus.noxivision.core.model.FrameSourceStatus
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.SpeechSettings
import com.noxideus.noxivision.core.model.SttEvent
import com.noxideus.noxivision.core.model.TurnState
import com.noxideus.noxivision.core.model.WakeWordState
import com.noxideus.noxivision.core.model.wireText
import com.noxideus.noxivision.core.network.ServerEvent
import com.noxideus.noxivision.feature.session.SessionController.Companion.AUDIO_SETTLE_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.CAMERA_LINGER_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.CONVERSATION_QUIET_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.FIRST_FRAME_WAIT_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.GLASSES_AUTO_LISTEN_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.GLASSES_ROUTE_SETTLE_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.NO_SPEECH_TIMEOUT_MS
import com.noxideus.noxivision.feature.session.SessionController.Companion.WAKE_PREROLL_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Phase 8: "Hey Claude" starts a conversation; the camera runs only during one (ARCHITECTURE.md §6.6). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionWakeTest {

    private val transport = FakeTransport()
    private val settings = FakeSettingsRepository(CONFIGURED.copy(speech = speech(wakeWord = true)))
    private val permissions = FakePermissionChecker()
    private val background = FakeBackgroundSession(startsService = false)
    private val phone = FakeFrameSource()
    private val glassesFrames = FakeFrameSource(FrameSourceType.GLASSES)
    private val stt = FakeSpeechToText()
    private val output = FakeSpeechOutput()
    private val router = FakeAudioRouter()
    private val wake = FakeWakeWordListener(stt)
    private val earcons = FakeEarcons()

    private fun TestScope.controller(connected: Boolean = true): SessionController {
        val controller = SessionController(
            transport, settings, FakeModesRepository(), permissions, PermissionCoordinator(), FakeNetworkMonitor(), background,
            phone, glassesFrames, FakeGlassesManager(), FakeCodeReader(), stt, output, router, wake, earcons, FakeLocationSource(), FakeNavigator(), FakeClock(now = 1_000),
            backgroundScope, AssistantPort.None,
        )
        if (connected) transport.connection.value = ConnectionState.Connected
        controller.onUiStarted()
        return controller
    }

    private fun runWakeTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    private fun speech(wakeWord: Boolean) = SpeechSettings("en-US", PAUSE_MS, wakeWord, heyMeta = false)

    private fun setWakeWord(on: Boolean) {
        settings.state.value = settings.state.value.copy(speech = speech(wakeWord = on))
    }

    private fun sentTexts() = transport.sent.map { it.text }

    private fun wire(text: String) = BuiltInModes.General.wireText(text)

    private fun cameraReady(jpeg: ByteArray = FRAME) {
        phone.status.value = FrameSourceStatus.Connected
        phone.jpeg = jpeg
    }

    /** Says [words] and pauses, so the utterance is sent. */
    private fun TestScope.say(words: String) {
        stt.emit(SttEvent.Partial(words))
        advanceTimeBy(PAUSE_MS + 1)
    }

    // ---------------------------------------------------------------------------------------
    // Waiting for the phrase
    // ---------------------------------------------------------------------------------------

    @Test
    fun `between conversations the wake word listens and the camera is off`() = runWakeTest {
        val controller = controller()
        assertThat(wake.calls).containsExactly("start")
        assertThat(controller.state.value.wakeWord).isEqualTo(WakeWordState.LISTENING)
        assertThat(controller.state.value.conversation).isFalse()
        assertThat(controller.state.value.turn).isEqualTo(TurnState.READY)
        assertThat(phone.running).isFalse()
        assertThat(stt.starts).isEmpty()
    }

    @Test
    fun `the wake word waits for the connection and the microphone`() = runWakeTest {
        permissions.micGranted = false
        val controller = controller(connected = false)
        transport.connection.value = ConnectionState.Connected
        assertThat(wake.calls).isEmpty()

        // Allowed in system settings, then back to the app.
        permissions.micGranted = true
        controller.onUiStopped()
        controller.onUiStarted()
        assertThat(wake.calls).containsExactly("start")

        transport.connection.value = ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Dropped)
        assertThat(wake.calls).containsExactly("start", "stop").inOrder()
    }

    @Test
    fun `without the session service the wake word stops with the app away and the phrase is ignored`() = runWakeTest {
        val controller = controller()
        controller.onUiStopped()
        assertThat(wake.calls).containsExactly("start", "stop").inOrder()

        wake.hear(atMs = 50_000)
        assertThat(earcons.played).isEmpty()
        assertThat(controller.state.value.listening).isFalse()
    }

    @Test
    fun `under the session service the wake word goes on with the screen off, without the phone camera`() = runWakeTest {
        background.startsService = true
        val controller = controller()
        controller.onUiStopped()
        assertThat(wake.state.value).isEqualTo(WakeWordState.LISTENING)

        wake.hear(atMs = 50_000)
        assertThat(controller.state.value.listening).isTrue()
        assertThat(phone.running).isFalse()

        // No camera is starting, so the question goes at once, without a frame.
        say("What is this?")
        assertThat(transport.sent.single().jpeg).isNull()
    }

    @Test
    fun `under the session service the glasses start for a conversation with the screen off`() = runWakeTest {
        background.startsService = true
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        controller.onUiStopped()
        assertThat(glassesFrames.running).isFalse()

        wake.hear(atMs = 50_000)
        assertThat(glassesFrames.running).isTrue()
        assertThat(phone.running).isFalse()
    }

    @Test
    fun `closing the app keeps the session listening for the phrase, as Hey Meta does`() = runWakeTest {
        background.startsService = true
        val controller = controller()
        controller.onUiStopped()
        controller.onAppClosed() // swiped away from Recents

        assertThat(transport.disconnects).isEqualTo(0)
        assertThat(controller.state.value.connection).isEqualTo(ConnectionState.Connected)
        assertThat(wake.state.value).isEqualTo(WakeWordState.LISTENING)

        wake.hear(atMs = 50_000)
        assertThat(controller.state.value.listening).isTrue()
        assertThat(earcons.played).containsExactly(Earcon.LISTENING)
    }

    @Test
    fun `a wake word that cannot listen says so`() = runWakeTest {
        wake.fails = true
        val controller = controller()
        assertThat(controller.state.value.wakeWord).isEqualTo(WakeWordState.FAILED)
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.WakeWordUnavailable)
    }

    // ---------------------------------------------------------------------------------------
    // The phrase starts a conversation
    // ---------------------------------------------------------------------------------------

    @Test
    fun `hey Claude chimes, listens from just before it was heard, and starts the camera`() = runWakeTest {
        val controller = controller()
        wake.hear(atMs = 50_000)

        assertThat(earcons.played).containsExactly(Earcon.LISTENING)
        assertThat(controller.state.value.listening).isTrue()
        assertThat(stt.audioSince).containsExactly(50_000 - WAKE_PREROLL_MS)
        assertThat(router.calls).contains("listen")
        // The recognizer had the mic before the wake word let go of it: nothing said in between is lost.
        assertThat(wake.calls).containsExactly("start", "stop (recognizer listening)").inOrder()
        assertThat(controller.state.value.conversation).isTrue()
        assertThat(phone.running).isTrue()
    }

    @Test
    fun `the end of the wake phrase is taken off what was heard`() = runWakeTest {
        controller()
        cameraReady()
        wake.hear(atMs = 50_000)
        say("Claude, what is this?")
        assertThat(sentTexts()).containsExactly(wire("What is this?"))
    }

    @Test
    fun `an utterance started by a tap keeps all its words`() = runWakeTest {
        val controller = controller()
        cameraReady()
        controller.onMicTap()
        assertThat(stt.audioSince).containsExactly(null)
        say("Claude Monet painted this?")
        assertThat(sentTexts()).containsExactly(wire("Claude Monet painted this?"))
    }

    @Test
    fun `the phrase alone sends nothing`() = runWakeTest {
        val controller = controller()
        wake.hear(atMs = 50_000)
        say("Hey Claude")
        assertThat(transport.sent).isEmpty()
        assertThat(controller.state.value.awaitingReply).isFalse()
        assertThat(earcons.played).containsExactly(Earcon.LISTENING, Earcon.CLOSED).inOrder()
    }

    @Test
    fun `a question heard chimes once more`() = runWakeTest {
        controller()
        cameraReady()
        wake.hear(atMs = 50_000)
        say("Claude, what is this?")
        assertThat(earcons.played).containsExactly(Earcon.LISTENING, Earcon.HEARD).inOrder()
    }

    @Test
    fun `without wake mode the mic makes no sound`() = runWakeTest {
        setWakeWord(false)
        val controller = controller()
        cameraReady()
        controller.onMicTap()
        say("What is this?")
        assertThat(transport.sent).hasSize(1)
        assertThat(earcons.played).isEmpty()
    }

    @Test
    fun `the phrase is ignored during a conversation`() = runWakeTest {
        controller()
        wake.hear(atMs = 50_000)
        wake.hear(atMs = 51_000)
        assertThat(earcons.played).containsExactly(Earcon.LISTENING)
        assertThat(stt.starts).hasSize(1)
    }

    // ---------------------------------------------------------------------------------------
    // The camera's first frame
    // ---------------------------------------------------------------------------------------

    @Test
    fun `a message waits for the starting camera's first frame`() = runWakeTest {
        val controller = controller()
        wake.hear(atMs = 50_000)
        phone.status.value = FrameSourceStatus.Connecting
        say("What is this?")
        assertThat(transport.sent).isEmpty()
        assertThat(controller.state.value.turn).isEqualTo(TurnState.THINKING)
        assertThat(controller.state.value.transcript.single().withImage).isFalse()

        // Open, but no frame yet.
        phone.status.value = FrameSourceStatus.Connected
        advanceTimeBy(500)
        assertThat(transport.sent).isEmpty()

        phone.jpeg = FRAME
        advanceTimeBy(200)
        assertThat(transport.sent.single().jpeg).isEqualTo(FRAME)
        assertThat(transport.sent.single().text).isEqualTo(wire("What is this?"))
        assertThat(controller.state.value.transcript.single().withImage).isTrue()
    }

    @Test
    fun `without a frame in time the message goes without one`() = runWakeTest {
        controller()
        wake.hear(atMs = 50_000)
        phone.status.value = FrameSourceStatus.Connecting
        say("What is this?")

        advanceTimeBy(FIRST_FRAME_WAIT_MS - 200)
        assertThat(transport.sent).isEmpty()
        advanceTimeBy(300)
        assertThat(transport.sent.single().jpeg).isNull()
    }

    @Test
    fun `a camera that fails after starting lets the message go at once`() = runWakeTest {
        controller()
        wake.hear(atMs = 50_000)
        phone.status.value = FrameSourceStatus.Connecting
        say("What is this?")
        phone.status.value = FrameSourceStatus.Error(FrameError.IN_USE)
        advanceTimeBy(200)
        assertThat(transport.sent.single().jpeg).isNull()
    }

    @Test
    fun `cancelling while the frame is awaited leaves the message unsent`() = runWakeTest {
        val controller = controller()
        wake.hear(atMs = 50_000)
        say("What is this?")
        controller.cancelAwaitingReply()

        advanceTimeBy(FIRST_FRAME_WAIT_MS + 1)
        assertThat(transport.sent).isEmpty()
        assertThat(controller.state.value.transcript.single().notSent).isTrue()
        assertThat(controller.state.value.awaitingReply).isFalse()
    }

    @Test
    fun `a typed message starts a conversation and waits for the frame too`() = runWakeTest {
        val controller = controller()
        assertThat(controller.sendText("What is this?")).isEqualTo(SendOutcome.SENT)
        assertThat(controller.state.value.conversation).isTrue()
        assertThat(phone.running).isTrue()
        assertThat(wake.calls).containsExactly("start", "stop").inOrder()

        cameraReady()
        advanceTimeBy(200)
        assertThat(transport.sent.single().jpeg).isEqualTo(FRAME)
    }

    // ---------------------------------------------------------------------------------------
    // The end of a conversation
    // ---------------------------------------------------------------------------------------

    @Test
    fun `the conversation is over once nothing is said after the reply`() = runWakeTest {
        val controller = controller()
        cameraReady()
        wake.hear(atMs = 50_000)
        say("What is this?")
        transport.events.emit(ServerEvent.Reply("r1", "A blue mug.", audioUrl = null))
        assertThat(controller.state.value.speaking).isTrue()
        advanceTimeBy(CONVERSATION_QUIET_MS * 3)
        assertThat(controller.state.value.conversation).isTrue()

        // The reply ends; the mic opens again for a follow-up (PARITY E6).
        output.finish()
        advanceTimeBy(AUDIO_SETTLE_MS + 1)
        assertThat(controller.state.value.listening).isTrue()
        assertThat(controller.state.value.conversation).isTrue()

        // Nothing said: the mic closes, and a moment later the conversation is over.
        advanceTimeBy(NO_SPEECH_TIMEOUT_MS)
        assertThat(controller.state.value.listening).isFalse()
        // The mic's chimes, as "Hey Meta": open, question heard, open again for a follow-up, closed.
        assertThat(earcons.played).containsExactly(Earcon.LISTENING, Earcon.HEARD, Earcon.LISTENING, Earcon.CLOSED).inOrder()
        assertThat(controller.state.value.conversation).isTrue()
        advanceTimeBy(CONVERSATION_QUIET_MS + 1)
        assertThat(controller.state.value.conversation).isFalse()
        assertThat(wake.calls).containsExactly("start", "stop (recognizer listening)", "start").inOrder()
        // The camera rests a little later.
        assertThat(phone.running).isTrue()
        advanceTimeBy(CAMERA_LINGER_MS + 1)
        assertThat(phone.running).isFalse()
    }

    @Test
    fun `Hey Claude soon after a conversation finds the camera running, and its picture goes at once`() = runWakeTest {
        val controller = controller()
        cameraReady()
        wake.hear(atMs = 50_000)
        say("What is this?")
        transport.events.emit(ServerEvent.Reply("r1", "A blue mug.", audioUrl = null))
        output.finish()
        advanceTimeBy(AUDIO_SETTLE_MS + NO_SPEECH_TIMEOUT_MS + CONVERSATION_QUIET_MS + 1)
        assertThat(controller.state.value.conversation).isFalse()
        val starts = phone.starts.size

        advanceTimeBy(CAMERA_LINGER_MS / 2)
        wake.hear(atMs = 80_000)
        say("And now?")
        assertThat(phone.running).isTrue()
        assertThat(phone.starts).hasSize(starts)
        assertThat(transport.sent.last().text).isEqualTo(wire("And now?"))
        assertThat(transport.sent.last().jpeg).isEqualTo(FRAME)
    }

    @Test
    fun `a follow-up keeps the conversation going`() = runWakeTest {
        val controller = controller()
        cameraReady()
        wake.hear(atMs = 50_000)
        say("What is this?")
        transport.events.emit(ServerEvent.Reply("r1", "A blue mug.", audioUrl = null))
        output.finish()
        advanceTimeBy(AUDIO_SETTLE_MS + 1)
        say("And the brand?")

        assertThat(sentTexts()).containsExactly(wire("What is this?"), wire("And the brand?")).inOrder()
        assertThat(controller.state.value.conversation).isTrue()
        assertThat(wake.calls).containsExactly("start", "stop (recognizer listening)").inOrder()
    }

    @Test
    fun `a disconnection ends the conversation`() = runWakeTest {
        val controller = controller()
        wake.hear(atMs = 50_000)
        transport.connection.value = ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Dropped)
        advanceTimeBy(CONVERSATION_QUIET_MS + 1)
        assertThat(controller.state.value.conversation).isFalse()
        assertThat(phone.running).isFalse()
    }

    // ---------------------------------------------------------------------------------------
    // Switching wake mode, and the glasses
    // ---------------------------------------------------------------------------------------

    @Test
    fun `turning wake mode on stops the camera until a conversation, and off starts it again`() = runWakeTest {
        setWakeWord(false)
        val controller = controller()
        assertThat(phone.running).isTrue()
        assertThat(wake.calls).isEmpty()

        setWakeWord(true)
        assertThat(controller.state.value.wakeMode).isTrue()
        assertThat(phone.running).isFalse()
        assertThat(wake.calls).containsExactly("start")

        setWakeWord(false)
        assertThat(phone.running).isTrue()
        assertThat(wake.calls).containsExactly("start", "stop").inOrder()
    }

    @Test
    fun `turning wake mode on while listening keeps the camera for that conversation`() = runWakeTest {
        setWakeWord(false)
        val controller = controller()
        controller.onMicTap()
        setWakeWord(true)
        assertThat(controller.state.value.conversation).isTrue()
        assertThat(phone.running).isTrue()
        assertThat(wake.calls).isEmpty()
    }

    @Test
    fun `with the glasses wake mode keeps the phone's mic, and their video starts at once in a conversation`() = runWakeTest {
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        // The phone's mic was the route already, and stays.
        assertThat(router.calls).doesNotContain("glasses-mic")

        // No listening by itself after the switch: the phrase starts conversations.
        advanceTimeBy(GLASSES_AUTO_LISTEN_MS + 1)
        assertThat(controller.state.value.listening).isFalse()
        assertThat(glassesFrames.running).isFalse()

        wake.hear(atMs = 50_000)
        assertThat(glassesFrames.running).isTrue()
        assertThat(router.calls).doesNotContain("glasses-mic")
    }

    @Test
    fun `turning wake mode off on the glasses gives them their mic before their video`() = runWakeTest {
        val controller = controller()
        controller.selectFrameSource(FrameSourceType.GLASSES)
        setWakeWord(false)
        assertThat(router.calls.last()).isEqualTo("glasses-mic")
        assertThat(glassesFrames.running).isFalse()

        advanceTimeBy(GLASSES_ROUTE_SETTLE_MS + 1)
        assertThat(glassesFrames.running).isTrue()
    }

    private companion object {
        const val PAUSE_MS = 1_500L
        val FRAME = byteArrayOf(1, 2, 3)
    }
}
