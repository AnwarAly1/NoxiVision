package com.noxideus.noxivision.assistant

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.MessageFeed
import com.noxideus.noxivision.core.model.MessagingApps
import com.noxideus.noxivision.core.model.PhoneMessage
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Messages from other apps (ARCHITECTURE.md §6.8), read from their notifications once the user gave
 * Noxi Vision notification access in Android's settings. Only [MessagingApps] are read; nothing else
 * is looked at or kept. A reply goes through the notification's own reply field, as a reply from a
 * watch does. The last [KEPT] messages are kept in memory only, never on disk.
 */
@Singleton
class AndroidMessageFeed @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : MessageFeed {

    private val _connected = MutableStateFlow(false)
    override val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _incoming = MutableSharedFlow<PhoneMessage>(extraBufferCapacity = BUFFER)
    override val incoming: Flow<PhoneMessage> = _incoming.asSharedFlow()

    private class Kept(val message: PhoneMessage, val notificationKey: String, val reply: Notification.Action?)

    private val lock = Any()
    private val kept = ArrayDeque<Kept>()

    /** The last text seen for each notification: an update that adds no message (a read mark) is not new. */
    private val lastText = HashMap<String, String>()
    private var counter = 0

    init {
        // After an update of the app, Android may not bind the listener again by itself.
        if (hasAccess()) {
            try {
                NotificationListenerService.requestRebind(ComponentName(context, MessageListener::class.java))
            } catch (e: RuntimeException) {
                Log.w(TAG, "messages: rebind failed", e)
            }
        }
    }

    /** The user allowed notification access for Noxi Vision in Android's settings. */
    fun hasAccess(): Boolean = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    internal fun onConnected(service: NotificationListenerService) {
        _connected.value = true
        Log.d(TAG, "messages: listening")
        // What is already in the shade counts as seen, so it is not read out now.
        try {
            service.activeNotifications?.forEach { sbn -> read(sbn)?.let { lastText[sbn.key] = it.text } }
        } catch (e: SecurityException) {
            Log.w(TAG, "messages: cannot read the shade", e)
        }
    }

    internal fun onDisconnected() {
        _connected.value = false
        Log.d(TAG, "messages: not listening")
    }

    internal fun onPosted(sbn: StatusBarNotification) {
        val read = read(sbn) ?: return
        synchronized(lock) {
            if (lastText[sbn.key] == read.text) return
            lastText[sbn.key] = read.text
            val message = PhoneMessage(
                id = "m${++counter}",
                app = read.app,
                sender = read.sender,
                conversation = read.conversation,
                text = read.text,
                timeMs = sbn.postTime,
                canReply = read.reply != null,
            )
            kept.addFirst(Kept(message, sbn.key, read.reply))
            while (kept.size > KEPT) kept.removeLast()
            _incoming.tryEmit(message)
        }
    }

    internal fun onRemoved(sbn: StatusBarNotification) {
        synchronized(lock) { lastText.remove(sbn.key) }
    }

    private class Read(
        val app: com.noxideus.noxivision.core.model.MessagingApp,
        val sender: String,
        val conversation: String?,
        val text: String,
        val reply: Notification.Action?,
    )

    /** The newest message in a notification of a [MessagingApps] app; null for anything else. */
    private fun read(sbn: StatusBarNotification): Read? {
        val app = MessagingApps.named(sbn.packageName) ?: return null
        val notification = sbn.notification ?: return null
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 || sbn.isOngoing) return null
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
        val last = style?.messages?.lastOrNull()
        // In a conversation, a message without a sender is the user's own (an answer already sent).
        if (last != null && last.person == null && last.sender == null) return null
        val extras = notification.extras
        val sender = (last?.person?.name ?: last?.sender ?: extras.getCharSequence(Notification.EXTRA_TITLE))
            ?.toString()?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val text = (last?.text ?: extras.getCharSequence(Notification.EXTRA_TEXT))
            ?.toString()?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val conversation = (style?.conversationTitle ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))
            ?.toString()?.trim()?.takeIf { it.isNotEmpty() && it != sender }
        return Read(app, sender, conversation, text, replyAction(notification))
    }

    /** The action with a free-text field: the one marked "reply" first. */
    private fun replyAction(notification: Notification): Notification.Action? {
        val actions = notification.actions?.filter { action -> action.remoteInputs?.any { it.allowFreeFormInput } == true }.orEmpty()
        return actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY } ?: actions.firstOrNull()
    }

    override fun recent(appName: String?, limit: Int): List<PhoneMessage> = synchronized(lock) {
        val wanted = appName?.trim()?.lowercase(Locale.ROOT)?.takeIf(String::isNotEmpty)
        kept.asSequence()
            .map { it.message }
            .filter { wanted == null || wanted in it.app.name.lowercase(Locale.ROOT) || it.app.name.lowercase(Locale.ROOT) in wanted }
            .take(limit)
            .toList()
    }

    override fun find(id: String): PhoneMessage? = synchronized(lock) { kept.firstOrNull { it.message.id == id }?.message }

    override suspend fun reply(id: String, text: String): ActionOutcome {
        val entry = synchronized(lock) { kept.firstOrNull { it.message.id == id } }
            ?: return ActionOutcome(false, "That message is no longer on the phone.")
        val action = entry.reply ?: return ActionOutcome(false, "${entry.message.app.name} gives no reply field for it.")
        val input = action.remoteInputs?.firstOrNull { it.allowFreeFormInput }
            ?: return ActionOutcome(false, "${entry.message.app.name} gives no reply field for it.")
        val fill = Intent()
        RemoteInput.addResultsToIntent(arrayOf(input), fill, Bundle().apply { putCharSequence(input.resultKey, text) })
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
        return try {
            action.actionIntent.send(context, 0, fill)
            synchronized(lock) { lastText[entry.notificationKey] = text }
            ActionOutcome(true, "Replied to ${entry.message.sender} on ${entry.message.app.name}.")
        } catch (e: PendingIntent.CanceledException) {
            ActionOutcome(false, "${entry.message.app.name} no longer takes that reply: the notification was cleared.")
        }
    }

    private companion object {
        const val KEPT = 50
        const val BUFFER = 16
        const val TAG = "NoxiVision"
    }
}

/**
 * Android's notification listener (notification access, ARCHITECTURE.md §6.8). Android binds it
 * once the user allows it in settings; it hands every notification to [AndroidMessageFeed], which
 * keeps only the message apps'.
 */
@AndroidEntryPoint
class MessageListener : NotificationListenerService() {
    @Inject
    lateinit var feed: AndroidMessageFeed

    override fun onListenerConnected() {
        super.onListenerConnected()
        feed.onConnected(this)
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        feed.onDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        feed.onPosted(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        feed.onRemoved(sbn)
    }
}
