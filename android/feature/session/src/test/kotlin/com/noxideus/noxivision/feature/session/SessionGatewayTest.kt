package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.Role
import com.noxideus.noxivision.core.model.SpeechItem
import com.noxideus.noxivision.core.model.TurnState
import com.noxideus.noxivision.core.model.UnreachableReason
import com.noxideus.noxivision.core.network.RequestFailure
import com.noxideus.noxivision.core.network.ServerEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** Phase 7: Gateway replies and failures (PARITY B8, K3, K5). */
@OptIn(ExperimentalCoroutinesApi::class)
class SessionGatewayTest {

    private val transport = FakeTransport()
    private val clock = FakeClock(now = 1_000)
    private val output = FakeSpeechOutput()

    private fun TestScope.connectedController(): SessionController {
        val controller = SessionController(
            transport, FakeSettingsRepository(CONFIGURED), FakeModesRepository(), FakePermissionChecker(), PermissionCoordinator(),
            FakeNetworkMonitor(), FakeBackgroundSession(), FakeFrameSource(), FakeFrameSource(FrameSourceType.GLASSES), FakeGlassesManager(),
            FakeCodeReader(), FakeSpeechToText(), output, FakeAudioRouter(), FakeWakeWordListener(), FakeEarcons(), FakeLocationSource(), FakeNavigator(), clock, backgroundScope, AssistantPort.None,
        )
        transport.connection.value = ConnectionState.Connected
        return controller
    }

    private fun runGatewayTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    private fun SessionController.userEntry() = state.value.transcript.single { it.role == Role.USER }

    @Test
    fun `a gateway reply shows its tools as badges and is read by the phone`() = runGatewayTest {
        val controller = connectedController()
        controller.sendText("send this to Slack")

        transport.events.emit(ServerEvent.Reply("gw-android-1000-1", "Sent.", audioUrl = null, toolNames = listOf("slack_send", "a", "b")))

        val reply = controller.state.value.transcript.last()
        assertThat(reply.role).isEqualTo(Role.ASSISTANT)
        assertThat(reply.toolNames).containsExactly("slack_send", "a", "b").inOrder()
        assertThat(controller.state.value.awaitingReply).isFalse()
        // No audio_url: local TTS (ElevenLabs when a key is set, else the system voice).
        assertThat(output.queued).containsExactly(SpeechItem.Text("Sent."))
    }

    @Test
    fun `a rate limit marks the message not sent and blocks sending until the wait is over`() = runGatewayTest {
        val controller = connectedController()
        controller.sendText("one")
        val id = controller.userEntry().id

        transport.events.emit(ServerEvent.RequestFailed(id, RequestFailure.RateLimited(retryAfterSeconds = 20)))

        val state = controller.state.value
        assertThat(state.banner).isEqualTo(SessionBanner.RateLimited(untilMs = 21_000))
        assertThat(state.awaitingReply).isFalse()
        assertThat(state.turn).isEqualTo(TurnState.READY)
        assertThat(controller.userEntry().notSent).isTrue()

        assertThat(controller.sendText("two")).isEqualTo(SendOutcome.RATE_LIMITED)
        assertThat(transport.sent).hasSize(1)

        clock.now = 21_000
        advanceTimeBy(20_001)
        assertThat(controller.state.value.banner).isNull()
        assertThat(controller.sendText("two")).isEqualTo(SendOutcome.SENT)
        assertThat(transport.sent).hasSize(2)
    }

    @Test
    fun `a server error shows the gateway's text and keeps the message as sent`() = runGatewayTest {
        val controller = connectedController()
        controller.sendText("hi")
        val id = controller.userEntry().id

        transport.events.emit(ServerEvent.RequestFailed(id, RequestFailure.ServerError(500, "MCP server slack crashed")))

        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.GatewayError(500, "MCP server slack crashed"))
        assertThat(controller.state.value.awaitingReply).isFalse()
        assertThat(controller.userEntry().notSent).isFalse()
    }

    @Test
    fun `an unreadable answer, a timeout and an unreachable gateway each say so`() = runGatewayTest {
        val controller = connectedController()

        controller.sendText("a")
        transport.events.emit(ServerEvent.RequestFailed(controller.state.value.transcript.last().id, RequestFailure.InvalidResponse))
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.GatewayError(code = null, message = null))

        controller.sendText("b")
        transport.events.emit(ServerEvent.RequestFailed(controller.state.value.transcript.last().id, RequestFailure.Timeout))
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.ReplyTimeout)
        assertThat(controller.state.value.transcript.last().notSent).isFalse()

        controller.sendText("c")
        transport.events.emit(
            ServerEvent.RequestFailed(controller.state.value.transcript.last().id, RequestFailure.Unreachable(UnreachableReason.REFUSED)),
        )
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.GatewayUnreachable)
        assertThat(controller.state.value.transcript.last().notSent).isTrue()
        assertThat(controller.state.value.awaitingReply).isFalse()
    }

    @Test
    fun `a failure of an older message does not end the wait for the newer one`() = runGatewayTest {
        val controller = connectedController()
        controller.sendText("first")
        val first = controller.state.value.transcript.last().id
        controller.cancelAwaitingReply()
        controller.sendText("second")

        transport.events.emit(ServerEvent.RequestFailed(first, RequestFailure.ServerError(500, null)))

        assertThat(controller.state.value.awaitingReply).isTrue()
        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.GatewayError(500, null))
    }

    @Test
    fun `a rejected key on a message shows the key banner`() = runGatewayTest {
        val controller = connectedController()
        controller.sendText("hi")

        transport.events.emit(ServerEvent.RequestFailed(controller.userEntry().id, RequestFailure.KeyRejected))
        transport.connection.value = ConnectionState.KeyRejected

        assertThat(controller.state.value.banner).isEqualTo(SessionBanner.GatewayKeyRejected)
        assertThat(controller.userEntry().notSent).isTrue()
    }

    @Test
    fun `reset forgets the gateway conversation`() = runGatewayTest {
        val controller = connectedController()
        controller.reset()
        assertThat(transport.conversationResets).isEqualTo(1)
    }
}
