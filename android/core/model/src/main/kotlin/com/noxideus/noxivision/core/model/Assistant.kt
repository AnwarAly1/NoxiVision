package com.noxideus.noxivision.core.model

import java.security.MessageDigest
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

// The assistant (ARCHITECTURE.md §6.8): Claude acts for the user (email, calendar, calls, texts,
// reminders, media, messages), and anything that reaches other people is confirmed on the phone
// first, by voice or by a tap. iOS has the same in NoxiCore's Assistant.swift.

/** One line of what a confirmation is about: "To", "sara@example.com". */
data class ConfirmField(val name: String, val value: String)

/** What a confirmation is about, for its icon, its title and the words read out. */
enum class ConfirmKind { CALL, TEXT, REPLY, EMAIL, CALENDAR, SCREEN, OTHER }

enum class ConfirmAnswer {
    ALLOW,

    /** Allow, and from now on without asking (offered only for tools that read: [Confirmation.offerAlways]). */
    ALWAYS,

    DENY,

    /** Yes, the other way offered ([Confirmation.alternate]): on WhatsApp instead of the phone line. */
    ALTERNATE,
}

/**
 * Something the user says yes or no to before it runs. Either Claude Code asks whether a tool may
 * run ([Origin.PROMPT]: sending an email, creating an invite), relayed by the channel server
 * (PROTOCOL.md §1.8), or a phone action reaches someone ([Origin.PHONE]: a call, a text, a reply).
 */
data class Confirmation(
    val id: String,
    val origin: Origin,
    val kind: ConfirmKind,
    /** Who acts: "Gmail", "Google Calendar", "Phone", "WhatsApp". */
    val app: String,
    /** What it does, in words: "Send message", "Call", "Send text". */
    val action: String,
    val fields: List<ConfirmField>,
    /** Claude Code's tool name ("mcp__claude_ai_Gmail__send_message"), or the phone action's ("call"). */
    val tool: String,
    /** Claude Code's description of the call, when it gave one. */
    val description: String? = null,
    /** The phone's clock when the confirmation counts as "no". */
    val expiresAtMs: Long,
    /**
     * Another way to do it, offered beside the usual one: "WhatsApp" for a call or a text to someone
     * who has it. Its answer is [ConfirmAnswer.ALTERNATE].
     */
    val alternate: String? = null,
) {
    enum class Origin { PROMPT, PHONE }

    /** "Always allow" is offered only for a prompt whose tool reads (searching mail, listing events). */
    val offerAlways: Boolean get() = origin == Origin.PROMPT && Assistant.isReadOnlyTool(tool)

    /** Who it reaches, for the words read out: the To field, or the first one. */
    val recipient: String? get() = fields.firstOrNull { it.name.equals("To", ignoreCase = true) }?.value
}

/** Claude Code's permission prompt, as the channel server relays it (PROTOCOL.md §1.8 `confirm`). */
data class ConfirmPrompt(
    val id: String,
    val tool: String,
    val app: String,
    val action: String,
    val description: String?,
    val fields: List<ConfirmField>,
    val timeoutMs: Long,
)

/** A message that arrived on the phone as a notification, for Claude (PROTOCOL.md §1.8 `notice`). */
data class Notice(
    val id: String,
    val app: String,
    val sender: String,
    val text: String,
    val conversation: String? = null,
)

object Assistant {
    /** How long a phone action waits for the user's answer; the server waits 30 s more (assistant.ts). */
    const val CONFIRM_TIMEOUT_MS = 120_000L

    /** The phone tools this app runs (channel/assistant.ts `PHONE_TOOLS`). */
    const val FIND_CONTACT = "find_contact"
    const val CALL = "call"
    const val SEND_TEXT = "send_text"
    const val SET_REMINDER = "set_reminder"
    const val MEDIA = "media"
    const val LIST_MESSAGES = "list_messages"
    const val REPLY_MESSAGE = "reply_message"
    const val OPEN_APP = "open_app"
    const val PLAY_MUSIC = "play_music"
    const val TAKE_PHOTO = "take_photo"
    const val RECORD_VIDEO = "record_video"
    const val READ_SCREEN = "read_screen"
    const val SCREEN_ACTION = "screen_action"
    const val SCREEN_CONTROL = "screen_control"
    const val REMEMBER = "remember"
    const val FORGET = "forget"

