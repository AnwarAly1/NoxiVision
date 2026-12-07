package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.Assistant
import com.noxideus.noxivision.core.model.ConfirmAnswer
import com.noxideus.noxivision.core.model.ConfirmField
import com.noxideus.noxivision.core.model.ConfirmKind
import com.noxideus.noxivision.core.model.Confirmation
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.SpeechItem
import com.noxideus.noxivision.core.model.SttEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** A confirmation read aloud and answered by voice (ARCHITECTURE.md §6.8). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionConfirmTest {

    private val transport = FakeTransport()
    private val settings = FakeSettingsRepository(CONFIGURED)
    private val stt = FakeSpeechToText()
    private val output = FakeSpeechOutput()
    private val assistant = FakeAssistant()

    private fun TestScope.controller(): SessionController {
        val controller = SessionController(
            transport, settings, FakeModesRepository(), FakePermissionChecker(), PermissionCoordinator(), FakeNetworkMonitor(), FakeBackgroundSession(startsService = false),
            FakeFrameSource(), FakeFrameSource(FrameSourceType.GLASSES), FakeGlassesManager(), FakeCodeReader(), stt, output, FakeAudioRouter(), FakeWakeWordListener(), FakeEarcons(), FakeLocationSource(), FakeNavigator(), FakeClock(now = 1_000), backgroundScope, assistant,
        )
        transport.connection.value = ConnectionState.Connected
        controller.onUiStarted()
        return controller
    }

    private fun runConfirmTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    private fun spoken() = output.queued.filterIsInstance<SpeechItem.Text>().map { it.text }

    /** The prompt is read to the end, the mic opens, and the user says [words]. */
    private fun TestScope.hear(words: String) {
        output.finish()
        advanceTimeBy(SessionController.AUDIO_SETTLE_MS + 1)
        assertThat(stt.listening).isTrue()
        stt.emit(SttEvent.Segment(words))
        stt.emit(SttEvent.End)
    }

    @Test
    fun `the confirmation is read aloud and a spoken yes answers it`() = runConfirmTest {
        val controller = controller()
        assistant.pending.value = CALL
        assertThat(spoken()).containsExactly("Shall I call Sara Alaoui, sir?")
        assertThat(controller.state.value.voiceConfirm).isEqualTo("a1")

        hear("Yes, go ahead.")

        assertThat(assistant.answers).containsExactly("a1" to ConfirmAnswer.ALLOW)
        // The answer is not a message to Claude.
        assertThat(transport.sent).isEmpty()
        assertThat(controller.state.value.voiceConfirm).isNull()
    }

    @Test
    fun `a no anywhere is a no`() = runConfirmTest {
        controller()
        assistant.pending.value = CALL
        hear("Yes… no, wait.")
        assertThat(assistant.answers).containsExactly("a1" to ConfirmAnswer.DENY)
    }

    @Test
    fun `always to something that sends is a plain yes`() = runConfirmTest {
        controller()
        assistant.pending.value = CALL
        hear("Always.")
        assertThat(assistant.answers).containsExactly("a1" to ConfirmAnswer.ALLOW)
    }

    @Test
    fun `an unclear answer is asked once more, then left to the sheet`() = runConfirmTest {
        val controller = controller()
        assistant.pending.value = CALL
        hear("Who is Sara?")
        assertThat(spoken()).containsExactly("Shall I call Sara Alaoui, sir?", Assistant.SPOKEN_ASK_AGAIN).inOrder()
        assertThat(controller.state.value.voiceConfirm).isEqualTo("a1")

        hear("Hmm.")
        assertThat(assistant.answers).isEmpty()
        assertThat(controller.state.value.voiceConfirm).isNull()
        assertThat(transport.sent).isEmpty()
    }

    @Test
    fun `a tap on the sheet stops the reading`() = runConfirmTest {
        val controller = controller()
        assistant.pending.value = CALL
        assistant.pending.value = null
        assertThat(output.stops).isAtLeast(1)
        assertThat(controller.state.value.voiceConfirm).isNull()
    }

    @Test
    fun `Claude's reply does not time out while the user decides`() = runConfirmTest {
        val controller = controller()
        controller.sendText("Call Sara")
        assertThat(controller.state.value.awaitingReply).isTrue()
        assistant.pending.value = CALL
        advanceTimeBy(SessionController.REPLY_TIMEOUT_MS + 1)
        assertThat(controller.state.value.awaitingReply).isTrue()

        hear("Yes")
        // The clock starts again once answered.
        advanceTimeBy(SessionController.REPLY_TIMEOUT_MS - 1)
        assertThat(controller.state.value.awaitingReply).isTrue()
        advanceTimeBy(2)
        assertThat(controller.state.value.awaitingReply).isFalse()
    }

    @Test
    fun `nothing is read while disconnected`() = runConfirmTest {
        val controller = controller()
        transport.connection.value = ConnectionState.Idle
        assistant.pending.value = CALL
        assertThat(spoken()).isEmpty()
        assertThat(controller.state.value.voiceConfirm).isNull()
    }

    /** The assistant as the session sees it: answers are recorded and close the confirmation. */
    private class FakeAssistant : AssistantPort {
        override val pending = MutableStateFlow<Confirmation?>(null)
        val answers = mutableListOf<Pair<String, ConfirmAnswer>>()

        override fun answer(id: String, answer: ConfirmAnswer) {
            answers += id to answer
            if (pending.value?.id == id) pending.value = null
        }

        override fun setUiVisible(visible: Boolean) = Unit

        override val steps = emptyFlow<ActionStep>()

        override fun setSpeaking(speaking: Boolean) = Unit
    }

    private companion object {
        val CALL = Confirmation(
            id = "a1",
            origin = Confirmation.Origin.PHONE,
            kind = ConfirmKind.CALL,
            app = "Phone",
            action = "Call",
            fields = listOf(ConfirmField("To", "Sara Alaoui"), ConfirmField("Number", "+212600000000")),
            tool = Assistant.CALL,
            expiresAtMs = 121_000,
        )
    }
}
