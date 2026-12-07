package com.noxideus.noxivision.core.model

import java.io.FileDescriptor
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.flow.StateFlow

// The assistant's hands on the phone (ARCHITECTURE.md §6.8): apps opened by name, photos and
// videos from the glasses into the gallery, and the screen read and acted on. Android only for the
// screen; iOS opens a few apps by their links and saves the glasses' photos.

// ── Apps ───────────────────────────────────────────────────────────────────────────────────────

/** An app on the phone, by the names the user and Claude give it. */
data class InstalledApp(
    /** Its name under its icon ("WA Business"). */
    val label: String,
    val packageName: String,
    /** The names people say for it, when they differ from [label] ("WhatsApp Business"). */
    val aliases: List<String> = emptyList(),
    /** A music app that takes a search from other apps (play_music). */
    val music: Boolean = false,
)

/** The app a name means: one, several equally (the user picks), or none. */
sealed interface AppMatch {
    data class One(val app: InstalledApp) : AppMatch

    data class Several(val apps: List<InstalledApp>) : AppMatch

    data object None : AppMatch
}

/**
 * Apps on the phone: the list Claude is given (so it names them as they are), opened by name, and
 * music asked of a music app.
 */
interface AppLauncher {
    /** The phone's apps, kept up to date as apps are installed and removed. Empty until first read. */
    val apps: StateFlow<List<InstalledApp>>

    /** The phone's make and model, for Claude ("Google Pixel 9, Android 17"). */
    val phoneName: String

    /** Opens the app [name] means; when several could be meant, or none, it says which there are. */
    suspend fun open(name: String, appVisible: Boolean): ActionOutcome

    /**
     * Finds [query] in a music app and plays it, as an assistant does: [app] by name, else the
     * usual one. The outcome says what plays, when the phone can tell.
     */
    suspend fun playMusic(query: String, app: String?, appVisible: Boolean): ActionOutcome
}

/**
 * Matching a name to the phone's apps. Every word said must be in the app's name, so "WhatsApp
 * Business" is never "WhatsApp" and "YouTube Music" never "YouTube"; an app's other names count
 * ([KnownApps]), and "YT", "WA", "insta" are said for the full words.
 */
object AppNames {
    /** "my gmail app", "Gmail", "g mail" all give "gmail". */
    fun key(name: String): String = words(name).joinToString("")

    /** The name's words, lowercased, without accents or "my … app", short forms written out. */
    fun words(name: String): List<String> = Normalizer.normalize(name, Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.isNotEmpty() && it !in FILLERS }
        .map { SHORT_FORMS[it] ?: it }

    /**
     * The app [spoken] means among [apps]. An app's own name counts a little more than its other
     * names, and the fewer words it has beyond those said, the better. Two apps as good: [AppMatch.Several].
     */
    fun match(spoken: String, apps: Collection<InstalledApp>): AppMatch {
        apps.firstOrNull { it.packageName.equals(spoken.trim(), ignoreCase = true) }?.let { return AppMatch.One(it) }
        val said = words(spoken)
        if (said.isEmpty()) return AppMatch.None
        val scored = apps.mapNotNull { app ->
            val score = (listOf(app.label to 0) + app.aliases.map { it to ALIAS_PENALTY })
                .mapNotNull { (name, penalty) -> score(said, words(name))?.minus(penalty) }
                .maxOrNull()
            score?.let { app to it }
        }
        val top = scored.maxOfOrNull { it.second } ?: return AppMatch.None
        val best = scored.filter { it.second == top }.map { it.first }.distinctBy { it.packageName }
        return if (best.size == 1) AppMatch.One(best[0]) else AppMatch.Several(best.sortedBy { it.label })
    }

    /** How well [name] is what was [said], or null when it is not. */
    private fun score(said: List<String>, name: List<String>): Int? {
        if (name.isEmpty()) return null
        if (said.joinToString("") == name.joinToString("")) return EXACT
        val unused = name.toMutableList()
        var fuzzy = 0
        for (word in said) {
            val found = unused.firstOrNull { it == word }
                ?: unused.firstOrNull { word.length >= MIN_PREFIX && it.startsWith(word) }
                ?: unused.firstOrNull { close(word, it) }?.also { fuzzy++ }
            if (found != null) unused.remove(found) else return inside(said, name)
        }
        return ALL_SAID - EXTRA_WORD * unused.size - FUZZY * fuzzy
    }

    /** The name is a part of what was said ("Maps" in "Maps directions"): weaker than any match of all. */
    private fun inside(said: List<String>, name: List<String>): Int? =
        if (name.all { it in said }) NAME_INSIDE - EXTRA_WORD * (said.size - name.size) else null

    /** A word misheard by a letter or two ("advanced" for "revanced"). */
    private fun close(a: String, b: String): Boolean {
        val longest = maxOf(a.length, b.length)
        if (minOf(a.length, b.length) < MIN_FUZZY) return false
        return editDistance(a, b) <= if (longest >= LONG_WORD) 2 else 1
    }