    /** What Android offers (the `hello` frame); iOS has no messages and no screen. */
    val ANDROID_ACTIONS = listOf(
        FIND_CONTACT, CALL, SEND_TEXT, SET_REMINDER, MEDIA, LIST_MESSAGES, REPLY_MESSAGE,
        OPEN_APP, PLAY_MUSIC, TAKE_PHOTO, RECORD_VIDEO, READ_SCREEN, SCREEN_ACTION, SCREEN_CONTROL, REMEMBER, FORGET,
    )

    /** The label of the other way to call or text someone. */
    const val WHATSAPP = "WhatsApp"

    /** Verbs of tools that only read, so "Always allow" may skip their prompt. Anything else always asks. */
    private val READ_VERBS = setOf("get", "list", "search", "read", "find", "fetch", "query", "lookup", "view", "show", "check", "count")

    /** True when the tool's own name starts with a verb that reads: `mcp__claude_ai_Gmail__search_threads`. */
    fun isReadOnlyTool(tool: String): Boolean {
        val own = tool.substringAfterLast("__")
        val first = words(own).substringBefore(' ').lowercase(Locale.ROOT)
        return first in READ_VERBS
    }

    /** `send_message` and `sendMessage` both read "Send message" (as channel/assistant.ts `words`). */
    fun words(identifier: String): String {
        val spaced = identifier
            .replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
            .replace(Regex("[_\\-.]+"), " ")
            .trim()
            .lowercase(Locale.ROOT)
        return spaced.replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

    /** Who a tool belongs to and what it does, as channel/assistant.ts `describeTool` says it. */
    fun describeTool(tool: String): Pair<String, String> {
        if (!tool.startsWith("mcp__")) return "Claude Code" to (words(tool).ifEmpty { tool })
        val rest = tool.removePrefix("mcp__")
        val server = rest.substringBefore("__")
        val own = rest.substringAfter("__", "")
        val app = when (server) {
            "noxivision" -> "Noxi Vision"
            else -> server.removePrefix("claude_ai_").replace('_', ' ').trim().ifEmpty { server }
        }
        return app to (words(own).ifEmpty { "Use a tool" })
    }

    /** The kind of a relayed prompt, from its app. */
    fun kindOf(app: String): ConfirmKind {
        val name = app.lowercase(Locale.ROOT)
        return when {
            "calendar" in name -> ConfirmKind.CALENDAR
            "mail" in name || "outlook" in name -> ConfirmKind.EMAIL
            else -> ConfirmKind.OTHER
        }
    }

    fun confirmationFor(prompt: ConfirmPrompt, nowMs: Long): Confirmation = Confirmation(
        id = prompt.id,
        origin = Confirmation.Origin.PROMPT,
        kind = kindOf(prompt.app),
        app = prompt.app,
        action = prompt.action,
        fields = prompt.fields,
        tool = prompt.tool,
        description = prompt.description?.takeIf { it.isNotBlank() },
        expiresAtMs = nowMs + prompt.timeoutMs,
    )

    // ── What is read out ───────────────────────────────────────────────────────────────────────

    /** The longest a value is read out; the screen shows it all. */
    private const val SPOKEN_VALUE = 220

    /** The confirmation read aloud, in the butler's manner the replies have (VisionMode.kt `Manner`). */
    fun spokenPrompt(c: Confirmation): String {
        val to = c.recipient?.let(::spokenRecipient)
        val message = c.fields.firstOrNull { it.name.equals("Message", ignoreCase = true) }?.value?.let(::clipSpoken)
        val onWhatsApp = c.app == WHATSAPP
        return when (c.kind) {
            ConfirmKind.CALL -> when {
                c.alternate != null -> "Shall I call ${to ?: "them"}, sir? On your phone, or on ${c.alternate}?"
                onWhatsApp -> "Shall I call ${to ?: "them"} on WhatsApp, sir?"
                else -> "Shall I call ${to ?: "them"}, sir?"
            }
            ConfirmKind.TEXT -> when {
                onWhatsApp -> "Your message to ${to ?: "them"} is written in WhatsApp: \"${message.orEmpty()}\". Shall I send it, sir?"
                c.alternate != null -> "A message to ${to ?: "them"}: \"${message.orEmpty()}\". Shall I send it as a text, or on ${c.alternate}, sir?"
                else -> "A text to ${to ?: "them"}: \"${message.orEmpty()}\". Shall I send it, sir?"
            }
            ConfirmKind.REPLY -> "A reply on ${c.app} to ${to ?: "them"}: \"${message.orEmpty()}\". Shall I send it, sir?"
            ConfirmKind.SCREEN -> {
                val target = c.fields.firstOrNull { it.name.equals("Button", ignoreCase = true) }?.value?.let(::clipSpoken)
                "Shall I press \"${target.orEmpty()}\" in ${c.app}, sir?"
            }
            else -> {
                val details = c.fields.take(SPOKEN_FIELDS).joinToString(" ") { "${it.name}: ${clipSpoken(it.value)}." }
                listOf("${c.app} would like to ${c.action.lowercase(Locale.ROOT)}.", details, "Shall I allow it, sir?")
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
            }
        }
    }

    /** Asked again, once, when the answer was not a clear yes or no. */
    const val SPOKEN_ASK_AGAIN = "I beg your pardon, sir. Yes or no?"

    private const val SPOKEN_FIELDS = 4

    /**
     * A person by name; a number nobody remembers is not read out digit by digit, only its end:
     * "the number ending in 4 5 6 7".
     */
    fun spokenRecipient(to: String): String {
        val number = PhoneNumbers.dialable(to) ?: return clipSpoken(to)
        val end = number.filter(Char::isDigit).takeLast(SPOKEN_NUMBER_END)
        return "the number ending in ${end.toList().joinToString(" ")}"
    }

    private const val SPOKEN_NUMBER_END = 4

    private fun clipSpoken(value: String): String {
        val flat = value.replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= SPOKEN_VALUE) flat else flat.take(SPOKEN_VALUE).substringBeforeLast(' ') + "…"
    }
}

