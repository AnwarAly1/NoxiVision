package com.noxideus.noxivision.assistant

import android.Manifest
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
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
import com.noxideus.noxivision.core.model.Clock
import com.noxideus.noxivision.core.model.ConfirmAlerts
import com.noxideus.noxivision.core.model.ConfirmAnswer
import com.noxideus.noxivision.core.model.Confirmation
import com.noxideus.noxivision.core.ui.icon.NoxiIcons
import com.noxideus.noxivision.feature.session.AssistantController
import com.noxideus.noxivision.feature.session.confirmTitle
import com.noxideus.noxivision.feature.session.confirmVerb
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A confirmation while the app is away (ARCHITECTURE.md §6.8): a heads-up notification with what
 * would go out, the verb and Cancel. The verb asks to unlock the phone first, so nobody can say yes
 * on a locked phone; the lock screen shows only that Noxi Vision is asking. A tap opens the sheet.
 */
@Singleton
class AndroidConfirmAlerts @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val clock: Clock,
) : ConfirmAlerts {

    override fun show(confirmation: Confirmation) {
        if (!allowed()) return
        val notifications = NotificationManagerCompat.from(context)
        notifications.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.notification_channel_confirmations))
                .setDescription(context.getString(R.string.notification_channel_confirmations_description))
                .build(),
        )
        val details = confirmation.fields.joinToString("\n") { "${it.name}: ${it.value}" }
        val hidden = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(NoxiIcons.Notification)
            .setContentTitle(context.getString(R.string.notification_confirm_locked))
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(NoxiIcons.Notification)
            .setSubText(confirmation.app)
            .setContentTitle(confirmTitle(context, confirmation))
            .setContentText(confirmation.fields.firstOrNull()?.let { "${it.name}: ${it.value}" })
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(hidden)
            .setContentIntent(openApp())
            .setOnlyAlertOnce(true)
            .setTimeoutAfter((confirmation.expiresAtMs - clock.nowMs()).coerceAtLeast(MIN_SHOWN_MS))
            .addAction(
                NotificationCompat.Action.Builder(NoxiIcons.Check, context.getString(confirmVerb(confirmation)), answer(confirmation.id, ConfirmAnswer.ALLOW))
                    .setAuthenticationRequired(true)
                    .build(),
            )
            .apply {
                confirmation.alternate?.let { alternate ->
                    addAction(
                        NotificationCompat.Action.Builder(NoxiIcons.Forum, alternate, answer(confirmation.id, ConfirmAnswer.ALTERNATE))
                            .setAuthenticationRequired(true)
                            .build(),
                    )
                }
            }
            .addAction(
                NotificationCompat.Action.Builder(
                    NoxiIcons.Close,
                    context.getString(com.noxideus.noxivision.feature.session.R.string.confirm_cancel),
                    answer(confirmation.id, ConfirmAnswer.DENY),
                ).build(),
            )
            .build()
        @Suppress("MissingPermission") // checked by allowed()
        notifications.notify(confirmation.id, NOTIFICATION_ID, notification)
    }

    override fun cancel(id: String) = NotificationManagerCompat.from(context).cancel(id, NOTIFICATION_ID)

    private fun answer(id: String, answer: ConfirmAnswer): PendingIntent = PendingIntent.getBroadcast(
        context,
        id.hashCode() * 4 + answer.ordinal,
        Intent(context, ConfirmActionReceiver::class.java)
            .setAction(ACTION_ANSWER)
            .putExtra(EXTRA_ID, id)
            .putExtra(EXTRA_ANSWER, answer.name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context,
        REQUEST_OPEN,
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun allowed(): Boolean =
        (
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            ) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    companion object {
        const val ACTION_ANSWER = "com.noxideus.noxivision.action.CONFIRM"
        const val EXTRA_ID = "id"
        const val EXTRA_ANSWER = "answer"
        private const val CHANNEL_ID = "confirmations"
        private const val NOTIFICATION_ID = 10
        private const val REQUEST_OPEN = 1
        private const val MIN_SHOWN_MS = 1_000L
    }
}

/** How a receiver, which Hilt does not inject, reaches the assistant. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface AssistantEntryPoint {
    fun assistant(): AssistantController
}

/** A notification's Allow or Cancel. */
class ConfirmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AndroidConfirmAlerts.ACTION_ANSWER) return
        val id = intent.getStringExtra(AndroidConfirmAlerts.EXTRA_ID) ?: return
        val answer = intent.getStringExtra(AndroidConfirmAlerts.EXTRA_ANSWER)
            ?.let { name -> ConfirmAnswer.entries.firstOrNull { it.name == name } } ?: return
        // Android 12+ asks to unlock before Allow runs (setAuthenticationRequired). Before that, a
        // locked phone opens the app instead, whose sheet waits behind the lock screen.
        if (answer != ConfirmAnswer.DENY && Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        ) {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        EntryPointAccessors.fromApplication(context.applicationContext, AssistantEntryPoint::class.java).assistant().answer(id, answer)
    }
}
