package com.noxideus.noxivision.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class AssistantTest {

    @Test
    fun `a no anywhere wins, then always, then a yes`() {
        assertThat(VoiceAnswer.parse("Yes")).isEqualTo(ConfirmAnswer.ALLOW)
        assertThat(VoiceAnswer.parse("yeah, go ahead")).isEqualTo(ConfirmAnswer.ALLOW)
        assertThat(VoiceAnswer.parse("Send it.")).isEqualTo(ConfirmAnswer.ALLOW)
        assertThat(VoiceAnswer.parse("oui vas-y")).isEqualTo(ConfirmAnswer.ALLOW)
        assertThat(VoiceAnswer.parse("واخا")).isEqualTo(ConfirmAnswer.ALLOW)
        assertThat(VoiceAnswer.parse("No")).isEqualTo(ConfirmAnswer.DENY)
        assertThat(VoiceAnswer.parse("yes… no, wait")).isEqualTo(ConfirmAnswer.DENY)
        assertThat(VoiceAnswer.parse("Don’t send it")).isEqualTo(ConfirmAnswer.DENY)
        assertThat(VoiceAnswer.parse("send it to Ali instead")).isEqualTo(ConfirmAnswer.DENY)
        assertThat(VoiceAnswer.parse("non merci")).isEqualTo(ConfirmAnswer.DENY)
        assertThat(VoiceAnswer.parse("yes, always")).isEqualTo(ConfirmAnswer.ALWAYS)
        assertThat(VoiceAnswer.parse("what was the subject?")).isNull()
        assertThat(VoiceAnswer.parse("")).isNull()
        // "please" alone is not a yes: "please read it again" asks something else.
        assertThat(VoiceAnswer.parse("please read it again")).isNull()
    }

    @Test
    fun `only tools that read may be always allowed`() {
        assertThat(Assistant.isReadOnlyTool("mcp__claude_ai_Gmail__search_threads")).isTrue()
        assertThat(Assistant.isReadOnlyTool("mcp__claude_ai_Google_Calendar__list_events")).isTrue()
        assertThat(Assistant.isReadOnlyTool("mcp__claude_ai_Gmail__getThread")).isTrue()
        assertThat(Assistant.isReadOnlyTool("mcp__claude_ai_Gmail__send_message")).isFalse()
        assertThat(Assistant.isReadOnlyTool("mcp__claude_ai_Google_Calendar__create_event")).isFalse()
        assertThat(Assistant.isReadOnlyTool("Bash")).isFalse()
    }

    @Test
    fun `tool names in words, as the server says them`() {
        assertThat(Assistant.describeTool("mcp__claude_ai_Gmail__send_message")).isEqualTo("Gmail" to "Send message")
        assertThat(Assistant.describeTool("mcp__claude_ai_Google_Calendar__create_event")).isEqualTo("Google Calendar" to "Create event")
        assertThat(Assistant.describeTool("mcp__noxivision__send_text")).isEqualTo("Noxi Vision" to "Send text")
        assertThat(Assistant.describeTool("Read")).isEqualTo("Claude Code" to "Read")
        assertThat(Assistant.kindOf("Gmail")).isEqualTo(ConfirmKind.EMAIL)
        assertThat(Assistant.kindOf("Google Calendar")).isEqualTo(ConfirmKind.CALENDAR)
        assertThat(Assistant.kindOf("Notion")).isEqualTo(ConfirmKind.OTHER)
    }

    @Test
    fun `what is read aloud`() {
        val email = Assistant.confirmationFor(
            ConfirmPrompt(
                id = "r1",
                tool = "mcp__claude_ai_Gmail__send_message",
                app = "Gmail",
                action = "Send message",
                description = null,
                fields = listOf(ConfirmField("To", "sara@example.com"), ConfirmField("Subject", "Dinner")),
                timeoutMs = 120_000,
            ),
            nowMs = 1_000,
        )
        assertThat(email.expiresAtMs).isEqualTo(121_000)
        assertThat(email.offerAlways).isFalse()
        assertThat(Assistant.spokenPrompt(email))
            .isEqualTo("Gmail would like to send message. To: sara@example.com. Subject: Dinner. Shall I allow it, sir?")
        val text = email.copy(
            origin = Confirmation.Origin.PHONE,
            kind = ConfirmKind.TEXT,
            fields = listOf(ConfirmField("To", "Sara Alaoui"), ConfirmField("Number", "+212600000000"), ConfirmField("Message", "Running late")),
        )
        assertThat(Assistant.spokenPrompt(text)).isEqualTo("A text to Sara Alaoui: \"Running late\". Shall I send it, sir?")
        assertThat(Assistant.spokenPrompt(text.copy(kind = ConfirmKind.CALL, fields = text.fields.take(2))))
            .isEqualTo("Shall I call Sara Alaoui, sir?")
    }

    @Test
    fun `phone actions are checked`() {
        val now = ZonedDateTime.of(2026, 12, 7, 16, 0, 0, 0, ZoneId.of("Africa/Casablanca"))
        assertThat(PhoneAction.parse("call", mapOf("to" to "Sara"), now)).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.Call("Sara")))
        assertThat(PhoneAction.parse("send_text", mapOf("to" to "Sara"), now)).isEqualTo(PhoneAction.Parsed.Invalid("missing 'message'"))
        assertThat(PhoneAction.parse("media", mapOf("command" to "Pause"), now)).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.Media(MediaCommand.PAUSE)))
        assertThat(PhoneAction.parse("media", mapOf("command" to "louder"), now)).isInstanceOf(PhoneAction.Parsed.Invalid::class.java)
        assertThat(PhoneAction.parse("list_messages", emptyMap(), now)).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.ListMessages(null)))
        assertThat(PhoneAction.parse("format_disk", emptyMap(), now)).isInstanceOf(PhoneAction.Parsed.Invalid::class.java)
    }

    @Test
    fun `reminder times`() {
        val now = ZonedDateTime.of(2026, 12, 7, 16, 0, 0, 0, ZoneId.of("Africa/Casablanca"))
        fun at(args: Map<String, String>) = (PhoneAction.parse("set_reminder", args + ("text" to "Tea"), now) as PhoneAction.Parsed.Ok).action as PhoneAction.SetReminder
        assertThat(at(mapOf("in_minutes" to "20")).at).isEqualTo(LocalDateTime.of(2026, 12, 7, 16, 20))
        assertThat(at(mapOf("at" to "17:30")).at).isEqualTo(LocalDateTime.of(2026, 12, 7, 17, 30))
        // Already past today: tomorrow.
        assertThat(at(mapOf("at" to "9:00")).at).isEqualTo(LocalDateTime.of(2026, 12, 8, 9, 0))
        assertThat(at(mapOf("at" to "2026-12-24T08:15")).at).isEqualTo(LocalDateTime.of(2026, 12, 24, 8, 15))
        assertThat(at(mapOf("at" to "17:30")).atMs).isEqualTo(now.withHour(17).withMinute(30).toInstant().toEpochMilli())
        assertThat(PhoneAction.parse("set_reminder", mapOf("text" to "Tea"), now)).isEqualTo(PhoneAction.Parsed.Invalid("give 'in_minutes' or 'at'"))
        assertThat(PhoneAction.parse("set_reminder", mapOf("text" to "Tea", "at" to "2026-12-01T08:00"), now))
            .isEqualTo(PhoneAction.Parsed.Invalid("that time has passed"))
        assertThat(PhoneAction.parse("set_reminder", mapOf("text" to "Tea", "at" to "teatime"), now)).isInstanceOf(PhoneAction.Parsed.Invalid::class.java)
        assertThat(PhoneAction.describe(LocalDateTime.of(2026, 12, 8, 9, 0), LocalDate.of(2026, 12, 7))).isEqualTo("tomorrow at 09:00")
        assertThat(PhoneAction.describe(LocalDateTime.of(2026, 12, 24, 8, 15), LocalDate.of(2026, 12, 7))).isEqualTo("Thu 24 Dec at 08:15")
    }

    @Test
    fun `numbers and names`() {
        assertThat(PhoneNumbers.dialable("+212 600-000 000")).isEqualTo("+212600000000")
        assertThat(PhoneNumbers.dialable("(06) 00 00 00 00")).isEqualTo("0600000000")
        assertThat(PhoneNumbers.dialable("Sara")).isNull()
        assertThat(PhoneNumbers.dialable("12")).isNull()
        val sara = Contact("Sara Alaoui", listOf(ContactPhone("+212 522 000000", "work"), ContactPhone("+212 600 000000", "mobile")), listOf("sara@example.com"))
        assertThat(sara.bestPhone?.number).isEqualTo("+212 600 000000")
        assertThat(sara.line()).isEqualTo("Sara Alaoui: work +212 522 000000; mobile +212 600 000000; sara@example.com")
    }

    @Test
    fun `messages for Claude`() {
        val whatsapp = MessagingApps.named("com.whatsapp")!!
        val message = PhoneMessage("m3", whatsapp, "Ali", "Family", "are you coming?", 0, canReply = true)
        assertThat(message.line("14:02")).isEqualTo("[message_id m3] WhatsApp, Ali in \"Family\", 14:02: are you coming?")
        assertThat(message.toNotice()).isEqualTo(Notice("m3", "WhatsApp", "Ali", "are you coming?", "Family"))
        assertThat(message.copy(conversation = null, canReply = false).line("14:02"))
            .isEqualTo("[message_id m3] WhatsApp, Ali, 14:02: are you coming? (no reply from the phone)")
    }

    @Test
    fun `the signed text and the id are the server's`() {
        // channel/devices.test.ts: signedText('abc', '123', 'get', '/ws').
        assertThat(DeviceSignature.text("abc", 123, "get", "/ws")).isEqualTo("noxivision-device-v1\nabc\n123\nGET\n/ws")
        // sha256("") = e3b0c442 98fc1c14 9afbf4c8 996fb924 …
        assertThat(DeviceSignature.deviceId(ByteArray(0))).isEqualTo("e3b0c44298fc1c149afbf4c8996fb924")
    }
}