/**
 * The user's spoken answer to a confirmation. A "no" anywhere wins, so "yes, no, wait" cancels;
 * then "always"; then a "yes". Anything else is not understood (null), and the question is asked
 * again. Words in the languages the owner speaks, and a few more.
 */
object VoiceAnswer {
    /**
     * Includes words that change the request ("instead", "but", "later"): the user wants something
     * else, so this one is cancelled and they say what they want next.
     */
    private val NO = setOf(
        "no", "nope", "nah", "don't", "dont", "cancel", "stop", "wait", "never", "negative", "not",
        "instead", "but", "change", "actually", "later", "rather", "except",
        "non", "annule", "annuler", "arrête", "arrete", "attends", "nein", "nicht", "abbrechen",
        "não", "nao", "cancela", "cancelar", "annulla", "لا", "لأ", "بلاش", "lla",
    )
    private val NO_PHRASES = listOf("hold on", "never mind", "no way", "pas maintenant", "laisse tomber")
    private val ALWAYS = setOf("always", "toujours", "siempre", "immer", "sempre", "دائما", "ديما", "dima")
    private val ALWAYS_PHRASES = listOf("every time", "from now on")
    private val YES = setOf(
        "yes", "yeah", "yep", "yup", "yea", "sure", "ok", "okay", "okey", "alright", "confirm", "confirmed",
        "affirmative", "absolutely", "definitely", "certainly", "correct", "proceed", "allow",
        "approve", "approved", "send", "call", "reply",
        "oui", "ouais", "vas-y", "envoie", "envoyer", "appelle", "si", "sí", "claro", "vale", "dale",
        "ja", "genau", "sim", "certo", "نعم", "ايه", "إيه", "أجل", "واخا", "wakha", "iyeh",
    )
    private val YES_PHRASES = listOf("go ahead", "do it", "send it", "d'accord", "bien sûr", "of course")

