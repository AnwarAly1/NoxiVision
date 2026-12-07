package com.noxideus.noxivision.assistant

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.noxideus.noxivision.MainActivity
import com.noxideus.noxivision.R
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reminders Claude sets (`set_reminder`, ARCHITECTURE.md §6.8): an alarm that shows a notification
 * with a sound. They are kept in the app's preferences, so a restart of the phone sets them again
 * ([ReminderReceiver]). On time to the minute with Android's "Alarms and reminders" access
 * (Android 12+); without it Android may ring them a few minutes late.
 */
@Singleton
class Reminders @Inject constructor(@param:ApplicationContext private val context: Context) {

    data class Reminder(val id: Int, val atMs: Long, val text: String)

    private val prefs get() = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val alarms get() = context.getSystemService(AlarmManager::class.java)

    @Synchronized
    fun add(atMs: Long, text: String): Reminder {
        val id = prefs.getInt(KEY_NEXT_ID, 1)
        val reminder = Reminder(id, atMs, text)
        save(all() + reminder, nextId = id + 1)
        schedule(reminder)
        return reminder
    }

    fun exact(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()

    @Synchronized
    fun all(): List<Reminder> = try {
        val array = JSONArray(prefs.getString(KEY_REMINDERS, "[]"))
        (0 until array.length()).map { i ->
            array.getJSONObject(i).let { Reminder(it.getInt("id"), it.getLong("at"), it.getString("text")) }
        }
    } catch (e: JSONException) {
        emptyList()
    }

    @Synchronized
    fun remove(id: Int): Reminder? {
        val all = all()
        val found = all.firstOrNull { it.id == id } ?: return null
        save(all - found)
        return found
    }

    /** After a restart of the phone (alarms are gone then) or of the app: every reminder again, the late ones at once. */
    fun scheduleAll() = all().forEach(::schedule)

    private fun schedule(reminder: Reminder) {
        val intent = PendingIntent.getBroadcast(
            context,
            reminder.id,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_RING).putExtra(EXTRA_ID, reminder.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val at = reminder.atMs.coerceAtLeast(System.currentTimeMillis())
        try {
            if (exact()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            } else {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
            }
        } catch (e: SecurityException) {
            // Exact alarms were taken away between the check and the call.
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    private fun save(reminders: List<Reminder>, nextId: Int? = null) {
        val array = JSONArray()
        reminders.forEach { array.put(JSONObject().put("id", it.id).put("at", it.atMs).put("text", it.text)) }
        prefs.edit {
            putString(KEY_REMINDERS, array.toString())
            nextId?.let { putInt(KEY_NEXT_ID, it) }
        }
    }

    /** Shows the reminder: a notification with the default sound, on its own channel. */
    fun ring(reminder: Reminder) {
        val notifications = NotificationManagerCompat.from(context)
        notifications.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.notification_channel_reminders))
                .setDescription(context.getString(R.string.notification_channel_reminders_description))
                .build(),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "reminder: notifications are off")
            return
        }
        val open = PendingIntent.getActivity(
            context,
            REQUEST_OPEN,
            Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(NoxiIcons.Notification)
            .setContentTitle(context.getString(R.string.notification_reminder_title))
            .setContentText(reminder.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reminder.text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setWhen(reminder.atMs)
            .setShowWhen(true)
            .build()
        @Suppress("MissingPermission") // checked above
        notifications.notify(TAG_REMINDER, reminder.id, notification)
    }

    companion object {
        const val ACTION_RING = "com.noxideus.noxivision.action.REMINDER"
        const val EXTRA_ID = "id"
        private const val PREFS = "reminders"
        private const val KEY_REMINDERS = "reminders"
        private const val KEY_NEXT_ID = "next_id"
        private const val CHANNEL_ID = "reminders"
        private const val TAG_REMINDER = "reminder"
        private const val REQUEST_OPEN = 1
        private const val TAG = "NoxiVision"
    }
}

/** Rings a reminder at its time, and sets them all again after the phone restarts or the app updates. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminders = Reminders(context.applicationContext)
        when (intent.action) {
            Reminders.ACTION_RING -> {
                val id = intent.getIntExtra(Reminders.EXTRA_ID, -1)
                reminders.remove(id)?.let(reminders::ring)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, EXACT_ALARMS_CHANGED -> reminders.scheduleAll()
        }
    }

    private companion object {
        /** `AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED` (Android 12+): exact alarms were allowed. */
        const val EXACT_ALARMS_CHANGED = "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"
    }
}
