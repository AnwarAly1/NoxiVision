package com.noxideus.noxivision.core.model

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Where the phone is, for Claude (ARCHITECTURE.md §6.7, **Δ**: iOS sends no location). Every message
 * carries it while [LocationSettings.shareWithClaude] is on ("With every question", 2026-12-06).
 */
data class Whereabouts(
    val latitude: Double,
    val longitude: Double,
    /** Metres; null when the fix has none. */
    val accuracyM: Float? = null,
    /** Metres per second; null when unknown. */
    val speedMps: Float? = null,
    /** Degrees clockwise from north; null when unknown. */
    val bearingDeg: Float? = null,
    /** The street address the phone's geocoder gave, or null (offline, or no answer in time). */
    val address: String? = null,
    /** How old the fix was when the message went. */
    val ageMs: Long = 0,
) {
    /**
     * The line that goes to Claude in front of the user's words ([wireText]): the address, the
     * coordinates and how precise they are; the speed and heading when moving; the age when old.
     */
    fun wireLine(): String {
        val coordinates = String.format(Locale.ROOT, "%.5f, %.5f", latitude, longitude) + accuracyM?.let { ", ±${distance(it)}" }.orEmpty()
        val place = address?.let { "$it ($coordinates)" } ?: coordinates
        val moving = speedMps?.takeIf { it >= MOVING_MPS }?.let { speed ->
            ", moving at ${(speed * 3.6f).roundToInt()} km/h" + bearingDeg?.let { " heading ${compassPoint(it)}" }.orEmpty()
        }.orEmpty()
        val old = if (ageMs >= OLD_MS) ", ${ageMs / 60_000} min ago" else ""
        return "[User's location: $place$moving$old]"
    }

    private fun distance(metres: Float): String =
        if (metres < 1_000f) "${metres.roundToInt()} m" else "${(metres / 1_000f).roundToInt()} km"

    companion object {
        /** Walking pace and over (5.4 km/h); slower is standing, or GPS drift. */
        const val MOVING_MPS = 1.5f

        /** A fix this old says so. */
        const val OLD_MS = 2 * 60_000L

        private val POINTS = listOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")

        fun compassPoint(bearingDeg: Float): String {
            val normalized = ((bearingDeg % 360f) + 360f) % 360f
            return POINTS[((normalized + 22.5f) / 45f).toInt() % POINTS.size]
        }
    }
}

/** Where the phone is, found on demand. Implemented with Android's LocationManager in the app. */
interface LocationSource {
    /** A message may go soon: starts finding where the phone is, unless a recent fix will do. */
    fun prepare()

    /**
     * Where the phone is, waiting up to [waitMs] for a fresh fix and its address; the last known
     * fix after that. Null without the permission or any fix.
     */
    suspend fun current(waitMs: Long): Whereabouts?
}

/** Location, in Settings. */
data class LocationSettings(
    /** Every message carries where the phone is. On by default, as the owner chose (2026-12-06). */
    val shareWithClaude: Boolean = true,
    /**
     * The permission was asked for at a Connect tap. Once is enough: after that only Settings
     * asks again, so a "Not now" is not met at every Connect.
     */
    val permissionAsked: Boolean = false,
)

enum class TravelMode { DRIVING, WALKING, CYCLING }

/** Where Claude was asked to take the user, and how. */
data class Trip(val destination: String, val mode: TravelMode = TravelMode.DRIVING)

/** What came of [Navigator.navigate]. */
enum class NavigationStart {
    /** Google Maps opened and navigates. */
    STARTED,

    /** The app was in the background: Android lets it start Maps only from a tap on a notification, now shown. */
    NOTIFIED,

    /** In the background with notifications off: nothing could be shown. */
    BLOCKED,

    /** Google Maps is not installed, or would not start. */
    UNAVAILABLE,
}

/** Turn-by-turn directions in Google Maps, which speaks every turn (2026-12-06: the owner chose Maps). */
interface Navigator {
    /** Google Maps is installed and takes navigation requests. */
    fun isAvailable(): Boolean

    /**
     * True when Android lets the app open Maps while it is in the background ("Appear on top" is
     * allowed for it); otherwise a notification has to be tapped.
     */
    fun canStartFromBackground(): Boolean

    /** Starts navigation to [trip]; [appVisible] says whether Android allows opening Maps at once. */
    fun navigate(trip: Trip, appVisible: Boolean): NavigationStart
}

/**
 * Claude asks for directions with a tag in its reply: `[navigate: <place>]`, or `[navigate walking:
 * <place>]` / `[navigate cycling: <place>]`. The tag is in the text only (PROTOCOL.md §1.3): neither
 * server reads it. The app takes it out before the reply is shown or spoken.
 */
object Directions {
    /** What Claude is told, in front of every message while Google Maps is installed. */
    const val INSTRUCTION = "[Directions: to take the user somewhere, pick the exact destination (a place name with its " +
        "town, or an address; a kind of place such as \"petrol station\" finds the nearest one) and end the reply with " +
        "[navigate: destination], or [navigate walking: destination] or [navigate cycling: destination] when not driving. " +
        "The phone then starts Google Maps turn-by-turn navigation, which speaks every turn, and removes the tag before " +
        "the reply is shown or read. Only when the user wants to go there.]"

    /** A reply's text without its tags, and the trip the last tag asked for. */
    data class Parsed(val text: String, val trip: Trip?)

    private val TAG = Regex(
        """`?\[\s*navigate(?:\s+(driving|walking|cycling))?\s*:\s*([^\]\n]+?)\s*]`?""",
        RegexOption.IGNORE_CASE,
    )
    private val SPACES = Regex("""[ \t]{2,}""")
    private val SPACE_BEFORE_STOP = Regex("""[ \t]+([.,!?;:])""")
    private val QUOTES = charArrayOf('"', '\'', '“', '”', '‘', '’', '«', '»')

    fun parse(reply: String): Parsed {
        val tags = TAG.findAll(reply).toList()
        if (tags.isEmpty()) return Parsed(reply, null)
        var trip: Trip? = null
        for (match in tags) {
            val destination = match.groupValues[2].trim().trim(*QUOTES).trim()
            if (destination.isEmpty()) continue
            val mode = when (match.groupValues[1].lowercase(Locale.ROOT)) {
                "walking" -> TravelMode.WALKING
                "cycling" -> TravelMode.CYCLING
                else -> TravelMode.DRIVING
            }
            trip = Trip(destination, mode)
        }
        val text = reply.replace(TAG, " ")
            .lines()
            .joinToString("\n") { it.replace(SPACES, " ").replace(SPACE_BEFORE_STOP, "$1").trim() }
            .trim()
        return Parsed(text, trip)
    }
}