    /** The usual way, when another is offered: "on my phone", "a normal call", "by text". */
    private val USUAL = setOf(
        "phone", "line", "normal", "normally", "regular", "cellular", "mobile", "sms", "text", "texto",
        "téléphone", "telephone", "portable", "teléfono", "telefono", "telefon", "هاتف", "تليفون", "التليفون", "الهاتف",
    )
    private val USUAL_PHRASES = listOf("the usual way", "a normal call", "phone call")

    /** WhatsApp, as speech recognizers write it. */
    private val WHATSAPP_WORDS = setOf("whatsapp", "whatsap", "watsapp", "watsap", "wassap", "whatapp", "واتساب", "واتس", "الواتساب", "الواتس")
    private val WHATSAPP_PHRASES = listOf("whats app", "what's app", "what s app", "wats app", "what sap")

    /**
     * [alternate]: the other way offered ([Confirmation.alternate]). Naming it answers
     * [ConfirmAnswer.ALTERNATE], and naming the usual way ("on my phone") is a yes.
     */
    fun parse(heard: String, alternate: String? = null): ConfirmAnswer? {
        val text = normalize(heard)
        if (text.isBlank()) return null
        val words = text.split(' ').filter(String::isNotEmpty).toSet()
        val padded = " $text "
        fun has(set: Set<String>, phrases: List<String>) = words.any { it in set } || phrases.any { " $it " in padded }
        val namesAlternate = alternate != null && if (alternate == Assistant.WHATSAPP) {
            has(WHATSAPP_WORDS, WHATSAPP_PHRASES)
        } else {
            " ${normalize(alternate)} " in padded
        }
        return when {
            has(NO, NO_PHRASES) -> ConfirmAnswer.DENY
            namesAlternate -> ConfirmAnswer.ALTERNATE
            has(ALWAYS, ALWAYS_PHRASES) -> ConfirmAnswer.ALWAYS
            has(YES, YES_PHRASES) -> ConfirmAnswer.ALLOW
            alternate != null && has(USUAL, USUAL_PHRASES) -> ConfirmAnswer.ALLOW
            else -> null
        }
    }

    /** Lowercase, curly apostrophes made straight, and anything but letters, digits, `'` and `-` made a space. */
    private fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)
        .lowercase(Locale.ROOT)
        .replace('’', '\'')
        .replace(Regex("[^\\p{L}\\p{N}'\\-]+"), " ")
        .trim()
}

// ── Phone actions ──────────────────────────────────────────────────────────────────────────────

enum class MediaCommand(val wire: String) {
    PLAY("play"),
    PAUSE("pause"),
    NEXT("next"),
    PREVIOUS("previous"),
}

/** How a call or a message goes: the phone's own line (a call, an SMS) or WhatsApp. */
enum class Via(val wire: String) {
    PHONE("phone"),
    WHATSAPP("whatsapp"),
    ;

    companion object {
        /** "phone", "sms" and "text" are the phone's line; null for anything else. */
        fun parse(text: String): Via? = when (text.trim().lowercase(Locale.ROOT)) {
            "phone", "sms", "text", "call", "line" -> PHONE
            "whatsapp" -> WHATSAPP
            else -> null
        }
    }
}

/** What [PhoneAction.ScreenAct] does on the screen. */
enum class ScreenGesture(val wire: String) {
    TAP("tap"),
    TYPE("type"),
    SCROLL_DOWN("scroll_down"),
    SCROLL_UP("scroll_up"),
    BACK("back"),
    HOME("home"),
}

/** What Claude asked the phone to do (PROTOCOL.md §1.8 `action`), with its arguments checked. */
sealed interface PhoneAction {
    data class FindContact(val query: String) : PhoneAction

    /** [to] is a contact's name or a number; [via] null: the user is asked when both ways work. */
    data class Call(val to: String, val via: Via? = null) : PhoneAction

    data class SendText(val to: String, val message: String, val via: Via? = null) : PhoneAction

    /** An app on the phone, by the name the user said. */
    data class OpenApp(val name: String) : PhoneAction

    /** A song, an artist, an album or a playlist, found and played in a music app ([app]: which one, by name). */
    data class PlayMusic(val query: String, val app: String?) : PhoneAction

    /** A photo with the glasses (the phone's camera without them), saved in the gallery. */
    data object TakePhoto : PhoneAction