    private fun editDistance(a: String, b: String): Int {
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            }
            previous = current
        }
        return previous[b.length]
    }

    private val FILLERS = setOf("my", "the", "app", "application", "appli", "open", "l")
    private val SHORT_FORMS = mapOf(
        "yt" to "youtube", "wa" to "whatsapp", "fb" to "facebook", "ig" to "instagram", "insta" to "instagram",
        "msg" to "messages", "msgs" to "messages",
    )
    private const val EXACT = 100
    private const val ALL_SAID = 80
    private const val NAME_INSIDE = 40
    private const val EXTRA_WORD = 5
    private const val FUZZY = 3
    private const val ALIAS_PENALTY = 2
    private const val MIN_PREFIX = 3
    private const val MIN_FUZZY = 5
    private const val LONG_WORD = 7
}

/** The names people say for well-known apps whose icon says something else, by package. */
object KnownApps {
    private val NAMES = mapOf(
        "com.whatsapp.w4b" to listOf("WhatsApp Business"),
        "com.google.android.apps.youtube.music" to listOf("YouTube Music"),
        "app.revanced.android.apps.youtube.music" to listOf("YouTube Music", "YouTube Music ReVanced"),
        "com.google.android.youtube" to listOf("YouTube"),
        "app.revanced.android.youtube" to listOf("YouTube", "YouTube ReVanced"),
        "com.google.android.gm" to listOf("Gmail"),
        "com.twitter.android" to listOf("X", "Twitter"),
        "com.facebook.orca" to listOf("Messenger"),
        "com.facebook.stella" to listOf("Meta AI", "Meta View"),
        "com.google.android.apps.maps" to listOf("Google Maps"),
        "com.android.chrome" to listOf("Chrome"),
        "com.sec.android.app.sbrowser" to listOf("Samsung Internet"),
        "com.google.android.apps.photos" to listOf("Google Photos"),
        "com.samsung.android.messaging" to listOf("Samsung Messages"),
        "com.google.android.apps.messaging" to listOf("Google Messages"),
        "com.android.vending" to listOf("Play Store"),
        "com.sec.android.app.clockpackage" to listOf("Alarm"),
        "com.google.android.calendar" to listOf("Google Calendar"),
        "com.samsung.android.calendar" to listOf("Samsung Calendar"),
        "com.samsung.android.app.notes" to listOf("Samsung Notes"),
    )

    /** [packageName]'s other names, without those [label] already says. */
    fun aliases(packageName: String, label: String): List<String> =
        NAMES[packageName].orEmpty().filter { AppNames.key(it) != AppNames.key(label) }
}

// ── Memory ─────────────────────────────────────────────────────────────────────────────────────

/**
 * What the user asked Claude to remember (remember, forget): notes kept on the phone, given to
 * Claude in every session, and listed in Settings → Assistant, where the user can delete them.
 */
object Memory {
    const val MAX_NOTES = 60
    const val MAX_CHARS = 300

    /** The notes after a change, and what to tell Claude; or why nothing changed. */
    sealed interface Change {
        data class Done(val notes: List<String>, val text: String) : Change

        data class Refused(val text: String) : Change
    }

    fun remember(notes: List<String>, note: String): Change {
        val clean = note.trim().replace(Regex("\\s+"), " ")
        return when {
            clean.isEmpty() -> Change.Refused("Nothing to remember.")
            clean.length > MAX_CHARS -> Change.Refused("Too long to remember: say it in one sentence (at most $MAX_CHARS characters).")
            notes.any { it.equals(clean, ignoreCase = true) } -> Change.Done(notes, "Already remembered.\n${list(notes)}")
            notes.size >= MAX_NOTES -> Change.Refused("Memory is full ($MAX_NOTES notes): forget one first.\n${list(notes)}")
            else -> (notes + clean).let { Change.Done(it, "Remembered.\n${list(it)}") }
        }
    }

    /** Forgets the note [note] is, or the one it is part of; several: none, and Claude asks which. */
    fun forget(notes: List<String>, note: String): Change {
        val wanted = note.trim()
        if (wanted.isEmpty()) return Change.Refused("Which note? Give its words.")
        val exact = notes.filter { it.equals(wanted, ignoreCase = true) }
        val found = exact.ifEmpty {
            val key = AppNames.key(wanted)
            if (key.length < MIN_PART) emptyList() else notes.filter { AppNames.key(it).contains(key) || key.contains(AppNames.key(it)) }
        }
        return when (found.size) {
            0 -> Change.Refused("No note like that.\n${list(notes)}")
            1 -> (notes - found[0]).let { Change.Done(it, "Forgotten: \"${found[0]}\".\n${list(it)}") }
            else -> Change.Refused("Several notes are like that: ${found.joinToString(" / ") { "\"$it\"" }}. Give the words of one.")
        }
    }

    /** The notes as Claude sees them after a change. */
    fun list(notes: List<String>): String =
        if (notes.isEmpty()) "Memory is empty." else "Memory now:\n" + notes.joinToString("\n") { "- $it" }

    private const val MIN_PART = 4
}

