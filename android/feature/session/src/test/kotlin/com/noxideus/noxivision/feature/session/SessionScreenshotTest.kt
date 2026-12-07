package com.noxideus.noxivision.feature.session

import android.os.Looper
import com.noxideus.noxivision.core.model.ConfirmField
import com.noxideus.noxivision.core.model.ConfirmKind
import com.noxideus.noxivision.core.model.Confirmation
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.noxideus.noxivision.core.model.BuiltInModes
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.Role
import com.noxideus.noxivision.core.model.TranscriptEntry
import com.noxideus.noxivision.core.model.TurnState
import com.noxideus.noxivision.core.ui.theme.NoxiVisionTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * The session screen drawn on the JVM, for looking at (android/design/README.md): run with
 * `./gradlew :feature:session:testDebugUnitTest -Pscreenshots --tests '*ScreenshotTest*'`; the
 * pictures land in feature/session/build/outputs/roborazzi. Excluded from the usual test run.
 * A painted desk stands in for the camera, bright where the caption sits.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class SessionScreenshotTest {

    private val connected = SessionUiState(
        connection = ConnectionState.Connected,
        turn = TurnState.READY,
        configured = true,
        host = "192.168.1.20",
        mainButton = MainButton.TALK,
        showCameraPreview = true,
        modes = BuiltInModes.all,
        activeMode = BuiltInModes.General,
    )

    private val question = TranscriptEntry("android-1", Role.USER, "What is the model number on this unit?", 0, withImage = true)
    private val answer = TranscriptEntry(
        "vc1",
        Role.ASSISTANT,
        "That is a Carrier Infinity 24ANB1 heat pump. The model number is on the silver label at the lower right: " +
            "24ANB136A003, a 3-ton unit from 2019. The filter slot is behind the panel above it.",
        0,
        toolNames = listOf("WebSearch"),
    )

    @Test
    fun welcome() = shoot("session_welcome") { SessionContent(SessionUiState(), "", NoActions) }

    @Test
    fun ready() = shoot("session_ready", camera = true) { SessionContent(connected, "", NoActions) }

    @Test
    fun listening() = shoot("session_listening", camera = true) {
        SessionContent(
            connected.copy(turn = TurnState.LISTENING, mainButton = MainButton.LISTENING, liveTranscript = "What is the model number on"),
            "",
            NoActions,
        )
    }

    @Test
    fun thinking() = shoot("session_thinking", camera = true) {
        SessionContent(
            connected.copy(turn = TurnState.THINKING, mainButton = MainButton.CANCEL, awaitingReply = true, transcript = listOf(question)),
            "",
            NoActions,
        )
    }

    @Test
    fun answer() = shoot("session_answer", camera = true) {
        SessionContent(connected.copy(transcript = listOf(question, answer)), "", NoActions)
    }

    @Test
    fun reconnecting() = shoot("session_reconnecting", camera = true) {
        SessionContent(
            connected.copy(
                connection = ConnectionState.Reconnecting(attempt = 2, delayMs = 4_000, cause = ConnectionFailure.Dropped),
                turn = TurnState.DISCONNECTED,
                mainButton = MainButton.RETRY,
                banner = SessionBanner.NotSent,
                transcript = listOf(question, answer),
            ),
            "",
            NoActions,
        )
    }

    @Test
    fun wake() = shoot("session_wake", camera = false) {
        SessionContent(connected.copy(showCameraPreview = false, wakeHint = WakeHint.LISTENING), "", NoActions)
    }

    @Test
    fun conversation() = shoot("session_conversation", camera = true) {
        SessionContent(connected.copy(transcript = listOf(question, answer)), "", NoActions)
        ConversationSheet(
            entries = listOf(question, answer),
            draft = "",
            onDraftChange = {},
            sendEnabled = true,
            onSend = {},
            onNewConversation = {},
            focusInput = false,
            onDismiss = {},
        )
    }

    @Test
    fun confirmEmail() = shoot("session_confirm_email", camera = true) {
        SessionContent(connected.copy(transcript = listOf(question, answer)), "", NoActions)
        ConfirmSheet(
            confirmation = Confirmation(
                id = "r1",
                origin = Confirmation.Origin.PROMPT,
                kind = ConfirmKind.EMAIL,
                app = "Gmail",
                action = "Send message",
                fields = listOf(
                    ConfirmField("To", "sara@example.com"),
                    ConfirmField("Subject", "Dinner on Friday"),
                    ConfirmField("Body", "Hi Sara, are we still on for dinner at 8 on Friday? I can book the table."),
                ),
                tool = "mcp__claude_ai_Gmail__send_message",
                expiresAtMs = 0,
            ),
            listening = true,
            onAnswer = {},
        )
    }

    @Test
    fun confirmText() = shoot("session_confirm_text", camera = true) {
        SessionContent(connected, "", NoActions)
        ConfirmSheet(
            confirmation = Confirmation(
                id = "a1",
                origin = Confirmation.Origin.PHONE,
                kind = ConfirmKind.TEXT,
                app = "Text message",
                action = "Send text",
                fields = listOf(ConfirmField("To", "Sara Alaoui"), ConfirmField("Number", "+212 600 000000"), ConfirmField("Message", "Running ten minutes late.")),
                tool = "send_text",
                expiresAtMs = 0,
            ),
            listening = false,
            onAnswer = {},
        )
    }

    private fun shoot(name: String, camera: Boolean = false, content: @Composable () -> Unit) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        // Robolectric's default theme has an action bar; the app has none.
        activity.actionBar?.hide()
        activity.setContent {
            // As MainActivity draws it: the theme, then a Surface on the background colour.
            NoxiVisionTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize()) {
                        if (camera) PaintedDesk()
                        content()
                    }
                }
            }
        }
        // Long enough for a sheet to rise and the wheel to centre its mode.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }

    private companion object {
        val NoActions = SessionActions(
            onOpenSettings = {}, onConnect = {}, onRetryNow = {}, onDismissBanner = {}, onDraftChange = {}, onSend = {},
            onCancelReply = {}, onReset = {}, onRequestCamera = {}, onMicTap = {}, onHoldStart = {}, onHoldEnd = {},
            onSelectMode = {}, onQuickAction = {}, onSendCode = {}, onCodeCopied = {}, onDismissCode = {},
            onToggleSource = {}, onRetrySource = {}, onOpenGlassesUpdate = {},
        )
    }
}

/** A wall with a bright window, a desk, a laptop and a white mug: light and dark behind the controls. */
@Composable
private fun PaintedDesk() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF9AA4AD), Color(0xFF6C747B), Color(0xFF4A4540))))
        drawRect(Color(0xFFE6ECF0), topLeft = Offset(size.width * 0.52f, size.height * 0.06f), size = Size(size.width * 0.4f, size.height * 0.24f))
        drawRect(Color(0xFF7A6349), topLeft = Offset(0f, size.height * 0.56f), size = Size(size.width, size.height * 0.44f))
        drawRect(Color(0xFFC4C9CE), topLeft = Offset(size.width * 0.16f, size.height * 0.42f), size = Size(size.width * 0.52f, size.height * 0.17f))
        drawRect(Color(0xFFDADDE0), topLeft = Offset(size.width * 0.08f, size.height * 0.59f), size = Size(size.width * 0.68f, size.height * 0.03f))
        drawCircle(Color.White, radius = size.width * 0.075f, center = Offset(size.width * 0.84f, size.height * 0.64f))
        drawRect(Color(0xFFF2EEE6), topLeft = Offset(size.width * 0.1f, size.height * 0.74f), size = Size(size.width * 0.5f, size.height * 0.12f))
    }
}