    /** [start] a recording that stops by itself after [seconds], or stop the one going on. */
    data class RecordVideo(val start: Boolean, val seconds: Int) : PhoneAction

    data object ReadScreen : PhoneAction

    /** [element]: a number from the last [ReadScreen]; [text] for [ScreenGesture.TYPE]. */
    data class ScreenAct(val gesture: ScreenGesture, val element: Int?, val text: String?) : PhoneAction

    /** Screen control off (some banking apps refuse to open while it is on), or on again. */
    data class SwitchScreenControl(val on: Boolean) : PhoneAction

    /** [atMs]: when, on the phone's clock; [at] the same, for the words. */
    data class SetReminder(val text: String, val atMs: Long, val at: LocalDateTime) : PhoneAction

    data class Media(val command: MediaCommand) : PhoneAction

    data class ListMessages(val app: String?) : PhoneAction

    data class ReplyMessage(val messageId: String, val text: String) : PhoneAction

    /** A note for Claude's [Memory], kept across sessions. */
    data class Remember(val note: String) : PhoneAction

    /** A note to take out of Claude's [Memory]: its words, or a part of them. */
    data class Forget(val note: String) : PhoneAction

    /** The action, or why it cannot run (the text goes back to Claude). */
    sealed interface Parsed {
        data class Ok(val action: PhoneAction) : Parsed

        data class Invalid(val reason: String) : Parsed
    }

