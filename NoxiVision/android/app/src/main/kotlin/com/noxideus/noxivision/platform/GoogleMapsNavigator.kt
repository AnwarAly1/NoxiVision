package com.noxideus.noxivision.platform

import android.Manifest
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.noxideus.noxivision.R
import com.noxideus.noxivision.core.model.NavigationStart
import com.noxideus.noxivision.core.model.Navigator
import com.noxideus.noxivision.core.model.TravelMode
import com.noxideus.noxivision.core.model.Trip
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Directions in Google Maps (ARCHITECTURE.md §6.7): a `google.navigation:` link starts turn-by-turn
 * navigation at once, from where the phone is, and Maps speaks every turn.
 *
 * Android lets an app open another app's screen only while it is visible, or with "Appear on top"
 * allowed for it; a foreground service is not enough. Otherwise a notification is shown, and a tap
 * on it starts the directions.
 */
@Singleton
class GoogleMapsNavigator @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : Navigator {

    override fun isAvailable(): Boolean = intent(Trip("")).resolveActivity(context.packageManager) != null

    override fun canStartFromBackground(): Boolean = Settings.canDrawOverlays(context)

    override fun navigate(trip: Trip, appVisible: Boolean): NavigationStart {
        val intent = intent(trip)
        if (intent.resolveActivity(context.packageManager) == null) return NavigationStart.UNAVAILABLE
        if (appVisible || canStartFromBackground()) {
            try {
                context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return NavigationStart.STARTED
            } catch (e: ActivityNotFoundException) {
                Log.w(TAG, "directions: Google Maps did not start (${e.message})")
                return NavigationStart.UNAVAILABLE
            }
        }
        return if (notify(trip, intent)) NavigationStart.NOTIFIED else NavigationStart.BLOCKED
    }

    /** The Maps navigation link (developer.android.com/guide/components/google-maps-intents). */
    private fun intent(trip: Trip): Intent {
        val mode = when (trip.mode) {
            TravelMode.DRIVING -> "d"
            TravelMode.WALKING -> "w"
            TravelMode.CYCLING -> "b"
        }
        return Intent(Intent.ACTION_VIEW, "google.navigation:q=${Uri.encode(trip.destination)}&mode=$mode".toUri())
            .setPackage(MAPS_PACKAGE)
    }

    /** A notification that starts the directions when tapped; false when notifications are off. */
    private fun notify(trip: Trip, intent: Intent): Boolean {
        val notifications = NotificationManagerCompat.from(context)
        val allowed = (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) && notifications.areNotificationsEnabled()
        if (!allowed) return false
        notifications.createNotificationChannel(
            // High: it shows over the screen and sounds, as the user may be driving.
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.notification_channel_directions))
                .setDescription(context.getString(R.string.notification_channel_directions_description))
                .build(),
        )
        val start = PendingIntent.getActivity(
            context,
            REQUEST_DIRECTIONS,
            Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(NoxiIcons.Notification)
            .setContentTitle(context.getString(R.string.notification_channel_directions))
            .setContentText(context.getString(R.string.notification_directions_public))
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(NoxiIcons.Notification)
            .setContentTitle(context.getString(R.string.notification_directions_title, trip.destination))
            .setContentText(context.getString(R.string.notification_directions_text))
            .setContentIntent(start)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            // The destination stays off a locked screen.
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setTimeoutAfter(DIRECTIONS_TIMEOUT_MS)
            .build()
        @Suppress("MissingPermission") // checked above
        notifications.notify(DIRECTIONS_ID, notification)
        return true
    }

    private companion object {
        const val TAG = "NoxiVision"
        const val MAPS_PACKAGE = "com.google.android.apps.maps"
        const val CHANNEL_ID = "directions"

        /** The session's notifications use 1 and 2 (SessionNotifications). */
        const val DIRECTIONS_ID = 3
        const val REQUEST_DIRECTIONS = 3

        /** Directions not started within this are stale: the user has moved on. */
        const val DIRECTIONS_TIMEOUT_MS = 10 * 60_000L
    }
}
