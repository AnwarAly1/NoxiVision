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
    fun `the other way is named, and the usual way is a yes`() {
        assertThat(VoiceAnswer.parse("on WhatsApp please", alternate = "WhatsApp")).isEqualTo(ConfirmAnswer.ALTERNATE)
        assertThat(VoiceAnswer.parse("what's app", alternate = "WhatsApp")).isEqualTo(ConfirmAnswer.ALTERNATE)
        assertThat(VoiceAnswer.parse("yes call him on WhatsApp", alternate = "WhatsApp")).isEqualTo(ConfirmAnswer.ALTERNATE)
        assertThat(VoiceAnswer.parse("on my phone", alternate = "WhatsApp")).isEqualTo(ConfirmAnswer.ALLOW)
        assertThat(VoiceAnswer.parse("yes", alternate = "WhatsApp")).isEqualTo(ConfirmAnswer.ALLOW)
        assertThat(VoiceAnswer.parse("no", alternate = "WhatsApp")).isEqualTo(ConfirmAnswer.DENY)
        // Without another way offered, "WhatsApp" or "phone" alone answers nothing.
        assertThat(VoiceAnswer.parse("whatsapp")).isNull()
        assertThat(VoiceAnswer.parse("phone")).isNull()
    }

    @Test
    fun `calls and messages read the name and the choice, never a whole number`() {
        val call = Confirmation(
            id = "a1", origin = Confirmation.Origin.PHONE, kind = ConfirmKind.CALL, app = "Phone", action = "Call",
            fields = listOf(ConfirmField("To", "Sara Alaoui"), ConfirmField("Number", "+212600000000")),
            tool = "call", expiresAtMs = 0, alternate = "WhatsApp",
        )
        assertThat(Assistant.spokenPrompt(call)).isEqualTo("Shall I call Sara Alaoui, sir? On your phone, or on WhatsApp?")
        assertThat(Assistant.spokenPrompt(call.copy(app = "WhatsApp", alternate = null))).isEqualTo("Shall I call Sara Alaoui on WhatsApp, sir?")
        assertThat(Assistant.spokenPrompt(call.copy(fields = listOf(ConfirmField("To", "+212600004567")), alternate = null)))
            .isEqualTo("Shall I call the number ending in 4 5 6 7, sir?")
        val message = call.copy(kind = ConfirmKind.TEXT, app = "WhatsApp", alternate = null, fields = listOf(ConfirmField("To", "Sara Alaoui"), ConfirmField("Message", "On my way")))
        assertThat(Assistant.spokenPrompt(message))
            .isEqualTo("Your message to Sara Alaoui is written in WhatsApp: \"On my way\". Shall I send it, sir?")
        val press = call.copy(kind = ConfirmKind.SCREEN, app = "Spotify", alternate = null, fields = listOf(ConfirmField("Button", "Buy")))
        assertThat(Assistant.spokenPrompt(press)).isEqualTo("Shall I press \"Buy\" in Spotify, sir?")
    }

    @Test
    fun `the new phone actions are checked`() {
        val now = ZonedDateTime.of(2026, 12, 7, 16, 0, 0, 0, ZoneId.of("Africa/Casablanca"))
        fun parse(name: String, vararg args: Pair<String, String>) = PhoneAction.parse(name, args.toMap(), now)
        assertThat(parse("call", "to" to "Sara", "via" to "WhatsApp")).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.Call("Sara", Via.WHATSAPP)))
        assertThat(parse("send_text", "to" to "Sara", "message" to "Hi", "via" to "sms"))
            .isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.SendText("Sara", "Hi", Via.PHONE)))
        assertThat(parse("call", "to" to "Sara", "via" to "pigeon")).isInstanceOf(PhoneAction.Parsed.Invalid::class.java)
        assertThat(parse("open_app", "name" to "Gmail")).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.OpenApp("Gmail")))
        assertThat(parse("play_music", "query" to "Fairuz")).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.PlayMusic("Fairuz", null)))
        assertThat(parse("take_photo")).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.TakePhoto))
        assertThat(parse("record_video", "command" to "start")).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.RecordVideo(true, 60)))
        assertThat(parse("record_video", "command" to "start", "seconds" to "5000")).isInstanceOf(PhoneAction.Parsed.Invalid::class.java)
        assertThat(parse("record_video", "command" to "stop")).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.RecordVideo(false, 0)))
        assertThat(parse("screen_action", "action" to "tap", "element" to "3"))
            .isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.ScreenAct(ScreenGesture.TAP, 3, null)))
        assertThat(parse("screen_action", "action" to "type", "element" to "2")).isEqualTo(PhoneAction.Parsed.Invalid("missing 'text'"))
        assertThat(parse("screen_action", "action" to "home")).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.ScreenAct(ScreenGesture.HOME, null, null)))
        assertThat(parse("screen_action", "action" to "tap")).isEqualTo(PhoneAction.Parsed.Invalid("missing 'element'"))
        assertThat(parse("screen_control", "state" to "OFF")).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.SwitchScreenControl(on = false)))
        assertThat(parse("screen_control", "state" to "on")).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.SwitchScreenControl(on = true)))
        assertThat(parse("screen_control")).isEqualTo(PhoneAction.Parsed.Invalid("'state' is \"on\" or \"off\""))
    }

    @Test
    fun `app names as people say them`() {
        val apps = listOf("Gmail", "Google Maps", "Maps", "WhatsApp", "YouTube", "Camera").map { InstalledApp(it, "pkg.$it") }
        fun open(name: String) = (AppNames.match(name, apps) as? AppMatch.One)?.app?.label
        assertThat(open("my Gmail app")).isEqualTo("Gmail")
        assertThat(open("g mail")).isEqualTo("Gmail")
        assertThat(open("maps")).isEqualTo("Maps")
        assertThat(open("whatsapp")).isEqualTo("WhatsApp")
        assertThat(open("the camera")).isEqualTo("Camera")
        assertThat(open("pkg.YouTube")).isEqualTo("YouTube")
        assertThat(AppNames.match("Telegram", apps)).isEqualTo(AppMatch.None)
    }

    @Test
    fun `every word said must be in the name, so a longer name is never a shorter app`() {
        val waBusiness = InstalledApp("WA Business", "com.whatsapp.w4b", KnownApps.aliases("com.whatsapp.w4b", "WA Business"))
        val ytMusic = InstalledApp("YT Music ReVanced", "app.revanced.android.apps.youtube.music", KnownApps.aliases("app.revanced.android.apps.youtube.music", "YT Music ReVanced"))
        val apps = listOf(InstalledApp("WhatsApp", "com.whatsapp"), InstalledApp("YouTube", "com.google.android.youtube"), waBusiness, ytMusic)
        assertThat(AppNames.match("WhatsApp Business", apps)).isEqualTo(AppMatch.One(waBusiness))
        assertThat(AppNames.match("WA Business", apps)).isEqualTo(AppMatch.One(waBusiness))
        assertThat(AppNames.match("YouTube Music", apps)).isEqualTo(AppMatch.One(ytMusic))
        // Heard wrong by a letter or two.
        assertThat(AppNames.match("YouTube Music Advanced", apps)).isEqualTo(AppMatch.One(ytMusic))
        assertThat(AppNames.match("WhatsApp", apps)).isEqualTo(AppMatch.One(apps[0]))
        assertThat(AppNames.match("YouTube", apps)).isEqualTo(AppMatch.One(apps[1]))
    }

    @Test
    fun `two apps as good are both offered`() {
        val samsung = InstalledApp("Messages", "com.samsung.android.messaging")
        val google = InstalledApp("Messages", "com.google.android.apps.messaging")
        assertThat(AppNames.match("messages", listOf(samsung, google))).isEqualTo(AppMatch.Several(listOf(samsung, google)))
        val music = listOf(InstalledApp("Samsung Music", "a"), InstalledApp("Spotify", "b"), InstalledApp("Apple Music", "c"))
        assertThat(AppNames.match("music", music)).isEqualTo(AppMatch.Several(listOf(music[2], music[0])))
        assertThat(AppNames.match("spotify", music)).isEqualTo(AppMatch.One(music[1]))
    }

    @Test
    fun `notes are remembered once, forgotten by their words, and listed for Claude`() {
        val first = Memory.remember(emptyList(), "  Play music in   YT Music ReVanced ") as Memory.Change.Done
        assertThat(first.notes).containsExactly("Play music in YT Music ReVanced")
        assertThat(first.text).isEqualTo("Remembered.\nMemory now:\n- Play music in YT Music ReVanced")
        val again = Memory.remember(first.notes, "play music in yt music revanced") as Memory.Change.Done
        assertThat(again.notes).isEqualTo(first.notes)
        assertThat(Memory.remember(first.notes, "")).isInstanceOf(Memory.Change.Refused::class.java)
        assertThat(Memory.remember(first.notes, "x".repeat(Memory.MAX_CHARS + 1))).isInstanceOf(Memory.Change.Refused::class.java)
        val full = List(Memory.MAX_NOTES) { "note $it" }
        assertThat(Memory.remember(full, "one more")).isInstanceOf(Memory.Change.Refused::class.java)

        val two = first.notes + "My brother is Amine"
        assertThat((Memory.forget(two, "my brother is amine") as Memory.Change.Done).notes).containsExactly("Play music in YT Music ReVanced")
        assertThat((Memory.forget(two, "YT Music") as Memory.Change.Done).notes).containsExactly("My brother is Amine")
        assertThat(Memory.forget(two, "Spotify")).isInstanceOf(Memory.Change.Refused::class.java)
        assertThat(Memory.forget(listOf("Amine is my brother", "Amine likes tea"), "Amine")).isInstanceOf(Memory.Change.Refused::class.java)
        assertThat(Memory.list(emptyList())).isEqualTo("Memory is empty.")
    }

    @Test
    fun `remember and forget take a note`() {
        val now = ZonedDateTime.now()
        assertThat(PhoneAction.parse("remember", mapOf("note" to "Spotify for music"), now)).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.Remember("Spotify for music")))
        assertThat(PhoneAction.parse("forget", mapOf("note" to "Spotify"), now)).isEqualTo(PhoneAction.Parsed.Ok(PhoneAction.Forget("Spotify")))
        assertThat(PhoneAction.parse("remember", emptyMap(), now)).isEqualTo(PhoneAction.Parsed.Invalid("missing 'note'"))
    }

    @Test
    fun `presses that send, pay or delete are confirmed`() {
        assertThat(ScreenWords.isConsequential("Send")).isTrue()
        assertThat(ScreenWords.isConsequential("Buy now")).isTrue()
        assertThat(ScreenWords.isConsequential("Envoyer")).isTrue()
        assertThat(ScreenWords.isConsequential("Search")).isFalse()
        assertThat(ScreenWords.isConsequential("Ali Benali, are you coming?")).isFalse()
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
