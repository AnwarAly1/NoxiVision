package com.noxideus.noxivision.service

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.noxideus.noxivision.MainActivity
import com.noxideus.noxivision.R
import com.noxideus.noxivision.core.ui.icon.NoxiIcons

/** What the ongoing notification says. */
internal data class SessionNotice(val title: String, val text: String?)

/**
 * The session's notifications (ARCHITECTURE.md §8): the ongoing one of [SessionService], with
 * Stop, and the one offering to resume after Android ended the process. Both are silent.
 */
internal object SessionNotifications {
    const val ONGOING_ID = 1
    private const val RESUME_ID = 2
    private const val CHANNEL_ID = "session"

    fun ensureChannel(context: Context) {
        NotificationManagerCompat.from(context).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.notification_channel_session))
                .setDescription(context.getString(R.string.notification_channel_session_description))
                .setShowBadge(false)
                .build(),
        )
    }

    fun ongoing(context: Context, notice: SessionNotice): Notification =
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(NoxiIcons.Notification)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            // Nothing private in it (the state and the camera source), so the lock screen shows it
            // in full even when it hides notification contents (ARCHITECTURE.md §8).
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(
                NoxiIcons.Stop,
                context.getString(R.string.notification_action_stop),
                PendingIntent.getService(
                    context,
                    REQUEST_STOP,
                    Intent(context, SessionService::class.java).setAction(SessionService.ACTION_STOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()

    /** Updates the ongoing notification, when notifications are allowed. */
    fun update(context: Context, notice: SessionNotice) {
        if (!allowed(context)) return
        @Suppress("MissingPermission") // checked by allowed()
        NotificationManagerCompat.from(context).notify(ONGOING_ID, ongoing(context, notice))
    }

    /** Android ended the process during a session; opening the app connects again (PARITY A8). */
    fun showResume(context: Context) {
        if (!allowed(context)) return
        ensureChannel(context)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(NoxiIcons.Notification)
            .setContentTitle(context.getString(R.string.notification_resume_title))
            .setContentText(context.getString(R.string.notification_resume_text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setSilent(true)
            .addAction(NoxiIcons.RestartAlt, context.getString(R.string.notification_action_resume), openApp(context))
            .build()
        @Suppress("MissingPermission") // checked by allowed()
        NotificationManagerCompat.from(context).notify(RESUME_ID, notification)
    }

    fun cancelResume(context: Context) = NotificationManagerCompat.from(context).cancel(RESUME_ID)

    fun cancelOngoing(context: Context) = NotificationManagerCompat.from(context).cancel(ONGOING_ID)

    private fun allowed(context: Context): Boolean =
        (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Brings the one activity forward, as the launcher does. */
    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_OPEN,
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private const val REQUEST_OPEN = 1
    private const val REQUEST_STOP = 2
}
