package com.noxideus.visionclaude.service

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.noxideus.visionclaude.core.model.BackgroundSession
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts and stops [SessionService] for the session (ARCHITECTURE.md §8). [active] is true
 * from the service's `startForeground` until it is destroyed.
 */
@Singleton
class SessionServiceLauncher @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : BackgroundSession {

    private val _active = MutableStateFlow(false)
    override val active: StateFlow<Boolean> = _active.asStateFlow()

    /**
     * What the session wants. The service reads it once it is up: a [stop] can come before the
     * service called `startForeground`, and stopping it then would crash the app.
     */
    @Volatile
    var wanted: Boolean = false
        private set

    override fun start() {
        wanted = true
        SessionNotifications.cancelResume(context)
        val intent = Intent(context, SessionService::class.java).setAction(SessionService.ACTION_START)
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (e: IllegalStateException) {
            // Android 12+ refuses it from the background (ForegroundServiceStartNotAllowedException).
            Log.w(TAG, "session service not started: ${e.message}")
        }
    }

    override fun stop() {
        if (!wanted && !_active.value) return
        wanted = false
        if (_active.value) context.stopService(Intent(context, SessionService::class.java))
    }

    internal fun onRunning(running: Boolean) {
        _active.value = running
    }

    private companion object {
        const val TAG = "VisionClaude"
    }
}
