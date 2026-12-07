package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.AppLauncher
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.AppSettings
import com.noxideus.noxivision.core.model.AssistantSettings
import com.noxideus.noxivision.core.model.CameraCapture
import com.noxideus.noxivision.core.model.ConfirmAlerts
import com.noxideus.noxivision.core.model.ConfirmAnswer
import com.noxideus.noxivision.core.model.ConfirmField
import com.noxideus.noxivision.core.model.ConfirmKind
import com.noxideus.noxivision.core.model.ConfirmPrompt
import com.noxideus.noxivision.core.model.Confirmation
import com.noxideus.noxivision.core.model.ConnectionFailure
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.Contact
import com.noxideus.noxivision.core.model.ContactPhone
import com.noxideus.noxivision.core.model.InstalledApp
import com.noxideus.noxivision.core.model.MediaCommand
import com.noxideus.noxivision.core.model.MessageFeed
import com.noxideus.noxivision.core.model.MessagingApps
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.PhoneActions
import com.noxideus.noxivision.core.model.PhoneMessage
import com.noxideus.noxivision.core.model.PhoneProfile
import com.noxideus.noxivision.core.model.ScreenControl
import com.noxideus.noxivision.core.model.ScreenElement
import com.noxideus.noxivision.core.model.ScreenGesture
import com.noxideus.noxivision.core.model.ScreenReading
import com.noxideus.noxivision.core.network.ServerEvent
import com.noxideus.noxivision.core.network.health.ServerKind
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

class AssistantControllerTest {

    private val transport = FakeTransport().apply {
        connection.value = ConnectionState.Connected
        serverKind.value = ServerKind.Channel(1, false, authRequired = true, features = setOf("confirm", "actions", "notices", "devices"))
    }
    private val settings = FakeSettingsRepository(AppSettings())
    private val permissions = FakePermissionChecker()
    private val requester = PermissionCoordinator()
    private val phone = FakePhone()
    private val messages = FakeMessages()
    private val alerts = FakeAlerts()
    private val clock = FakeClock()
    private val apps = FakeApps()
    private val screen = FakeScreen()
    private val capture = FakeCapture()

    private fun TestScope.controller() =
        AssistantController(transport, settings, permissions, requester, phone, messages, alerts, clock, backgroundScope, apps, screen, capture)

