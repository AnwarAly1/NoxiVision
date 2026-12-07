package com.noxideus.noxivision.assistant

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What a music app plays, from its media session. Android shows other apps' sessions only to an
 * app with notification access, which Noxi Vision has once "Read new messages" is on; without it
 * the phone cannot tell, and says so.
 */
@Singleton
class NowPlaying @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    /** A player's state: whether it plays, and its song. */
    data class State(val playing: Boolean, val title: String?, val artist: String?) {
        fun song(): String? = title?.let { if (artist.isNullOrBlank()) "\"$it\"" else "\"$it\" by $artist" }
    }

    /** [packageName]'s session now; null when it has none, or the phone cannot see sessions. */
    fun of(packageName: String): State? = controller(packageName)?.let { controller ->
        val metadata = controller.metadata
        State(
            playing = controller.playbackState?.state == PlaybackState.STATE_PLAYING,
            title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
            artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST),
        )
    }

    /** Android shows Noxi Vision the media sessions (notification access). */
    fun visible(): Boolean = sessions() != null

    /** Waits up to [timeoutMs] for [packageName] to play something other than [before]; what plays, or null. */
    suspend fun awaitNew(packageName: String, before: State?, timeoutMs: Long): State? {
        val until = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < until) {
            val now = of(packageName)
            if (now != null && now.playing && (before == null || !before.playing || now.title != before.title)) return now
            delay(POLL_MS)
        }
        return null
    }

    /** Presses play in [packageName]'s session, for a song left paused. */
    fun play(packageName: String) {
        controller(packageName)?.transportControls?.play()
    }

    private fun controller(packageName: String): MediaController? = sessions()?.firstOrNull { it.packageName == packageName }

    private fun sessions(): List<MediaController>? = try {
        context.getSystemService(MediaSessionManager::class.java)
            ?.getActiveSessions(ComponentName(context, MessageListener::class.java))
    } catch (e: SecurityException) {
        null
    }

    private companion object {
        const val POLL_MS = 300L
    }
}