    companion object {
        /** The longest reminder ahead: a year. */
        private const val MAX_REMINDER_MINUTES = 366L * 24 * 60

        /** A video stops by itself after this unless asked for another length. */
        const val DEFAULT_VIDEO_SECONDS = 60

        /** The longest video: the glasses' battery and the phone's storage. */
        const val MAX_VIDEO_SECONDS = 600

        fun parse(name: String, args: Map<String, String>, now: ZonedDateTime): Parsed {
            fun arg(key: String) = args[key]?.trim()?.takeIf(String::isNotEmpty)
            fun missing(key: String) = Parsed.Invalid("missing '$key'")
            fun via(): Via? = arg("via")?.let { Via.parse(it) }
            if (arg("via") != null && via() == null) return Parsed.Invalid("'via' is \"phone\" or \"whatsapp\"")
            return when (name) {
                Assistant.FIND_CONTACT -> arg("query")?.let { Parsed.Ok(FindContact(it)) } ?: missing("query")
                Assistant.CALL -> arg("to")?.let { Parsed.Ok(Call(it, via())) } ?: missing("to")
                Assistant.SEND_TEXT -> {
                    val to = arg("to") ?: return missing("to")
                    val message = arg("message") ?: return missing("message")
                    Parsed.Ok(SendText(to, message, via()))
                }
                Assistant.OPEN_APP -> arg("name")?.let { Parsed.Ok(OpenApp(it)) } ?: missing("name")
                Assistant.PLAY_MUSIC -> arg("query")?.let { Parsed.Ok(PlayMusic(it, arg("app"))) } ?: missing("query")
                Assistant.TAKE_PHOTO -> Parsed.Ok(TakePhoto)
                Assistant.RECORD_VIDEO -> when (arg("command")?.lowercase(Locale.ROOT)) {
                    "start" -> {
                        val seconds = arg("seconds")?.let { it.toDoubleOrNull() ?: return Parsed.Invalid("'seconds' is not a number") }
                        if (seconds != null && (seconds < 1 || seconds > MAX_VIDEO_SECONDS)) {
                            return Parsed.Invalid("'seconds' must be from 1 to $MAX_VIDEO_SECONDS")
                        }
                        Parsed.Ok(RecordVideo(start = true, seconds = seconds?.toInt() ?: DEFAULT_VIDEO_SECONDS))
                    }
                    "stop" -> Parsed.Ok(RecordVideo(start = false, seconds = 0))
                    else -> Parsed.Invalid("'command' is \"start\" or \"stop\"")
                }
                Assistant.READ_SCREEN -> Parsed.Ok(ReadScreen)
                Assistant.SCREEN_CONTROL -> when (arg("state")?.lowercase(Locale.ROOT)) {
                    "on" -> Parsed.Ok(SwitchScreenControl(on = true))
                    "off" -> Parsed.Ok(SwitchScreenControl(on = false))
                    else -> Parsed.Invalid("'state' is \"on\" or \"off\"")
                }
                Assistant.REMEMBER -> arg("note")?.let { Parsed.Ok(Remember(it)) } ?: missing("note")
                Assistant.FORGET -> arg("note")?.let { Parsed.Ok(Forget(it)) } ?: missing("note")
                Assistant.SCREEN_ACTION -> {
                    val wire = arg("action")?.lowercase(Locale.ROOT)
                    val gesture = ScreenGesture.entries.firstOrNull { it.wire == wire }
                        ?: return Parsed.Invalid("'action' is one of ${ScreenGesture.entries.joinToString(", ") { it.wire }}")
                    val element = arg("element")?.let { it.toDoubleOrNull()?.toInt() ?: return Parsed.Invalid("'element' is a number from read_screen") }
                    val text = args["text"]?.takeIf(String::isNotEmpty)
                    when {
                        (gesture == ScreenGesture.TAP || gesture == ScreenGesture.TYPE) && element == null -> missing("element")
                        gesture == ScreenGesture.TYPE && text == null -> missing("text")
                        else -> Parsed.Ok(ScreenAct(gesture, element, text))
                    }
                }
                Assistant.SET_REMINDER -> {
                    val text = arg("text") ?: return missing("text")
                    when (val at = reminderTime(arg("in_minutes"), arg("at"), now)) {
                        is ReminderTime.At -> Parsed.Ok(SetReminder(text, at.time.toInstant().toEpochMilli(), at.time.toLocalDateTime()))
                        is ReminderTime.Invalid -> Parsed.Invalid(at.reason)
                    }
                }
                Assistant.MEDIA -> {
                    val command = arg("command")?.lowercase(Locale.ROOT)
                    MediaCommand.entries.firstOrNull { it.wire == command }?.let { Parsed.Ok(Media(it)) }
                        ?: Parsed.Invalid("'command' is one of play, pause, next, previous")
                }
                Assistant.LIST_MESSAGES -> Parsed.Ok(ListMessages(arg("app")))
                Assistant.REPLY_MESSAGE -> {
                    val id = arg("message_id") ?: return missing("message_id")
                    val text = arg("text") ?: return missing("text")
                    Parsed.Ok(ReplyMessage(id, text))
                }
                else -> Parsed.Invalid("this phone has no '$name' action")
            }
        }

        private sealed interface ReminderTime {
            data class At(val time: ZonedDateTime) : ReminderTime

            data class Invalid(val reason: String) : ReminderTime
        }

        /** `in_minutes`, or `at` as "HH:MM" (the next one) or "YYYY-MM-DDTHH:MM", in the phone's time zone. */
        private fun reminderTime(inMinutes: String?, at: String?, now: ZonedDateTime): ReminderTime {
            if (inMinutes != null) {
                val minutes = inMinutes.toDoubleOrNull() ?: return ReminderTime.Invalid("'in_minutes' is not a number")
                if (minutes < 1 || minutes > MAX_REMINDER_MINUTES) return ReminderTime.Invalid("'in_minutes' must be from 1 to $MAX_REMINDER_MINUTES")
                return ReminderTime.At(now.plusSeconds((minutes * 60).toLong()).withNano(0))
            }
            if (at == null) return ReminderTime.Invalid("give 'in_minutes' or 'at'")
            val time = try {
                if ('T' in at || at.length > 8) {
                    LocalDateTime.parse(at.replace(' ', 'T').take(19).let { if (it.length == 16) "$it:00" else it }).atZone(now.zone)
                } else {
                    val clock = LocalTime.parse(if (at.length == 4) "0$at" else at)
                    val today = now.toLocalDate().atTime(clock).atZone(now.zone)
                    if (today.isAfter(now)) today else LocalDate.from(now).plusDays(1).atTime(clock).atZone(now.zone)
                }
            } catch (e: DateTimeParseException) {
                return ReminderTime.Invalid("'at' is \"HH:MM\" or \"YYYY-MM-DDTHH:MM\"")
            }
            if (!time.isAfter(now)) return ReminderTime.Invalid("that time has passed")
            if (time.isAfter(now.plusMinutes(MAX_REMINDER_MINUTES))) return ReminderTime.Invalid("that is more than a year away")
            return ReminderTime.At(time.withNano(0))
        }

        /** "Mon 8 Dec at 09:00", or "today at 17:30", "tomorrow at 07:00". */
        fun describe(at: LocalDateTime, today: LocalDate): String {
            val day = when (at.toLocalDate()) {
                today -> "today"
                today.plusDays(1) -> "tomorrow"
                else -> at.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH))
            }
            return "$day at ${at.format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))}"
        }
    }
}