    private fun runAssistantTest(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    private fun prompt(id: String, tool: String, vararg fields: Pair<String, String>) = ServerEvent.ConfirmRequest(
        ConfirmPrompt(
            id = id,
            tool = tool,
            app = tool.substringAfter("mcp__claude_ai_").substringBefore("__").replace('_', ' '),
            action = tool.substringAfterLast("__").replace('_', ' ').replaceFirstChar(Char::uppercase),
            description = null,
            fields = fields.map { ConfirmField(it.first, it.second) },
            timeoutMs = 120_000,
        ),
    )

    // ── Claude Code's permission prompts ───────────────────────────────────────────────────────

    @Test
    fun `a prompt waits for the user, then goes back to the server`() = runAssistantTest {
        val assistant = controller()
        transport.events.emit(prompt("r1", SEND_EMAIL, "To" to "sara@example.com"))
        val pending = assistant.pending.value!!
        assertThat(pending.id).isEqualTo("r1")
        assertThat(pending.kind).isEqualTo(ConfirmKind.EMAIL)
        assertThat(pending.offerAlways).isFalse()
        // The app is away: a notification shows it.
        assertThat(alerts.shown).containsExactly("r1")

        assistant.answer("r1", ConfirmAnswer.ALLOW)

        assertThat(transport.assistantFrames).containsExactly("confirm r1 allow")
        assertThat(assistant.pending.value).isNull()
        assertThat(alerts.cancelled).contains("r1")
    }

    @Test
    fun `prompts queue, a second answer to the same prompt does nothing, and a repeat is shown once`() = runAssistantTest {
        val assistant = controller()
        assistant.setUiVisible(true)
        transport.events.emit(prompt("r1", SEND_EMAIL))
        transport.events.emit(prompt("r2", CREATE_EVENT))
        transport.events.emit(prompt("r1", SEND_EMAIL))
        assertThat(alerts.shown).isEmpty()

        assistant.answer("r1", ConfirmAnswer.DENY)
        assistant.answer("r1", ConfirmAnswer.ALLOW)
        assertThat(assistant.pending.value?.id).isEqualTo("r2")
        assistant.answer("r2", ConfirmAnswer.ALLOW)

        assertThat(transport.assistantFrames).containsExactly("confirm r1 deny", "confirm r2 allow").inOrder()
        assertThat(assistant.pending.value).isNull()
    }

    @Test
    fun `always allow keeps a reading tool allowed, and only a reading one`() = runAssistantTest {
        val assistant = controller()
        transport.events.emit(prompt("r1", SEARCH_EMAIL))
        assertThat(assistant.pending.value!!.offerAlways).isTrue()
        assistant.answer("r1", ConfirmAnswer.ALWAYS)
        assertThat(settings.state.value.assistant.alwaysAllowed).containsExactly(SEARCH_EMAIL)

        transport.events.emit(prompt("r2", SEARCH_EMAIL))
        assertThat(assistant.pending.value).isNull()

        // "Always" said aloud to a tool that sends is a yes, once.
        transport.events.emit(prompt("r3", SEND_EMAIL))
        assistant.answer("r3", ConfirmAnswer.ALWAYS)
        assertThat(settings.state.value.assistant.alwaysAllowed).containsExactly(SEARCH_EMAIL)
        assertThat(transport.assistantFrames).containsExactly("confirm r1 allow", "confirm r2 allow", "confirm r3 allow").inOrder()
    }

    @Test
    fun `a tool that sends is asked even if the settings say always`() = runAssistantTest {
        settings.state.value = AppSettings(assistant = AssistantSettings(alwaysAllowed = setOf(SEND_EMAIL)))
        val assistant = controller()
        transport.events.emit(prompt("r1", SEND_EMAIL))
        assertThat(assistant.pending.value?.id).isEqualTo("r1")
        assertThat(transport.assistantFrames).isEmpty()
    }

    @Test
    fun `a prompt the server closed, or a lost connection, takes the sheet away`() = runAssistantTest {
        val assistant = controller()
        transport.events.emit(prompt("r1", SEND_EMAIL))
        transport.events.emit(ServerEvent.ConfirmClosed("r1"))
        assertThat(assistant.pending.value).isNull()
        assertThat(alerts.cancelled).contains("r1")

        transport.events.emit(prompt("r2", SEND_EMAIL))
        transport.connection.value = ConnectionState.Reconnecting(1, 1_000, ConnectionFailure.HandshakeTimeout)
        assertThat(assistant.pending.value).isNull()
        // Nothing is answered: the server asks again on the next connection.
        assertThat(transport.assistantFrames).isEmpty()
    }

    @Test
    fun `the notification shows only while the app is away`() = runAssistantTest {
        val assistant = controller()
        assistant.setUiVisible(true)
        transport.events.emit(prompt("r1", SEND_EMAIL))
        assertThat(alerts.shown).isEmpty()
        assistant.setUiVisible(false)
        assertThat(alerts.shown).containsExactly("r1")
        assistant.setUiVisible(true)
        assertThat(alerts.cancelled).containsExactly("r1")
    }

    // ── The phone's tools ──────────────────────────────────────────────────────────────────────

    @Test
    fun `a call to a contact is confirmed first`() = runAssistantTest {
        val assistant = controller()
        phone.contacts = listOf(SARA)
        transport.events.emit(ServerEvent.ActionRequest("a1", "call", mapOf("to" to "Sara")))

        val pending = assistant.pending.value!!
        assertThat(pending.origin).isEqualTo(Confirmation.Origin.PHONE)
        assertThat(pending.kind).isEqualTo(ConfirmKind.CALL)
        assertThat(pending.fields).containsExactly(ConfirmField("To", "Sara Alaoui"), ConfirmField("Number", "+212 600 000000")).inOrder()
        assertThat(phone.calls).isEmpty()

        assistant.answer("a1", ConfirmAnswer.ALLOW)
        runCurrent()

        assertThat(phone.calls).containsExactly("+212 600 000000")
        assertThat(transport.assistantFrames).containsExactly("result a1 ok: Calling.")
    }

    @Test
    fun `a text the user turns down is not sent`() = runAssistantTest {
        val assistant = controller()
        transport.events.emit(ServerEvent.ActionRequest("a1", "send_text", mapOf("to" to "+212 600-000 000", "message" to "Running late")))
        assertThat(assistant.pending.value!!.fields)
            .containsExactly(ConfirmField("To", "+212600000000"), ConfirmField("Message", "Running late")).inOrder()

        assistant.answer("a1", ConfirmAnswer.DENY)
        runCurrent()

        assertThat(phone.texts).isEmpty()
        assertThat(transport.assistantFrames).containsExactly("result a1 failed: declined: the user said no")
    }

    @Test
    fun `no answer in two minutes is a no`() = runAssistantTest {
        val assistant = controller()
        transport.events.emit(ServerEvent.ActionRequest("a1", "call", mapOf("to" to "0600000000")))
        assertThat(assistant.pending.value).isNotNull()
        advanceTimeBy(120_001)
        runCurrent()
        assertThat(assistant.pending.value).isNull()
        assertThat(phone.calls).isEmpty()
        assertThat(transport.assistantFrames).containsExactly("result a1 failed: declined: the user said no")
    }

    @Test
    fun `several matching contacts go back to Claude to ask which`() = runAssistantTest {
        val assistant = controller()
        phone.contacts = listOf(SARA, SARA.copy(name = "Sara Bennani", phones = listOf(ContactPhone("+212 611 111111", "mobile"))))
        transport.events.emit(ServerEvent.ActionRequest("a1", "call", mapOf("to" to "Sara")))
        assertThat(assistant.pending.value).isNull()
        assertThat(transport.assistantFrames.single()).startsWith("result a1 failed: Several contacts match \"Sara\":")

        // The exact name settles it.
        transport.events.emit(ServerEvent.ActionRequest("a2", "call", mapOf("to" to "sara bennani")))
        assertThat(assistant.pending.value!!.recipient).isEqualTo("Sara Bennani")
    }

    @Test
    fun `without the permission and away from the app, Claude is told to ask the user`() = runAssistantTest {
        controller()
        permissions.callGranted = false
        transport.events.emit(ServerEvent.ActionRequest("a1", "call", mapOf("to" to "0600000000")))
        assertThat(requester.pending.value).isNull()
        assertThat(transport.assistantFrames.single()).startsWith("result a1 failed: Noxi Vision has no permission for phone calls")
    }

    @Test
    fun `on screen, the permission is asked at that moment`() = runAssistantTest {
        val assistant = controller()
        assistant.setUiVisible(true)
        permissions.contactsGranted = false
        transport.events.emit(ServerEvent.ActionRequest("a1", "find_contact", mapOf("query" to "Sara")))
        assertThat(requester.pending.value).isEqualTo(AppPermission.CONTACTS)
        phone.contacts = listOf(SARA)
        requester.onResult(AppPermission.CONTACTS, PermissionResult.GRANTED)
        runCurrent()
        assertThat(transport.assistantFrames).containsExactly("result a1 ok: ${SARA.line()}")
    }

    @Test
    fun `media keys, reminders and bad requests`() = runAssistantTest {
        controller()
        transport.events.emit(ServerEvent.ActionRequest("a1", "media", mapOf("command" to "pause")))
        transport.events.emit(ServerEvent.ActionRequest("a2", "set_reminder", mapOf("text" to "Tea", "in_minutes" to "20")))
        transport.events.emit(ServerEvent.ActionRequest("a3", "media", mapOf("command" to "louder")))
        assertThat(phone.media).containsExactly(MediaCommand.PAUSE)
        assertThat(phone.reminders).containsExactly(clock.now + 20 * 60_000L to "Tea")
        assertThat(transport.assistantFrames[0]).isEqualTo("result a1 ok: Paused.")
        // "today" or "tomorrow": the phone's own time zone.
        assertThat(transport.assistantFrames[1]).startsWith("result a2 ok: Reminder set for ")
        assertThat(transport.assistantFrames[1]).endsWith(": Tea.")
        assertThat(transport.assistantFrames[2]).startsWith("result a3 failed: ")
    }

    @Test
    fun `someone on WhatsApp is offered both ways, and the other way calls there`() = runAssistantTest {
        val assistant = controller()
        phone.contacts = listOf(SARA_ON_WHATSAPP)
        transport.events.emit(ServerEvent.ActionRequest("a1", "call", mapOf("to" to "Sara")))
        val pending = assistant.pending.value!!
        assertThat(pending.alternate).isEqualTo("WhatsApp")
        assertThat(pending.app).isEqualTo("Phone")

        assistant.answer("a1", ConfirmAnswer.ALTERNATE)
        runCurrent()

        assertThat(phone.calls).isEmpty()
        assertThat(phone.whatsAppCalls).containsExactly("Sara Alaoui")
        assertThat(transport.assistantFrames).containsExactly("result a1 ok: Calling on WhatsApp.")
    }

    @Test
    fun `a call said to go by WhatsApp asks once, without the other way`() = runAssistantTest {
        val assistant = controller()
        phone.contacts = listOf(SARA_ON_WHATSAPP)
        transport.events.emit(ServerEvent.ActionRequest("a1", "call", mapOf("to" to "Sara Alaoui", "via" to "whatsapp")))
        val pending = assistant.pending.value!!
        assertThat(pending.alternate).isNull()
        assertThat(pending.app).isEqualTo("WhatsApp")
        assistant.answer("a1", ConfirmAnswer.ALLOW)
        runCurrent()
        assertThat(phone.whatsAppCalls).containsExactly("Sara Alaoui")

        // Someone WhatsApp does not know: Claude is told, nothing is asked.
        phone.contacts = listOf(SARA)
        transport.events.emit(ServerEvent.ActionRequest("a2", "call", mapOf("to" to "Sara", "via" to "whatsapp")))
        assertThat(assistant.pending.value).isNull()
        assertThat(transport.assistantFrames.last()).isEqualTo("result a2 failed: Sara Alaoui is not on WhatsApp in the phone's contacts; the phone's own line works.")
    }

    @Test
    fun `a number Claude passes is named when it is in the contacts`() = runAssistantTest {
        val assistant = controller()
        phone.contacts = listOf(SARA)
        transport.events.emit(ServerEvent.ActionRequest("a1", "call", mapOf("to" to "+212600000000")))
        assertThat(assistant.pending.value!!.recipient).isEqualTo("Sara Alaoui")
    }

    @Test
    fun `a WhatsApp message is checked with the user first, then written in the chat and sent`() = runAssistantTest {
        val assistant = controller()
        phone.contacts = listOf(SARA_ON_WHATSAPP)
        screen.enabled.value = true
        transport.events.emit(ServerEvent.ActionRequest("a1", "send_text", mapOf("to" to "Sara", "message" to "On my way", "via" to "whatsapp")))
        // Asked in Noxi Vision before WhatsApp opens.
        val pending = assistant.pending.value!!
        assertThat(pending.kind).isEqualTo(ConfirmKind.TEXT)
        assertThat(pending.app).isEqualTo("WhatsApp")
        assertThat(phone.whatsAppDrafts).isEmpty()

        assistant.answer("a1", ConfirmAnswer.ALLOW)
        assertThat(phone.whatsAppDrafts).containsExactly("+212 600 000000" to "On my way")
        assertThat(screen.sends).isEqualTo(0)
        advanceTimeBy(AssistantController.WHATSAPP_SHOWN_MS + 1)
        runCurrent()
        assertThat(screen.sends).isEqualTo(1)
        assertThat(transport.assistantFrames).containsExactly("result a1 ok: Sent on WhatsApp.")
    }

    @Test
    fun `a WhatsApp message the user declines never opens WhatsApp`() = runAssistantTest {
        val assistant = controller()
        phone.contacts = listOf(SARA_ON_WHATSAPP)
        screen.enabled.value = true
        transport.events.emit(ServerEvent.ActionRequest("a1", "send_text", mapOf("to" to "Sara", "message" to "Hi", "via" to "whatsapp")))
        assistant.answer("a1", ConfirmAnswer.DENY)

        assertThat(phone.whatsAppDrafts).isEmpty()
        assertThat(transport.assistantFrames.single()).isEqualTo("result a1 failed: declined: the user said no")
    }

    // ---------------------------------------------------------------------------------------
    // Handing over to another app
    // ---------------------------------------------------------------------------------------

    @Test
    fun `music waits until nothing is read aloud, then the session hears it handed over`() = runAssistantTest {
        val assistant = controller()
        val steps = mutableListOf<ActionStep>()
        backgroundScope.launch { assistant.steps.collect { steps += it } }
        assistant.setSpeaking(true)
        transport.events.emit(ServerEvent.ActionRequest("a1", "play_music", mapOf("query" to "pop")))
        assertThat(apps.played).isEmpty()
        assertThat(steps).containsExactly(ActionStep.STARTED)

        assistant.setSpeaking(false)
        assertThat(apps.played).hasSize(1)
        assertThat(steps).containsExactly(ActionStep.STARTED, ActionStep.HANDED_OVER).inOrder()
    }

    @Test
    fun `a tool that stays in Noxi Vision, or fails, hands nothing over`() = runAssistantTest {
        val assistant = controller()
        val steps = mutableListOf<ActionStep>()
        backgroundScope.launch { assistant.steps.collect { steps += it } }
        transport.events.emit(ServerEvent.ActionRequest("a1", "media", mapOf("command" to "pause")))
        transport.events.emit(ServerEvent.ActionRequest("a2", "find_contact", mapOf("query" to "Sara")))
        // Nobody by that name: the call fails before anything opens.
        transport.events.emit(ServerEvent.ActionRequest("a3", "call", mapOf("to" to "Nobody")))

        assertThat(steps).containsExactly(ActionStep.STARTED, ActionStep.STARTED, ActionStep.STARTED)
    }

    @Test
    fun `without screen control the WhatsApp message waits for the user's own tap`() = runAssistantTest {
        val assistant = controller()
        phone.contacts = listOf(SARA_ON_WHATSAPP)
        transport.events.emit(ServerEvent.ActionRequest("a1", "send_text", mapOf("to" to "Sara", "message" to "Hi", "via" to "whatsapp")))
        assertThat(assistant.pending.value).isNull()
        assertThat(phone.whatsAppDrafts).hasSize(1)
        assertThat(transport.assistantFrames.single()).startsWith("result a1 ok: WhatsApp is open on the chat with Sara Alaoui")
    }

    @Test
    fun `a text offered on WhatsApp too goes there when the user says so`() = runAssistantTest {
        val assistant = controller()
        phone.contacts = listOf(SARA_ON_WHATSAPP)
        screen.enabled.value = true
        transport.events.emit(ServerEvent.ActionRequest("a1", "send_text", mapOf("to" to "Sara", "message" to "Hi")))
        assertThat(assistant.pending.value!!.alternate).isEqualTo("WhatsApp")
        assistant.answer("a1", ConfirmAnswer.ALTERNATE)
        // Shown written for a moment, then sent: the user already said yes.
        advanceTimeBy(AssistantController.WHATSAPP_SHOWN_MS + 1)
        runCurrent()
        assertThat(phone.texts).isEmpty()
        assertThat(screen.sends).isEqualTo(1)
    }

    @Test
    fun `a press that sends is confirmed, other screen actions are not`() = runAssistantTest {
        val assistant = controller()
        screen.enabled.value = true
        transport.events.emit(ServerEvent.ActionRequest("a1", "read_screen", emptyMap()))
        assertThat(transport.assistantFrames.single()).isEqualTo("result a1 ok: App: WhatsApp\n[1] field \"Message\"\n[2] button \"Send\"")

        transport.events.emit(ServerEvent.ActionRequest("a2", "screen_action", mapOf("action" to "type", "element" to "1", "text" to "Hello")))
        assertThat(assistant.pending.value).isNull()
        assertThat(screen.acts).containsExactly(Triple(ScreenGesture.TYPE, 1, "Hello"))

        transport.events.emit(ServerEvent.ActionRequest("a3", "screen_action", mapOf("action" to "tap", "element" to "2")))
        val pending = assistant.pending.value!!
        assertThat(pending.kind).isEqualTo(ConfirmKind.SCREEN)
        assertThat(pending.fields).containsExactly(ConfirmField("Button", "Send"))
        assistant.answer("a3", ConfirmAnswer.DENY)
        runCurrent()
        assertThat(screen.acts).hasSize(1)
        assertThat(transport.assistantFrames.last()).isEqualTo("result a3 failed: declined: the user said no")
    }

    @Test
    fun `screen actions need screen control, and a fresh reading`() = runAssistantTest {
        controller()
        transport.events.emit(ServerEvent.ActionRequest("a1", "read_screen", emptyMap()))
        assertThat(transport.assistantFrames.last()).startsWith("result a1 failed: Noxi Vision's screen control is off")
        screen.enabled.value = true
        transport.events.emit(ServerEvent.ActionRequest("a2", "screen_action", mapOf("action" to "tap", "element" to "9")))
        assertThat(transport.assistantFrames.last()).isEqualTo("result a2 failed: No element 9 in the last reading: read the screen again.")
    }

    @Test
    fun `screen control turns off at once, for a bank`() = runAssistantTest {
        val assistant = controller()
        screen.enabled.value = true
        transport.events.emit(ServerEvent.ActionRequest("a1", "screen_control", mapOf("state" to "off")))
        assertThat(assistant.pending.value).isNull()
        assertThat(screen.turns).containsExactly(false)
        assertThat(screen.enabled.value).isFalse()
        assertThat(transport.assistantFrames.last()).startsWith("result a1 ok: Screen control is off")
    }

    @Test
    fun `screen control turns on again after the user's yes`() = runAssistantTest {
        val assistant = controller()
        screen.switchable = true
        transport.events.emit(ServerEvent.ActionRequest("a1", "screen_control", mapOf("state" to "on")))
        val pending = assistant.pending.value!!
        assertThat(pending.kind).isEqualTo(ConfirmKind.SCREEN)
        assertThat(pending.fields).containsExactly(ConfirmField("Screen control", "On"))
        assertThat(screen.turns).isEmpty()

        assistant.answer("a1", ConfirmAnswer.ALLOW)
        runCurrent()
        assertThat(screen.turns).containsExactly(true)
        assertThat(transport.assistantFrames.last()).isEqualTo("result a1 ok: Screen control is on.")
    }

    @Test
    fun `without the switch permission the user turns screen control on`() = runAssistantTest {
        val assistant = controller()
        transport.events.emit(ServerEvent.ActionRequest("a1", "screen_control", mapOf("state" to "on")))
        assertThat(assistant.pending.value).isNull()
        assertThat(screen.turns).isEmpty()
        assertThat(transport.assistantFrames.last()).contains("Quick Settings")
    }

    @Test
    fun `apps, music, photos and videos go to the phone`() = runAssistantTest {
        controller()
        transport.events.emit(ServerEvent.ActionRequest("a1", "open_app", mapOf("name" to "Gmail")))
        transport.events.emit(ServerEvent.ActionRequest("a2", "play_music", mapOf("query" to "Nancy Ajram", "app" to "Spotify")))
        transport.events.emit(ServerEvent.ActionRequest("a3", "take_photo", emptyMap()))
        transport.events.emit(ServerEvent.ActionRequest("a4", "record_video", mapOf("command" to "start", "seconds" to "30")))
        transport.events.emit(ServerEvent.ActionRequest("a5", "record_video", mapOf("command" to "stop")))
        assertThat(apps.opened).containsExactly("Gmail")
        assertThat(apps.played).containsExactly("Nancy Ajram" to "Spotify")
        assertThat(capture.done).containsExactly("photo", "start 30", "stop").inOrder()
    }

    // ── Memory and the phone's profile ─────────────────────────────────────────────────────────

    @Test
    fun `notes are remembered and forgotten in settings, and Claude sees the list`() = runAssistantTest {
        controller()
        transport.events.emit(ServerEvent.ActionRequest("a1", "remember", mapOf("note" to "Play music in YT Music ReVanced")))
        assertThat(settings.state.value.assistant.memory).containsExactly("Play music in YT Music ReVanced")
        assertThat(transport.assistantFrames.last()).isEqualTo("result a1 ok: Remembered.\nMemory now:\n- Play music in YT Music ReVanced")
        transport.events.emit(ServerEvent.ActionRequest("a2", "forget", mapOf("note" to "YT Music ReVanced")))
        assertThat(settings.state.value.assistant.memory).isEmpty()
        assertThat(transport.assistantFrames.last()).startsWith("result a2 ok: Forgotten: \"Play music in YT Music ReVanced\".")
    }

    @Test
    fun `Claude is told the phone, its apps and the notes, again when they change`() = runAssistantTest {
        controller()
        runCurrent()
        assertThat(transport.lastProfile).isEqualTo(PhoneProfile("Google Pixel 9, Android 17", apps.apps.value, emptyList()))
        settings.state.value = AppSettings(assistant = AssistantSettings(memory = listOf("Call my brother on WhatsApp")))
        runCurrent()
        assertThat(transport.lastProfile?.memory).containsExactly("Call my brother on WhatsApp")
        apps.apps.value = emptyList()
        runCurrent()
        assertThat(transport.lastProfile?.apps).isEmpty()
    }

    // ── Messages from other apps ───────────────────────────────────────────────────────────────

    @Test
    fun `replying to a message is confirmed, and goes through the notification`() = runAssistantTest {
        val assistant = controller()
        messages.connected.value = true
        messages.all += MESSAGE
        transport.events.emit(ServerEvent.ActionRequest("a1", "reply_message", mapOf("message_id" to "m1", "text" to "On my way")))
        val pending = assistant.pending.value!!
        assertThat(pending.kind).isEqualTo(ConfirmKind.REPLY)
        assertThat(pending.app).isEqualTo("WhatsApp")
        assertThat(pending.fields).containsExactly(ConfirmField("To", "Ali (in Family)"), ConfirmField("Message", "On my way")).inOrder()
        assistant.answer("a1", ConfirmAnswer.ALLOW)
        runCurrent()
        assertThat(messages.replies).containsExactly("m1" to "On my way")
        assertThat(transport.assistantFrames).containsExactly("result a1 ok: Replied.")
    }

    @Test
    fun `without notification access, Claude is told how to get it`() = runAssistantTest {
        controller()
        transport.events.emit(ServerEvent.ActionRequest("a1", "list_messages", emptyMap()))
        assertThat(transport.assistantFrames.single()).contains("cannot see the phone's notifications")
    }

    @Test
    fun `new messages go to Claude only as the user chose, once a minute per conversation`() = runAssistantTest {
        controller()
        messages.incoming.emit(MESSAGE)
        assertThat(transport.assistantFrames).isEmpty()

        settings.state.value = AppSettings(assistant = AssistantSettings(announceMessages = true))
        messages.incoming.emit(MESSAGE)
        messages.incoming.emit(MESSAGE.copy(id = "m2"))
        clock.now += AssistantController.NOTICE_COOLDOWN_MS
        messages.incoming.emit(MESSAGE.copy(id = "m3"))
        assertThat(transport.assistantFrames).containsExactly("notice m1", "notice m3").inOrder()

        settings.state.value = AppSettings(assistant = AssistantSettings(announceMessages = true, mutedApps = setOf("com.whatsapp")))
        clock.now += AssistantController.NOTICE_COOLDOWN_MS
        messages.incoming.emit(MESSAGE.copy(id = "m4"))
        assertThat(transport.assistantFrames).hasSize(2)
    }

    @Test
    fun `a server without notices gets none`() = runAssistantTest {
        controller()
        settings.state.value = AppSettings(assistant = AssistantSettings(announceMessages = true))
        transport.serverKind.value = ServerKind.Channel(1, false, authRequired = true)
        messages.incoming.emit(MESSAGE)
        assertThat(transport.assistantFrames).isEmpty()
    }

    private class FakePhone : PhoneActions {
        var contacts = emptyList<Contact>()
        val calls = mutableListOf<String>()
        val texts = mutableListOf<Pair<String, String>>()
        val reminders = mutableListOf<Pair<Long, String>>()
        val media = mutableListOf<MediaCommand>()

        val whatsAppCalls = mutableListOf<String>()
        val whatsAppDrafts = mutableListOf<Pair<String, String>>()

        override suspend fun findContacts(query: String, limit: Int) = contacts.filter { it.name.contains(query, ignoreCase = true) }.take(limit)

        override suspend fun contactForNumber(number: String) = contacts.firstOrNull { contact ->
            contact.phones.any { it.number.filter(Char::isDigit) == number.filter(Char::isDigit) }
        }

        override suspend fun callOnWhatsApp(contact: Contact, appVisible: Boolean): ActionOutcome {
            whatsAppCalls += contact.name
            return ActionOutcome(true, "Calling on WhatsApp.")
        }

        override suspend fun writeOnWhatsApp(number: String, message: String, appVisible: Boolean): ActionOutcome {
            whatsAppDrafts += number to message
            return ActionOutcome(true, "Written.")
        }

        override suspend fun call(number: String): ActionOutcome {
            calls += number
            return ActionOutcome(true, "Calling.")
        }

        override suspend fun sendText(number: String, message: String): ActionOutcome {
            texts += number to message
            return ActionOutcome(true, "Sent.")
        }

        override suspend fun setReminder(atMs: Long, text: String): ActionOutcome {
            reminders += atMs to text
            return ActionOutcome(true, "Set.")
        }

        override fun remindersExact() = true

        override fun media(command: MediaCommand): ActionOutcome {
            media += command
            return ActionOutcome(true, "Paused.")
        }
    }

    private class FakeMessages : MessageFeed {
        override val connected = MutableStateFlow(false)
        override val incoming = MutableSharedFlow<PhoneMessage>(extraBufferCapacity = 8)
        val all = mutableListOf<PhoneMessage>()
        val replies = mutableListOf<Pair<String, String>>()

        override fun recent(appName: String?, limit: Int) = all.take(limit)

        override fun find(id: String) = all.firstOrNull { it.id == id }

        override suspend fun reply(id: String, text: String): ActionOutcome {
            replies += id to text
            return ActionOutcome(true, "Replied.")
        }
    }

    private class FakeApps : AppLauncher {
        val opened = mutableListOf<String>()
        val played = mutableListOf<Pair<String, String?>>()
        override val apps = MutableStateFlow(listOf(InstalledApp("WA Business", "com.whatsapp.w4b", listOf("WhatsApp Business"))))
        override val phoneName = "Google Pixel 9, Android 17"

        override suspend fun open(name: String, appVisible: Boolean): ActionOutcome {
            opened += name
            return ActionOutcome(true, "Open.")
        }

        override suspend fun playMusic(query: String, app: String?, appVisible: Boolean): ActionOutcome {
            played += query to app
            return ActionOutcome(true, "Playing.")
        }
    }

    private class FakeScreen : ScreenControl {
        override val enabled = MutableStateFlow(false)
        val acts = mutableListOf<Triple<ScreenGesture, Int?, String?>>()
        var sends = 0
        private val elements = listOf(
            ScreenElement(1, "field", "Message", "WhatsApp"),
            ScreenElement(2, "button", "Send", "WhatsApp"),
        )
        private var read = false

        override fun read(): ScreenReading {
            read = true
            return ScreenReading("WhatsApp", elements.joinToString("\n") { "[${it.number}] ${it.role} \"${it.label}\"" })
        }

        override fun element(number: Int) = if (read) elements.firstOrNull { it.number == number } else null

        override suspend fun act(gesture: ScreenGesture, element: Int?, text: String?): ActionOutcome {
            acts += Triple(gesture, element, text)
            return ActionOutcome(true, "Done.")
        }

        override suspend fun pressWhatsAppSend(): ActionOutcome {
            sends++
            return ActionOutcome(true, "Sent on WhatsApp.")
        }

        /** The switch permission was granted over USB. */
        var switchable = false
        val turns = mutableListOf<Boolean>()

        override fun canTurnOn() = switchable

        override fun turn(on: Boolean): Boolean {
            if (on && !switchable) return false
            turns += on
            enabled.value = on
            return true
        }
    }

    private class FakeCapture : CameraCapture {
        val done = mutableListOf<String>()

        override suspend fun takePhoto(): ActionOutcome {
            done += "photo"
            return ActionOutcome(true, "Saved.")
        }

        override suspend fun startVideo(seconds: Int): ActionOutcome {
            done += "start $seconds"
            return ActionOutcome(true, "Recording.")
        }

        override suspend fun stopVideo(): ActionOutcome {
            done += "stop"
            return ActionOutcome(true, "Saved.")
        }
    }

    private class FakeAlerts : ConfirmAlerts {
        val shown = mutableListOf<String>()
        val cancelled = mutableListOf<String>()

        override fun show(confirmation: Confirmation) {
            shown += confirmation.id
        }

        override fun cancel(id: String) {
            cancelled += id
        }
    }

    private companion object {
        const val SEND_EMAIL = "mcp__claude_ai_Gmail__send_message"
        const val SEARCH_EMAIL = "mcp__claude_ai_Gmail__search_threads"
        const val CREATE_EVENT = "mcp__claude_ai_Google_Calendar__create_event"
        val SARA = Contact("Sara Alaoui", listOf(ContactPhone("+212 600 000000", "mobile")), emptyList())
        val SARA_ON_WHATSAPP = SARA.copy(id = "7", whatsApp = true)
        val MESSAGE = PhoneMessage("m1", MessagingApps.named("com.whatsapp")!!, "Ali", "Family", "are you coming?", 0, canReply = true)
    }
}
