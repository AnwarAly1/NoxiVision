package com.noxideus.noxivision.core.model

import java.io.FileDescriptor
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.flow.StateFlow

// The assistant's hands on the phone (ARCHITECTURE.md §6.8): apps opened by name, photos and
// videos from the glasses into the gallery, and the screen read and acted on. Android only for the
// screen; iOS opens a few apps by their links and saves the glasses' photos.

// ── Apps ───────────────────────────────────────────────────────────────────────────────────────

/** Apps on the phone, opened by the name the user says. */
interface AppLauncher {
    /** Opens the app whose name matches [name] best; the outcome names it, or the close names when none matches. */
    fun open(name: String, appVisible: Boolean): ActionOutcome

    /**
     * Asks a music app to find [query] and play it (Android's "play from search", as an assistant
     * does): [app] by name, else the one the user uses for music.
     */
    fun playMusic(query: String, app: String?, appVisible: Boolean): ActionOutcome
}

/** Matching a spoken app name to the apps' own names. */
object AppNames {
    /** "my gmail app", "Gmail", "g mail" all give "gmail". */
    fun key(name: String): String = Normalizer.normalize(name, Normalizer.Form.NFKD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("\\b(my|the|app|application|appli|l'appli|open)\\b"), " ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), "")

    /**
     * The best of [labels] for [spoken]: the same name, then one that starts with it, then one that
     * contains it, the shortest first ("Maps" finds "Maps" before "Maps Go"). Null when none does.
     */
    fun best(spoken: String, labels: Collection<String>): String? {
        val wanted = key(spoken)
        if (wanted.isEmpty()) return null
        val keyed = labels.map { it to key(it) }.filter { it.second.isNotEmpty() }
        return keyed.filter { it.second == wanted }.minByOrNull { it.first.length }?.first
            ?: keyed.filter { it.second.startsWith(wanted) }.minByOrNull { it.second.length }?.first
            ?: keyed.filter { wanted.length >= MIN_CONTAINED && wanted in it.second }.minByOrNull { it.second.length }?.first
            ?: keyed.filter { it.second.length >= MIN_CONTAINED && it.second in wanted }.maxByOrNull { it.second.length }?.first
    }

    /** "ma" is in too many names to mean one. */
    private const val MIN_CONTAINED = 3
}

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
