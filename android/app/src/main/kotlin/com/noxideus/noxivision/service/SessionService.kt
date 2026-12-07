package com.noxideus.noxivision.service

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import com.noxideus.noxivision.R
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.TurnState
import com.noxideus.noxivision.core.model.WakeWordState
import com.noxideus.noxivision.core.model.isActive
import com.noxideus.noxivision.core.network.health.ServerKind
import com.noxideus.noxivision.feature.session.SessionController
import com.noxideus.noxivision.feature.session.SessionState
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps the session alive with the screen off or in another app (ARCHITECTURE.md §8, PARITY
 * L7). A foreground service of the types `camera|microphone|connectedDevice|mediaPlayback|location`; each
 * `startForeground` passes only the types whose permission is granted, since Android 14 refuses
 * the others. The session itself stays in [SessionController]; this only holds the process in
 * the foreground and shows the ongoing notification, with Stop.
 *
 * If Android ends the process anyway, it restarts this service with no intent (START_STICKY).
 * Camera and microphone services can't start from the background, so it offers to resume
 * instead, and stops.
 */
@AndroidEntryPoint
class SessionService : Service() {

    @Inject
    lateinit var launcher: SessionServiceLauncher

    /** Lazy: a restart after the process died must not build the session just to stop. */
    @Inject
    lateinit var session: Lazy<SessionController>

    @Inject
    lateinit var permissions: PermissionChecker

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = when (intent?.action) {
        ACTION_START -> {
            if (goForeground() && launcher.wanted) {
                observe()
                START_STICKY
            } else {
                // Stopped before it was up, or Android refused it.
                stopSelf()
                START_NOT_STICKY
            }
        }
        ACTION_STOP -> {
            // The notification's Stop: the session disconnects, and the launcher stops this service.
            Log.d(TAG, "session service: Stop from the notification")
            session.get().disconnect()
            START_NOT_STICKY
        }
        else -> {
            Log.d(TAG, "session service: restarted after the process ended; offering to resume")
            SessionNotifications.showResume(this)
            stopSelf(startId)
            START_NOT_STICKY
        }
    }

    /**
     * The app was swiped away from Recents: the session ends, unless "Hey Claude" is on, which keeps
     * listening with the app closed ([SessionController.onAppClosed]).
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.d(TAG, "session service: task removed")
        session.get().onAppClosed()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        scope.cancel()
        // An update posted just before the stop can reach Android after it removed the service's
        // notification, and would come back as an ongoing one nobody can swipe away. Android
        // runs this cancel after any update still queued.
        SessionNotifications.cancelOngoing(this)
        launcher.onRunning(false)
        Log.d(TAG, "session service: stopped")
        super.onDestroy()
    }

    /** Calls `startForeground` with the granted types; true when the service is in the foreground. */
    private fun goForeground(): Boolean {
        SessionNotifications.ensureChannel(this)
        val types = grantedTypes()
        val started = startForegroundWith(types) || startForegroundWith(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK).also {
            if (it) Log.w(TAG, "session service: in the foreground as media playback only")
        }
        if (started) {
            Log.d(TAG, "session service: in the foreground (types ${Integer.toBinaryString(types)})")
            launcher.onRunning(true)
        }
        return started
    }

    private fun startForegroundWith(types: Int): Boolean = try {
        ServiceCompat.startForeground(this, SessionNotifications.ONGOING_ID, notificationNow(), types)
        true
    } catch (e: RuntimeException) {
        // SecurityException (a type's permission is missing), or Android 12+ refusing the start
        // from the background (ForegroundServiceStartNotAllowedException, an IllegalStateException).
        Log.w(TAG, "session service: startForeground failed: ${e.javaClass.simpleName}: ${e.message}")
        false
    }

    private fun notificationNow() = SessionNotifications.ongoing(this, notice(session.get().state.value))

    /**
     * Media playback always; camera, mic, connected device and location only once their permission
     * is granted. Location lets each message say where the phone is with the screen off (§6.7).
     */
    private fun grantedTypes(): Int {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (permissions.isGranted(AppPermission.CAMERA)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            if (permissions.isGranted(AppPermission.MICROPHONE)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        // Before Android 12 there is no Nearby devices permission (isGranted is then true).
        if (permissions.isGranted(AppPermission.BLUETOOTH)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (permissions.isGranted(AppPermission.LOCATION)) types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        return types
    }

    private fun observe() {
        if (observing?.isActive == true) return
        observing = scope.launch {
            session.get().state
                // Once the session ends, the service stops; "Disconnected" would only race that.
                .filter { it.connection.isActive }
                .map(::notice)
                .distinctUntilChanged()
                .drop(1) // goForeground posted the current one
                .collect { SessionNotifications.update(this@SessionService, it) }
        }
    }

    /** "Connected to the Gateway server" / "Listening · Glasses". */
    private fun notice(state: SessionState): SessionNotice {
        val title = when (state.connection) {
            ConnectionState.Connected -> getString(
                when (state.serverKind) {
                    is ServerKind.Gateway -> R.string.notification_connected_gateway
                    is ServerKind.Channel -> R.string.notification_connected_channel
                    else -> R.string.notification_connected
                },
            )
            is ConnectionState.Connecting, is ConnectionState.Reconnecting -> getString(R.string.notification_connecting)
            else -> getString(R.string.notification_disconnected)
        }
        val turn = when (state.turn) {
            TurnState.READY -> when {
                state.wakeWord == WakeWordState.LISTENING -> R.string.notification_turn_wake
                state.wakeMode && state.heyMetaReady && !state.conversation -> R.string.notification_turn_hey_meta
                else -> R.string.notification_turn_ready
            }
            TurnState.LISTENING -> R.string.notification_turn_listening
            TurnState.THINKING -> R.string.notification_turn_thinking
            TurnState.SPEAKING -> R.string.notification_turn_speaking
            TurnState.DISCONNECTED -> null
        }
        val source = getString(if (state.source == FrameSourceType.GLASSES) R.string.notification_source_glasses else R.string.notification_source_phone)
        val text = turn?.let { getString(R.string.notification_turn_and_source, getString(it), source) } ?: source
        return SessionNotice(title, text)
    }

    companion object {
        const val ACTION_START = "com.noxideus.noxivision.action.START_SESSION_SERVICE"
        const val ACTION_STOP = "com.noxideus.noxivision.action.STOP_SESSION"
        private const val TAG = "NoxiVision"
    }
}