/** A phone number as dialled: digits with an optional leading `+`, and the usual separators. */
object PhoneNumbers {
    private val SEPARATORS = Regex("[\\s\\-.()/]")
    private val NUMBER = Regex("\\+?\\d{3,15}")

    /** The digits to dial, or null when [text] is not a number (then it is a contact's name). */
    fun dialable(text: String): String? = text.trim().replace(SEPARATORS, "").takeIf { NUMBER.matches(it) }
}

data class ContactPhone(val number: String, val label: String)

data class Contact(
    val name: String,
    val phones: List<ContactPhone>,
    val emails: List<String>,
    /** The phone's own id for the contact (Android's contact id), to find their WhatsApp. */
    val id: String? = null,
    /** WhatsApp knows them: they can be called and written to there. */
    val whatsApp: Boolean = false,
) {
    /** The number to call or text: the mobile one, or the first. */
    val bestPhone: ContactPhone? get() = phones.firstOrNull { it.label == "mobile" } ?: phones.firstOrNull()

    /** One line for Claude: "Sara Alaoui: mobile +212 600 000000; sara@example.com (on WhatsApp)". */
    fun line(): String = buildString {
        append(name)
        val details = phones.map { "${it.label} ${it.number}" } + emails
        if (details.isNotEmpty()) append(": ").append(details.joinToString("; "))
        if (whatsApp) append(" (on WhatsApp)")
    }
}

/** What came of a phone action: [text] goes back to Claude as the tool's result. */
data class ActionOutcome(val ok: Boolean, val text: String)

/** The phone's own abilities, for the assistant's tools. Android: Contacts, Telecom, SMS, alarms, media keys. */
interface PhoneActions {
    /** Contacts whose name contains [query], at most [limit]. Needs [AppPermission.CONTACTS]. */
    suspend fun findContacts(query: String, limit: Int = 5): List<Contact>

    /** The contact a number belongs to, so they are named rather than read out; null when none. */
    suspend fun contactForNumber(number: String): Contact?

    /** Places the call at once. Needs [AppPermission.CALL_PHONE]. */
    suspend fun call(number: String): ActionOutcome

    /** A WhatsApp voice call to [contact] ([Contact.whatsApp]); WhatsApp opens its call screen. */
    suspend fun callOnWhatsApp(contact: Contact, appVisible: Boolean): ActionOutcome

    /** Sends the text from the default SIM. Needs [AppPermission.SMS]. */
    suspend fun sendText(number: String, message: String): ActionOutcome

    /** Opens WhatsApp's chat with [number], [message] written in its box and not sent. */
    suspend fun writeOnWhatsApp(number: String, message: String, appVisible: Boolean): ActionOutcome

    /** A notification with a sound at [atMs]; kept across a restart of the phone. */
    suspend fun setReminder(atMs: Long, text: String): ActionOutcome

    /** Reminders ring on time only with Android's "Alarms and reminders" access (Android 12+). */
    fun remindersExact(): Boolean

    fun media(command: MediaCommand): ActionOutcome
}

// ── Messages from other apps (Android only) ───────────────────────────────────────────────────

/** A message app whose notifications the assistant may read and answer. */
data class MessagingApp(val packageName: String, val name: String)

