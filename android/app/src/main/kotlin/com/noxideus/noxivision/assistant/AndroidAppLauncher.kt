package com.noxideus.noxivision.assistant

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.provider.MediaStore
import android.util.Log
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.AppLauncher
import com.noxideus.noxivision.core.model.AppNames
import com.noxideus.noxivision.platform.ActivityStarter
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Apps by name for the assistant (open_app, play_music; ARCHITECTURE.md §6.8): the launcher's apps
 * by their labels, and music through Android's "play from search", which music apps answer by
 * finding the song, the artist or the playlist and playing it, as for a voice assistant.
 */
@Singleton
class AndroidAppLauncher @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val starter: ActivityStarter,
) : AppLauncher {

    override fun open(name: String, appVisible: Boolean): ActionOutcome {
        val apps = launcherApps()
        val label = AppNames.best(name, apps.keys)
            ?: return ActionOutcome(false, "No app called \"$name\" on the phone.")
        val intent = context.packageManager.getLaunchIntentForPackage(apps.getValue(label))
            ?: return ActionOutcome(false, "$label cannot be opened.")
        starter.start(intent, appVisible)?.let { return ActionOutcome(false, it) }
        Log.d(TAG, "app opened")
        return ActionOutcome(true, "$label is open.")
    }

    override fun playMusic(query: String, app: String?, appVisible: Boolean): ActionOutcome {
        val search = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(SearchManager.QUERY, query)
            // Any kind: the app decides whether it is a song, an artist, an album or a playlist.
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
        val players = context.packageManager.queryIntentActivities(search, PackageManager.MATCH_DEFAULT_ONLY)
            .associateBy { it.label() }
        if (players.isEmpty()) return ActionOutcome(false, "No music app on the phone takes a search from other apps.")
        val player: ResolveInfo = if (app != null) {
            AppNames.best(app, players.keys)?.let(players::getValue)
                ?: return ActionOutcome(
                    false,
                    "$app does not take a search from other apps. Open it (open_app), then search in it with read_screen and screen_action. " +
                        "Music apps that do: ${players.keys.sorted().joinToString(", ")}.",
                )
        } else {
            MUSIC_APPS.firstNotNullOfOrNull { wanted -> players.values.firstOrNull { it.activityInfo.packageName == wanted } }
                ?: players.values.first()
        }
        val intent = Intent(search).setClassName(player.activityInfo.packageName, player.activityInfo.name)
        starter.start(intent, appVisible)?.let { return ActionOutcome(false, it) }
        Log.d(TAG, "music searched in ${player.activityInfo.packageName}")
        return ActionOutcome(
            true,
            "Asked ${player.label()} to find and play \"$query\". It plays its best match; if it only shows results, " +
                "read_screen and screen_action can pick one.",
        )
    }

    /** The launcher's apps by label (one package for a label). */
    private fun launcherApps(): Map<String, String> {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return context.packageManager.queryIntentActivities(launcher, 0)
            .filter { it.activityInfo.packageName != context.packageName }
            .associate { it.label() to it.activityInfo.packageName }
    }

    private fun ResolveInfo.label(): String = loadLabel(context.packageManager).toString()

    private companion object {
        const val TAG = "NoxiVision"

        /** The usual music apps first, when the user names none. */
        val MUSIC_APPS = listOf(
            "com.spotify.music",
            "com.google.android.apps.youtube.music",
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
