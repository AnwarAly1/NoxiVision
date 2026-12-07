package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.BuiltInModes
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.Role
import com.noxideus.noxivision.core.model.TranscriptEntry
import com.noxideus.noxivision.core.model.TurnState
import com.noxideus.noxivision.core.model.wireText
import com.noxideus.noxivision.core.network.OutgoingMessage
import com.noxideus.noxivision.core.network.SendResult
import com.noxideus.noxivision.core.network.ServerEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Phase 2: text messages, transcript, replies and edits, the awaiting-reply lock, reset (PARITY B1–B9). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionMessagingTest {

    private val transport = FakeTransport()
    private val clock = FakeClock(now = 1_000)

    private fun TestScope.connectedController(): SessionController {
        val controller = SessionController(
            transport, FakeSettingsRepository(CONFIGURED), FakeModesRepository(), FakePermissionChecker(), PermissionCoordinator(),
            FakeNetworkMonitor(), FakeBackgroundSession(), FakeFrameSource(), FakeFrameSource(FrameSourceType.GLASSES), FakeGlassesManager(), FakeCodeReader(), FakeSpeechToText(), FakeSpeechOutput(), FakeAudioRouter(),
            FakeWakeWordListener(), FakeEarcons(), FakeLocationSource(), FakeNavigator(), clock, backgroundScope, AssistantPort.None,
        )
        transport.connection.value = ConnectionState.Connected
        return controller
    }

    private fun runMessagingTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    private fun reply(id: String, text: String) = ServerEvent.Reply(id, text, audioUrl = null)

    @Test
    fun `a message shows at once, goes out with the General prefix as the phone, and waits`() = runMessagingTest {
        val controller = connectedController()

        assertThat(controller.sendText("  What is this?  ")).isEqualTo(SendOutcome.SENT)

        val state = controller.state.value
        assertThat(state.transcript).containsExactly(TranscriptEntry("android-1000-1", Role.USER, "What is this?", 1_000))
        assertThat(transport.sent).containsExactly(
            OutgoingMessage("android-1000-1", BuiltInModes.General.wireText("What is this?"), FrameSourceType.PHONE),
        )
        assertThat(state.awaitingReply).isTrue()
        assertThat(state.turn).isEqualTo(TurnState.THINKING)
    }

    @Test
    fun `blank text is ignored`() = runMessagingTest {
        val controller = connectedController()
        assertThat(controller.sendText(" \n ")).isEqualTo(SendOutcome.EMPTY)
        assertThat(transport.sent).isEmpty()
        assertThat(controller.state.value.transcript).isEmpty()
    }

    @Test
    fun `not connected - nothing is sent and a banner explains`() = runMessagingTest {
        val controller = connectedController()
        transport.connection.value = ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Dropped)

        assertThat(controller.sendText("hi")).isEqualTo(SendOutcome.NOT_CONNECTED)
        assertThat(transport.sent).isEmpty()
        assertThat(controller.state.value.transcript).isEmpty()
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.NotSent)
    }

    @Test
    fun `a second message waits for the reply to the first`() = runMessagingTest {
        val controller = connectedController()
        controller.sendText("one")
        assertThat(controller.sendText("two")).isEqualTo(SendOutcome.BUSY)
        assertThat(transport.sent).hasSize(1)
    }

    @Test
    fun `a new reply is appended and ends the wait`() = runMessagingTest {
        val controller = connectedController()
        controller.sendText("What is this?")
        clock.now = 2_000

        transport.events.emit(reply("vc1-1", "A red mug."))

        val state = controller.state.value
        assertThat(state.transcript.last()).isEqualTo(TranscriptEntry("vc1-1", Role.ASSISTANT, "A red mug.", 2_000))
        assertThat(state.awaitingReply).isFalse()
        assertThat(state.turn).isEqualTo(TurnState.SPEAKING)  // the reply is read aloud (Phase 4)
    }

    @Test
    fun `an edit updates the same bubble in place, and it answers a wait`() = runMessagingTest {
        // Found on the S26: asked to correct itself, Claude only calls edit_message.
        val controller = connectedController()
        controller.sendText("What is this?")
        transport.events.emit(reply("vc1-1", "A red mug."))
        controller.sendText("Please correct that.")

        transport.events.emit(reply("vc1-1", "A red ceramic mug."))

        val state = controller.state.value
        assertThat(state.transcript.map { it.text })
            .containsExactly("What is this?", "A red ceramic mug.", "Please correct that.").inOrder()
        assertThat(state.awaitingReply).isFalse()
        assertThat(state.turn).isEqualTo(TurnState.SPEAKING)  // the reply is read aloud (Phase 4)
        advanceTimeBy(SessionController.REPLY_TIMEOUT_MS + 1)
        assertThat(controller.state.value.banner).isNull()
    }

    @Test
    fun `a reply with no message before it still shows`() = runMessagingTest {
        val controller = connectedController()
        transport.events.emit(reply("vc9-1", "Hello from Claude."))
        assertThat(controller.state.value.transcript.single().text).isEqualTo("Hello from Claude.")
        assertThat(controller.state.value.turn).isEqualTo(TurnState.SPEAKING)  // the reply is read aloud (Phase 4)
    }

    @Test
    fun `cancel unlocks input, and a late reply still shows`() = runMessagingTest {
        val controller = connectedController()
        controller.sendText("one")

        controller.cancelAwaitingReply()
        assertThat(controller.state.value.awaitingReply).isFalse()
        assertThat(controller.sendText("two")).isEqualTo(SendOutcome.SENT)

        transport.events.emit(reply("vc1-1", "Late answer to one."))
        assertThat(controller.state.value.transcript.map { it.text })
            .containsExactly("one", "two", "Late answer to one.").inOrder()
    }

    @Test
    fun `no reply within 120 s unlocks input with a notice`() = runMessagingTest {
        val controller = connectedController()
        controller.sendText("hi")

        advanceTimeBy(SessionController.REPLY_TIMEOUT_MS - 1)
        assertThat(controller.state.value.awaitingReply).isTrue()

        advanceTimeBy(2)
        assertThat(controller.state.value.awaitingReply).isFalse()
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.ReplyTimeout)
        assertThat(controller.state.value.turn).isEqualTo(TurnState.READY)
    }

    @Test
    fun `a reply in time cancels the timeout`() = runMessagingTest {
        val controller = connectedController()
        controller.sendText("hi")
        transport.events.emit(reply("vc1-1", "Hello."))

        advanceTimeBy(SessionController.REPLY_TIMEOUT_MS + 1)
        assertThat(controller.state.value.banner).isNull()
    }

    @Test
    fun `losing the connection stops waiting, reconnecting is ready, not thinking`() = runMessagingTest {
        val controller = connectedController()
        controller.sendText("hi")
        transport.events.emit(ServerEvent.Thinking("Looking…"))

        transport.connection.value = ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Dropped)
        assertThat(controller.state.value.awaitingReply).isFalse()
        assertThat(controller.state.value.thinking).isNull()
        assertThat(controller.state.value.turn).isEqualTo(TurnState.DISCONNECTED)

        transport.connection.value = ConnectionState.Connected
        assertThat(controller.state.value.turn).isEqualTo(TurnState.READY)
        assertThat(controller.state.value.transcript).hasSize(1)
    }

    @Test
    fun `a failed send marks the bubble not sent and unlocks input`() = runMessagingTest {
        val controller = connectedController()
        transport.sendResult = SendResult.NOT_CONNECTED

        assertThat(controller.sendText("hi")).isEqualTo(SendOutcome.SENT)

        val state = controller.state.value
        assertThat(state.transcript.single().notSent).isTrue()
        assertThat(state.awaitingReply).isFalse()
        assertThat(state.banner).isEqualTo(SessionBanner.NotSent)
    }

    @Test
    fun `thinking shows until the next reply`() = runMessagingTest {
        val controller = connectedController()
        controller.sendText("hi")
        transport.events.emit(ServerEvent.Thinking("Looking…"))
        assertThat(controller.state.value.thinking).isEqualTo("Looking…")

        transport.events.emit(reply("vc1-1", "Done."))
        assertThat(controller.state.value.thinking).isNull()
    }

    @Test
    fun `reset clears the transcript, the wait and the banner, and keeps the connection`() = runMessagingTest {
        val controller = connectedController()
        controller.sendText("hi")
        transport.events.emit(reply("vc1-1", "Hello."))
        controller.sendText("again")

        controller.reset()

        val state = controller.state.value
        assertThat(state.transcript).isEmpty()
        assertThat(state.awaitingReply).isFalse()
        assertThat(state.turn).isEqualTo(TurnState.READY)
        assertThat(transport.conversationResets).isEqualTo(1)
        assertThat(transport.disconnects).isEqualTo(0)

        transport.connection.value = ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.Dropped)
        controller.sendText("x")
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.NotSent)
        controller.reset()
        assertThat(controller.state.value.banner).isNull()
    }
}
