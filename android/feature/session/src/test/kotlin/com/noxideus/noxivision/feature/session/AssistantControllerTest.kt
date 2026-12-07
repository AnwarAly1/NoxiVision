package com.noxideus.noxivision.feature.session

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.AppSettings
import com.noxideus.noxivision.core.model.AssistantSettings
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
import com.noxideus.noxivision.core.model.MediaCommand
import com.noxideus.noxivision.core.model.MessageFeed
import com.noxideus.noxivision.core.model.MessagingApps
import com.noxideus.noxivision.core.model.PermissionCoordinator
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.PhoneActions
import com.noxideus.noxivision.core.model.PhoneMessage
import com.noxideus.noxivision.core.network.ServerEvent
import com.noxideus.noxivision.core.network.health.ServerKind
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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

    private fun TestScope.controller() =
        AssistantController(transport, settings, permissions, requester, phone, messages, alerts, clock, backgroundScope)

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

        override suspend fun findContacts(query: String, limit: Int) = contacts.filter { it.name.contains(query, ignoreCase = true) }.take(limit)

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
        val MESSAGE = PhoneMessage("m1", MessagingApps.named("com.whatsapp")!!, "Ali", "Family", "are you coming?", 0, canReply = true)
    }
}
