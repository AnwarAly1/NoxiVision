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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.noxideus.noxivision.core.model.BuiltInModes
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.Role
import com.noxideus.noxivision.core.model.TranscriptEntry
import com.noxideus.noxivision.core.model.TurnState
import com.noxideus.noxivision.core.ui.theme.NoxiVisionTheme
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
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
 * A painted heat pump stands in for the camera, bright where the caption sits.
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
                fields = listOf(ConfirmField("To", "Sara Martin"), ConfirmField("Number", "+1 555 010 0123"), ConfirmField("Message", "Running ten minutes late.")),
                tool = "send_text",
                expiresAtMs = 0,
            ),
            listening = false,
            onAnswer = {},
        )
    }

    /** "Call Sara": the phone line or WhatsApp, both offered. */
    @Test
    fun confirmCall() = shoot("session_confirm_call", camera = true) {
        SessionContent(connected, "", NoActions)
        ConfirmSheet(
            confirmation = Confirmation(
                id = "a2",
                origin = Confirmation.Origin.PHONE,
                kind = ConfirmKind.CALL,
                app = "Phone",
                action = "Call",
                fields = listOf(ConfirmField("To", "Sara Martin"), ConfirmField("Number", "+1 555 010 0123")),
                tool = "call",
                expiresAtMs = 0,
                alternate = "WhatsApp",
            ),
            listening = true,
            onAnswer = {},
        )
    }

    /** The glasses as the camera, and a photo taken with them. */
    @Test
    fun glassesPhoto() = shoot("session_glasses_photo", camera = true) {
        val asked = TranscriptEntry("android-2", Role.USER, "Take a picture of this and save it to my gallery.", 0, withImage = true)
        val done = TranscriptEntry(
            "vc2",
            Role.ASSISTANT,
            "Done, sir. I took it with your glasses: it is in your gallery, under Noxi Vision.",
            0,
            toolNames = listOf("take_photo"),
        )
        SessionContent(
            connected.copy(source = FrameSourceType.GLASSES, showCameraPreview = false, transcript = listOf(asked, done)),
            "",
            NoActions,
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
                        if (camera) PaintedHeatPump()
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

/**
 * An outdoor heat pump against a wall, its silver label at the lower right: what the sample
 * conversation asks about. Light behind the status, bright where the caption sits.
 */
@Composable
private fun PaintedHeatPump() {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        // The wall, warm siding lit from the upper left.
        drawRect(Brush.verticalGradient(listOf(Color(0xFFC7BFB1), Color(0xFFA39B8E), Color(0xFF7D766B)), endY = h * 0.64f))
        var y = h * 0.02f
        while (y < h * 0.62f) {
            drawLine(Color(0x22000000), Offset(0f, y), Offset(w, y), strokeWidth = w * 0.004f)
            drawLine(Color(0x18FFFFFF), Offset(0f, y + w * 0.006f), Offset(w, y + w * 0.006f), strokeWidth = w * 0.003f)
            y += h * 0.034f
        }
        drawRect(Brush.radialGradient(listOf(Color(0x55FFF6E5), Color.Transparent), center = Offset(w * 0.15f, h * 0.05f), radius = w * 1.1f))
        // The concrete pad and the ground.
        drawRect(Brush.verticalGradient(listOf(Color(0xFF8F8A80), Color(0xFF5C5750)), startY = h * 0.62f), topLeft = Offset(0f, h * 0.62f), size = Size(w, h * 0.38f))
        drawRoundRect(
            Brush.verticalGradient(listOf(Color(0xFFD3CFC6), Color(0xFFA9A59C)), startY = h * 0.6f, endY = h * 0.66f),
            topLeft = Offset(w * 0.06f, h * 0.6f), size = Size(w * 0.88f, h * 0.06f), cornerRadius = CornerRadius(w * 0.01f),
        )
        drawOval(Color(0x55000000), topLeft = Offset(w * 0.1f, h * 0.595f), size = Size(w * 0.8f, h * 0.03f))
        // The unit.
        val left = w * 0.12f
        val top = h * 0.17f
        val unitW = w * 0.76f
        val unitH = h * 0.44f
        drawRoundRect(
            Brush.linearGradient(listOf(Color(0xFFF1F0EC), Color(0xFFCFCDC6), Color(0xFFB4B1AA)), start = Offset(left, top), end = Offset(left + unitW, top + unitH)),
            topLeft = Offset(left, top), size = Size(unitW, unitH), cornerRadius = CornerRadius(w * 0.02f),
        )
        drawRoundRect(Color(0xFF8A8780), topLeft = Offset(left, top), size = Size(unitW, unitH), cornerRadius = CornerRadius(w * 0.02f), style = Stroke(w * 0.004f))
        drawRoundRect(
            Brush.verticalGradient(listOf(Color(0xFF55585C), Color(0xFF3C3F43)), startY = top, endY = top + h * 0.025f),
            topLeft = Offset(left, top), size = Size(unitW, h * 0.025f), cornerRadius = CornerRadius(w * 0.02f),
        )
        // The fan grille.
        val fan = Offset(w * 0.5f, h * 0.345f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF3A3E42), Color(0xFF1E2124)), center = fan, radius = w * 0.29f), radius = w * 0.29f, center = fan)
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0 + 8.0)
            drawLine(Color(0xFF4C5054), fan, Offset(fan.x + (w * 0.28f * cos(a)).toFloat(), fan.y + (w * 0.28f * sin(a)).toFloat()), strokeWidth = w * 0.03f)
        }
        listOf(0.285f, 0.245f, 0.205f, 0.165f, 0.125f, 0.085f).forEach { r ->
            drawCircle(Color(0xFFA7AAAE), radius = w * r, center = fan, style = Stroke(w * 0.006f))
        }
        drawCircle(Color(0xFF6E7276), radius = w * 0.045f, center = fan)
        drawCircle(Color(0xFF8E9296), radius = w * 0.02f, center = fan)
        // Louvres at the lower left.
        for (i in 0 until 6) {
            val ly = h * (0.515f + i * 0.013f)
            drawLine(Color(0xFF8E8B84), Offset(w * 0.17f, ly), Offset(w * 0.6f, ly), strokeWidth = w * 0.007f)
            drawLine(Color(0x66FFFFFF), Offset(w * 0.17f, ly + w * 0.006f), Offset(w * 0.6f, ly + w * 0.006f), strokeWidth = w * 0.003f)
        }
        // The silver label: a header, lines of print, a barcode.
        val lx = w * 0.655f
        val ly = h * 0.5f
        val lw = w * 0.18f
        val lh = h * 0.088f
        drawRoundRect(
            Brush.linearGradient(listOf(Color(0xFFF7F8F9), Color(0xFFC4C8CC), Color(0xFFEDEFF1)), start = Offset(lx, ly), end = Offset(lx + lw, ly + lh)),
            topLeft = Offset(lx, ly), size = Size(lw, lh), cornerRadius = CornerRadius(w * 0.006f),
        )
        drawRect(Color(0xFF2F3337), topLeft = Offset(lx, ly), size = Size(lw, lh * 0.16f))
        listOf(0.8f, 0.55f, 0.7f, 0.45f, 0.62f).forEachIndexed { i, f ->
            drawRect(Color(0xFF5A5F64), topLeft = Offset(lx + lw * 0.08f, ly + lh * (0.25f + i * 0.1f)), size = Size(lw * 0.84f * f, lh * 0.04f))
        }
        var bx = lx + lw * 0.08f
        var k = 0
        while (bx < lx + lw * 0.9f) {
            val bw = lw * (if (k % 3 == 0) 0.025f else 0.012f)
            drawRect(Color(0xFF2B2F33), topLeft = Offset(bx, ly + lh * 0.76f), size = Size(bw, lh * 0.16f))
            bx += bw + lw * 0.018f
            k++
        }
        // A soft vignette, as a phone camera has.
        drawRect(Brush.radialGradient(listOf(Color.Transparent, Color(0x55000000)), center = Offset(w * 0.5f, h * 0.42f), radius = h * 0.75f))
    }
}