/** The phone as Claude is told about it, again on each change (PROTOCOL.md §1.8, `hello`). */
data class PhoneProfile(
    val device: String,
    val apps: List<InstalledApp>,
    val memory: List<String>,
)

// ── The screen ─────────────────────────────────────────────────────────────────────────────────

/** One thing on the screen that can be acted on, numbered for Claude. */
data class ScreenElement(
    val number: Int,
    /** "button", "field", "switch", "item". */
    val role: String,
    val label: String,
    /** The app whose screen it is, by name. */
    val app: String,
    /** A password field: its text is never read or typed. */
    val secret: Boolean = false,
)

/** The screen as Claude reads it: the app, then its text and numbered elements, one per line. */
data class ScreenReading(val app: String, val text: String)

/**
 * The phone's screen, read and acted on for the user (Android's accessibility service, which the
 * user turns on in Android's settings). The screen goes to Claude only when it asks for it.
 */
interface ScreenControl {
    /** The user turned on Noxi Vision's screen control, and Android runs it. */
    val enabled: StateFlow<Boolean>

    /** What is on the screen now; it numbers the elements for [act]. Null when screen control is off. */
    fun read(): ScreenReading?

    /** Element [number] of the last [read], or null. */
    fun element(number: Int): ScreenElement?

    suspend fun act(gesture: ScreenGesture, element: Int?, text: String?): ActionOutcome

    /** Presses Send in the WhatsApp chat on the screen; it waits a moment for the chat to open. */
    suspend fun pressWhatsAppSend(): ActionOutcome

    /**
     * The app may turn screen control back on by itself: Android's secure-settings permission was
     * granted to it once over USB. Without it only the user can, in Android's settings.
     */
    fun canTurnOn(): Boolean = false

    /**
     * Turns screen control on or off for real, so an app that refuses to run beside it (a bank)
     * sees it off. Off always works; on needs [canTurnOn]. True when it is done.
     */
    fun turn(on: Boolean): Boolean = false
}

/** Words on buttons whose press reaches other people, spends money or cannot be undone. */
object ScreenWords {
    private val CONSEQUENTIAL = setOf(
        "send", "post", "publish", "share", "reply", "comment", "tweet", "call", "dial", "pay", "buy",
        "purchase", "order", "checkout", "subscribe", "book", "transfer", "confirm", "submit", "delete",
        "remove", "erase", "uninstall", "accept", "decline", "block", "report", "unfollow", "leave", "sign",
        "envoyer", "envoie", "publier", "partager", "répondre", "repondre", "appeler", "payer", "acheter",
        "commander", "confirmer", "valider", "supprimer", "effacer", "bloquer", "signaler", "virement",
        "enviar", "pagar", "comprar", "borrar", "eliminar", "senden", "kaufen", "bezahlen", "löschen",
        "إرسال", "ارسال", "أرسل", "ارسل", "نشر", "مشاركة", "اتصال", "دفع", "شراء", "حذف", "تأكيد",
    )

    /** True when a press on [label] should be confirmed by the user first. */
    fun isConsequential(label: String): Boolean {
        val words = Normalizer.normalize(label, Normalizer.Form.NFC).lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter(String::isNotEmpty)
        return words.any { it in CONSEQUENTIAL }
    }
}

// ── Photos and videos ──────────────────────────────────────────────────────────────────────────

sealed interface PhotoCapture {
    /** The glasses' photo: JPEG or HEIC bytes. */
    class Taken(val bytes: ByteArray, val mimeType: String) : PhotoCapture

    data class Failed(val reason: String) : PhotoCapture
}

/** The glasses' camera beyond its frames: a full photo and a recording, while it streams. */
interface GlassesCapture {
    suspend fun capturePhoto(): PhotoCapture

    /** Starts writing the glasses' video into [file] as MP4; false when they do not stream. */
    fun startRecording(file: FileDescriptor): Boolean

    /** Ends the recording, or the one the glasses ended; its length in ms, 0 when nothing was written. */
    suspend fun stopRecording(): Long

    /** A recording is being written. False once the glasses stopped streaming during it. */
    val recording: StateFlow<Boolean>
}

/** A video being written into the gallery, hidden until [publish]. */
interface GalleryVideo {
    val name: String
    val fd: FileDescriptor

    fun publish()

    fun discard()
}

/** The phone's gallery: Pictures/Noxi Vision and Movies/Noxi Vision. */
interface Gallery {
    /** The photo's file name in the gallery, or null when it could not be saved. */
    suspend fun savePhoto(bytes: ByteArray, mimeType: String): String?

    fun newVideo(): GalleryVideo?
}

/** take_photo and record_video. */
interface CameraCapture {
    suspend fun takePhoto(): ActionOutcome

    suspend fun startVideo(seconds: Int): ActionOutcome

    suspend fun stopVideo(): ActionOutcome
}
