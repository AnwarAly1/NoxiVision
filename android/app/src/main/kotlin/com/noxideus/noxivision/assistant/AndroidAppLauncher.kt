package com.noxideus.noxivision.assistant

import android.app.SearchManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.AppLauncher
import com.noxideus.noxivision.core.model.AppMatch
import com.noxideus.noxivision.core.model.AppNames
import com.noxideus.noxivision.core.model.ApplicationScope
import com.noxideus.noxivision.core.model.InstalledApp
import com.noxideus.noxivision.core.model.KnownApps
import com.noxideus.noxivision.platform.ActivityStarter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Apps by name for the assistant (open_app, play_music; ARCHITECTURE.md §6.8).
 *
 * The launcher's apps are read once, in the background, and again when an app is installed or
 * removed: Claude is given the list (in `hello`), and open_app finds a name in it at once.
 *
 * Music goes through Android's "play from search", which music apps answer by finding the song,
 * the artist or the playlist and playing it. Some only open (YouTube Music does): then, with screen
 * control on, the phone opens the app's own search for the words and presses its top result. With
 * notification access the phone sees what plays, so Claude is told the song, or that nothing plays.
 */
@Singleton
class AndroidAppLauncher @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val starter: ActivityStarter,
    private val screen: AndroidScreenControl,
    private val nowPlaying: NowPlaying,
    @param:ApplicationScope private val scope: CoroutineScope,
) : AppLauncher {

    private val _apps = MutableStateFlow<List<InstalledApp>>(emptyList())
    override val apps: StateFlow<List<InstalledApp>> = _apps.asStateFlow()

    override val phoneName: String =
        "${Build.MANUFACTURER.replaceFirstChar { it.titlecase(Locale.ROOT) }} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}"

    /** Each app's launcher screen, by package and label (a package may show two icons). */
    @Volatile
    private var screens: Map<Pair<String, String>, ComponentName> = emptyMap()

    /** Music apps whose "play from search" only opened them: straight to their search next time. */
    private val searchOnly = HashSet<String>()

    private var refresh: Job? = null

    init {
        scope.launch { read() }
        val changes = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    // An update sends removed, added and replaced together: read once after them.
                    refresh?.cancel()
                    refresh = scope.launch {
                        delay(REFRESH_DELAY_MS)
                        read()
                    }
                }
            },
            changes,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override suspend fun open(name: String, appVisible: Boolean): ActionOutcome {
        val apps = loaded()
        val app = when (val match = AppNames.match(name, apps)) {
            is AppMatch.One -> match.app
            is AppMatch.Several -> return ActionOutcome(false, "Several apps could be \"$name\": ${match.apps.joinToString(", ") { it.spoken() }}. Ask the user which.")
            AppMatch.None -> return ActionOutcome(false, "No app called \"$name\" on the phone. Its apps are in the [Phone] list you were given.")
        }
        val intent = screens[app.packageName to app.label]
            ?.let { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(it) }
            ?: context.packageManager.getLaunchIntentForPackage(app.packageName)
            ?: return ActionOutcome(false, "${app.label} cannot be opened.")
        starter.start(intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED), appVisible)?.let { return ActionOutcome(false, it) }
        Log.d(TAG, "app opened")
        return ActionOutcome(true, "${app.label} is open.")
    }

    override suspend fun playMusic(query: String, app: String?, appVisible: Boolean): ActionOutcome {
        val players = withContext(Dispatchers.IO) {
            context.packageManager.queryIntentActivities(searchIntent(query), PackageManager.MATCH_DEFAULT_ONLY)
        }.associateBy { it.activityInfo.packageName }
        if (players.isEmpty()) return ActionOutcome(false, "No music app on the phone takes a search from other apps.")
        val known = loaded().filter { it.packageName in players }
        val player: InstalledApp = if (app != null) {
            when (val match = AppNames.match(app, known)) {
                is AppMatch.One -> match.app
                is AppMatch.Several -> return ActionOutcome(false, "Several music apps could be \"$app\": ${match.apps.joinToString(", ") { it.label }}. Ask the user which.")
                AppMatch.None -> return ActionOutcome(
                    false,
                    "$app does not take a search from other apps. Music apps that do: ${known.joinToString(", ") { it.label }}. " +
                        "Otherwise open it (open_app) and search in it with read_screen and screen_action.",
                )
            }
        } else {
            MUSIC_APPS.firstNotNullOfOrNull { wanted -> known.firstOrNull { it.packageName == wanted } } ?: known.firstOrNull()
                ?: return ActionOutcome(false, "No music app on the phone takes a search from other apps.")
        }
        val pkg = player.packageName
        val before = nowPlaying.of(pkg)
        val sees = nowPlaying.visible()

        if (pkg !in searchOnly || !screen.enabled.value) {
            val activity = players.getValue(pkg).activityInfo
            starter.start(searchIntent(query).setClassName(activity.packageName, activity.name), appVisible)?.let { return ActionOutcome(false, it) }
            Log.d(TAG, "music searched in $pkg")
            if (!sees) return unseen(player, query)
            nowPlaying.awaitNew(pkg, before, PLAY_WAIT_MS)?.let { return playing(player, it) }
            searchOnly += pkg
            Log.d(TAG, "music: $pkg did not play from search")
        }
        if (!screen.enabled.value) {
            return ActionOutcome(
                false,
                "${player.label} opened but did not play \"$query\". With screen control on (the app's Settings, Assistant) " +
                    "the phone would pick the top result; the user can tap it.",
            )
        }
        // Its own search, and the top result pressed.
        val search = searchScreen(pkg, query) ?: return ActionOutcome(false, "${player.label} did not play \"$query\" and has no search the phone can open.")
        starter.start(search, appVisible)?.let { return ActionOutcome(false, it) }
        val pressed = screen.pressTopResult(pkg, query)
            ?: return ActionOutcome(false, "${player.label} shows its results for \"$query\", but the phone found no Play button: read_screen and screen_action can pick one.")
        Log.d(TAG, "music: pressed the top result in $pkg")
        if (!sees) return ActionOutcome(true, "Pressed \"$pressed\" in ${player.label}.")
        nowPlaying.awaitNew(pkg, before, PLAY_WAIT_MS)?.let { return playing(player, it) }
        // Some open the song paused.
        nowPlaying.play(pkg)
        nowPlaying.awaitNew(pkg, before, RESUME_WAIT_MS)?.let { return playing(player, it) }
        return ActionOutcome(false, "Pressed \"$pressed\" in ${player.label}, but nothing plays yet: read_screen can check.")
    }

    private fun playing(player: InstalledApp, state: NowPlaying.State) =
        ActionOutcome(true, "Playing ${state.song() ?: "it"} in ${player.label}.")

    private fun unseen(player: InstalledApp, query: String) = ActionOutcome(
        true,
        "Asked ${player.label} to find and play \"$query\". The phone cannot see whether it plays (it needs \"Read new messages\" on " +
            "in the app's Settings, Assistant); if it only shows results, read_screen and screen_action can pick one.",
    )

    /** The app's own results for [query]: YouTube Music by its link, others by Android's search. */
    private fun searchScreen(pkg: String, query: String): Intent? {
        val candidates = buildList {
            if ("youtube.music" in pkg) add(Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/search?q=${Uri.encode(query)}")))
            if (pkg == SPOTIFY) add(Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:${Uri.encode(query)}")))
            add(Intent(Intent.ACTION_SEARCH).putExtra(SearchManager.QUERY, query))
        }
        return candidates.map { it.setPackage(pkg) }.firstOrNull { it.resolveActivity(context.packageManager) != null }
    }

    private fun searchIntent(query: String) = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
        .putExtra(SearchManager.QUERY, query)
        // Any kind: the app decides whether it is a song, an artist, an album or a playlist.
        .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")

    /** The list, read first if it has not been yet. */
    private suspend fun loaded(): List<InstalledApp> =
        _apps.value.ifEmpty { withTimeoutOrNull(LOAD_WAIT_MS) { _apps.first { it.isNotEmpty() } } ?: read() }

    /** The launcher's apps, by label, with their other names and whether they play searched music. */
    private suspend fun read(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val manager = context.packageManager
        val music = manager.queryIntentActivities(searchIntent(""), PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo.packageName }
            .toSet()
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val found = manager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .map { it to it.label() }
            .filter { (_, label) -> label.isNotBlank() }
            .distinctBy { (info, label) -> info.activityInfo.packageName to label }
        screens = found.associate { (info, label) ->
            (info.activityInfo.packageName to label) to ComponentName(info.activityInfo.packageName, info.activityInfo.name)
        }
        val apps = found.map { (info, label) ->
            val pkg = info.activityInfo.packageName
            InstalledApp(label = label, packageName = pkg, aliases = KnownApps.aliases(pkg, label), music = pkg in music)
        }.sortedBy { it.label.lowercase(Locale.ROOT) }
        Log.d(TAG, "apps: ${apps.size} (${apps.count { it.music }} music)")
        _apps.value = apps
        apps
    }

    private fun InstalledApp.spoken(): String = if (aliases.isEmpty()) label else "$label (${aliases.first()})"

    private fun ResolveInfo.label(): String = loadLabel(context.packageManager).toString().trim()

    private companion object {
        const val TAG = "NoxiVision"
        const val SPOTIFY = "com.spotify.music"
        const val REFRESH_DELAY_MS = 1_500L
        const val LOAD_WAIT_MS = 5_000L

        /** A music app plays within a few seconds of the search, or not at all. */
        const val PLAY_WAIT_MS = 6_000L
        const val RESUME_WAIT_MS = 3_000L

        /** The usual music apps first, when the user names none. */
        val MUSIC_APPS = listOf(
            SPOTIFY,
            "com.google.android.apps.youtube.music",
            "app.revanced.android.apps.youtube.music",
            "deezer.android.app",
            "com.anghami",
            "com.apple.android.music",
            "com.amazon.mp3",
            "com.soundcloud.android",
            "com.sec.android.app.music",
            "com.google.android.youtube",
        )
    }
}