object MessagingApps {
    val ALL = listOf(
        MessagingApp("com.whatsapp", "WhatsApp"),
        MessagingApp("com.whatsapp.w4b", "WhatsApp Business"),
        MessagingApp("com.instagram.android", "Instagram"),
        MessagingApp("com.facebook.orca", "Messenger"),
        MessagingApp("org.telegram.messenger", "Telegram"),
        MessagingApp("org.thoughtcrime.securesms", "Signal"),
        MessagingApp("com.google.android.apps.messaging", "Messages"),
        MessagingApp("com.samsung.android.messaging", "Samsung Messages"),
        MessagingApp("com.snapchat.android", "Snapchat"),
        MessagingApp("com.discord", "Discord"),
        MessagingApp("com.Slack", "Slack"),
        MessagingApp("com.linkedin.android", "LinkedIn"),
    )

    fun named(packageName: String): MessagingApp? = ALL.firstOrNull { it.packageName == packageName }
}

/** A message that arrived as a notification. [id] is the phone's own, given to Claude as `message_id`. */
data class PhoneMessage(
    val id: String,
    val app: MessagingApp,
    val sender: String,
    /** The group's or thread's name when it is not just the sender. */
    val conversation: String?,
    val text: String,
    val timeMs: Long,
    /** The notification has a reply field. */
    val canReply: Boolean,
) {
    /** One line for Claude: `[m3] WhatsApp, Ali in "Family", 14:02: are you coming?`. */
    fun line(clockText: String): String {
        val where = conversation?.takeIf { it != sender }?.let { " in \"$it\"" }.orEmpty()
        val reply = if (canReply) "" else " (no reply from the phone)"
        return "[message_id $id] ${app.name}, $sender$where, $clockText: $text$reply"
    }

    fun toNotice(): Notice = Notice(id, app.name, sender, text, conversation?.takeIf { it != sender })
}

/** The notifications of [MessagingApps], read with Android's notification access. */
interface MessageFeed {
    /** The user gave Noxi Vision notification access, and the listener runs. */
    val connected: StateFlow<Boolean>

    /** Each new message, once. */
    val incoming: Flow<PhoneMessage>

    /** Recent messages, newest first; only [appName]'s when given (matched loosely: "insta" finds Instagram). */
    fun recent(appName: String? = null, limit: Int = 15): List<PhoneMessage>

    fun find(id: String): PhoneMessage?

    /** Answers through the notification's own reply field. */
    suspend fun reply(id: String, text: String): ActionOutcome
}

/** Shows a confirmation as a notification while the app is away, with Allow and Cancel buttons. */
interface ConfirmAlerts {
    fun show(confirmation: Confirmation)

    fun cancel(id: String)
}

// ── This phone's key (channel/devices.ts) ──────────────────────────────────────────────────────

/** The phone's own key pair, made once and kept in its secure hardware (Android Keystore). */
interface DeviceKey {
    /** The public key, DER SubjectPublicKeyInfo; null when the phone cannot keep a key. */
    fun publicKey(): ByteArray?

    /** ECDSA P-256 over SHA-256, DER; null when it fails. */
    fun sign(data: ByteArray): ByteArray?

    /** The phone's name, shown by `noxivision.sh devices`. */
    val name: String
}

/** What the phone signs, byte for byte the same as the server's `signedText` (channel/devices.ts). */
object DeviceSignature {
    private const val VERSION = "noxivision-device-v1"

    fun text(deviceId: String, timeMs: Long, method: String, path: String): String =
        "$VERSION\n$deviceId\n$timeMs\n${method.uppercase(Locale.ROOT)}\n$path"

    /** The first 32 hex digits of SHA-256 over the public key. */
    fun deviceId(spki: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(spki).joinToString("") { "%02x".format(it) }.take(32)
}

// ── Settings ───────────────────────────────────────────────────────────────────────────────────

/** The assistant, in Settings. */
data class AssistantSettings(
    /** New messages from [MessagingApps] are passed to Claude, who reads them out. Off until the user turns it on. */
    val announceMessages: Boolean = false,
    /** Apps whose messages are not read out (package names); the others are. */
    val mutedApps: Set<String> = emptySet(),
    /** Tools that read, answered "Always allow": their prompts are allowed without asking. */
    val alwaysAllowed: Set<String> = emptySet(),
    /** What the user asked Claude to remember, oldest first ([Memory]). */
    val memory: List<String> = emptyList(),
)
