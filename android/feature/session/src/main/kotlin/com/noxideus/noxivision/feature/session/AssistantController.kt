package com.noxideus.noxivision.feature.session

import android.util.Log
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.ApplicationScope
import com.noxideus.noxivision.core.model.Assistant
import com.noxideus.noxivision.core.model.AssistantSettings
import com.noxideus.noxivision.core.model.Clock
import com.noxideus.noxivision.core.model.ConfirmAlerts
import com.noxideus.noxivision.core.model.ConfirmAnswer
import com.noxideus.noxivision.core.model.ConfirmField
import com.noxideus.noxivision.core.model.ConfirmKind
import com.noxideus.noxivision.core.model.ConfirmPrompt
import com.noxideus.noxivision.core.model.Confirmation
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.MessageFeed
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.PermissionRequester
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.PhoneAction
import com.noxideus.noxivision.core.model.PhoneActions
import com.noxideus.noxivision.core.model.PhoneMessage
import com.noxideus.noxivision.core.model.PhoneNumbers
import com.noxideus.noxivision.core.model.SettingsRepository
import com.noxideus.noxivision.core.network.ServerEvent
import com.noxideus.noxivision.core.network.SessionTransport
import com.noxideus.noxivision.core.network.health.ServerKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** What the session needs of the assistant: the confirmation waiting for the user, and their answers. */
interface AssistantPort {
    /** The confirmation first in line, shown on the sheet and read aloud; null when none waits. */
    val pending: StateFlow<Confirmation?>

    /** The user's answer, from the sheet, a notification or their voice. */
    fun answer(id: String, answer: ConfirmAnswer)

    /** The app's screen is visible: confirmations show on it, otherwise as notifications. */
    fun setUiVisible(visible: Boolean)

    /** No assistant (tests). */
    object None : AssistantPort {
        override val pending: StateFlow<Confirmation?> = MutableStateFlow(null)

        override fun answer(id: String, answer: ConfirmAnswer) = Unit

        override fun setUiVisible(visible: Boolean) = Unit
    }
}

/**
 * The assistant (ARCHITECTURE.md §6.8). Over the Channel server (PROTOCOL.md §1.8):
 * - Claude Code's permission prompts (sending an email, creating an invite) wait here for the
 *   user's answer, as a sheet, a notification, and aloud ([SessionController] reads them out and
 *   listens). Tools that only read may be allowed for good ("Always allow").
 * - The phone tools Claude calls run here: contacts, calls, texts, reminders, media, and the
 *   messages of other apps. A call, a text or a reply waits for the user's yes first.
 * - New messages from the apps the user chose go to Claude, who reads them out.
 *
 * Main thread, as the session.
 */
@Singleton
class AssistantController @Inject constructor(
    private val transport: SessionTransport,
    private val settings: SettingsRepository,
    private val permissions: PermissionChecker,
    private val permissionRequester: PermissionRequester,
    private val phone: PhoneActions,
    private val messages: MessageFeed,
    private val alerts: ConfirmAlerts,
    private val clock: Clock,
    @param:ApplicationScope private val scope: CoroutineScope,
) : AssistantPort {

    /** Waiting for the user, in order; the first is [pending]. */
    private val queue = ArrayList<Confirmation>()
    private val _pending = MutableStateFlow<Confirmation?>(null)
    override val pending: StateFlow<Confirmation?> = _pending.asStateFlow()

    /** Phone actions waiting for an answer. */
    private val waiters = HashMap<String, CompletableDeferred<ConfirmAnswer>>()
    private val expiries = HashMap<String, Job>()
    private var uiVisible = false
    private var assistantSettings = AssistantSettings()

    /** When each conversation's last message went to Claude: a busy group is read out once a minute. */
    private val lastNotice = HashMap<String, Long>()

    init {
        scope.launch { settings.settings.collect { assistantSettings = it.assistant } }
        scope.launch { transport.events.collect(::onEvent) }
        // Without a connection nothing can be answered: the server asks again on the next one
        // (prompts), or has failed the action already (PROTOCOL.md §1.8).
        scope.launch {
            transport.connection.collect { if (it != ConnectionState.Connected) dropAll() }
        }
        scope.launch { messages.incoming.collect(::onMessage) }
    }

    override fun answer(id: String, answer: ConfirmAnswer) {
        val confirmation = queue.firstOrNull { it.id == id } ?: return
        Log.d(TAG, "confirmation ${confirmation.tool}: ${answer.name.lowercase()}")
        waiters.remove(id)?.complete(answer)
        remove(id)
        if (confirmation.origin == Confirmation.Origin.PROMPT) {
            transport.answerConfirm(id, allow = answer != ConfirmAnswer.DENY)
            if (answer == ConfirmAnswer.ALWAYS && confirmation.offerAlways) {
                scope.launch {
                    val current = settings.current().assistant
                    settings.updateAssistant(current.copy(alwaysAllowed = current.alwaysAllowed + confirmation.tool))
                }
            }
        }
    }

    override fun setUiVisible(visible: Boolean) {
        if (uiVisible == visible) return
        uiVisible = visible
        val head = _pending.value ?: return
        if (visible) alerts.cancel(head.id) else alerts.show(head)
    }

    private fun onEvent(event: ServerEvent) {
        when (event) {
            is ServerEvent.ConfirmRequest -> onPrompt(event.prompt)
            is ServerEvent.ConfirmClosed -> {
                // Answered on another phone, or the server stopped waiting.
                waiters.remove(event.id)?.complete(ConfirmAnswer.DENY)
                remove(event.id)
            }
            is ServerEvent.ActionRequest -> scope.launch {
                val outcome = run(event.name, event.id, event.args)
                Log.d(TAG, "action ${event.name}: ${if (outcome.ok) "done" else "failed"}")
                transport.sendActionResult(event.id, outcome.ok, outcome.text)
            }
            else -> Unit
        }
    }

    private fun onPrompt(prompt: ConfirmPrompt) {
        // Sent again after a reconnect.
        if (queue.any { it.id == prompt.id }) return
        if (prompt.tool in assistantSettings.alwaysAllowed && Assistant.isReadOnlyTool(prompt.tool)) {
            Log.d(TAG, "confirmation ${prompt.tool}: always allowed")
            transport.answerConfirm(prompt.id, allow = true)
            return
        }
        enqueue(Assistant.confirmationFor(prompt, clock.nowMs()))
    }

    private fun enqueue(confirmation: Confirmation) {
        queue += confirmation
        expiries[confirmation.id] = scope.launch {
            delay((confirmation.expiresAtMs - clock.nowMs()).coerceAtLeast(0))
            waiters.remove(confirmation.id)?.complete(ConfirmAnswer.DENY)
            remove(confirmation.id)
        }
        refresh()
    }

    private fun remove(id: String) {
        expiries.remove(id)?.cancel()
        if (queue.removeAll { it.id == id }) {
            alerts.cancel(id)
            refresh()
        }
    }

    private fun dropAll() {
        if (queue.isEmpty()) return
        queue.toList().forEach {
            waiters.remove(it.id)?.complete(ConfirmAnswer.DENY)
            remove(it.id)
        }
    }

    private fun refresh() {
        val head = queue.firstOrNull()
        if (_pending.value?.id == head?.id) return
        _pending.value = head
        if (head != null && !uiVisible) alerts.show(head)
    }

    /** Waits for the user's answer to a phone action; no answer in time is a "no". */
    private suspend fun confirm(confirmation: Confirmation): ConfirmAnswer {
        val waiter = CompletableDeferred<ConfirmAnswer>()
        waiters[confirmation.id] = waiter
        enqueue(confirmation)
        return try {
            waiter.await()
        } finally {
            waiters.remove(confirmation.id)
            remove(confirmation.id)
        }
    }

    private fun phoneConfirmation(id: String, kind: ConfirmKind, app: String, action: String, tool: String, fields: List<ConfirmField>) =
        Confirmation(
            id = id,
            origin = Confirmation.Origin.PHONE,
            kind = kind,
            app = app,
            action = action,
            fields = fields,
            tool = tool,
            expiresAtMs = clock.nowMs() + Assistant.CONFIRM_TIMEOUT_MS,
        )

    // ── The phone's tools ──────────────────────────────────────────────────────────────────────

    private suspend fun run(name: String, id: String, args: Map<String, String>): ActionOutcome {
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(clock.nowMs()), ZoneId.systemDefault())
        return when (val parsed = PhoneAction.parse(name, args, now)) {
            is PhoneAction.Parsed.Invalid -> ActionOutcome(false, parsed.reason)
            is PhoneAction.Parsed.Ok -> try {
                perform(id, parsed.action, now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "action $name failed", e)
                ActionOutcome(false, "it failed on the phone (${e.javaClass.simpleName})")
            }
        }
    }

    private suspend fun perform(id: String, action: PhoneAction, now: ZonedDateTime): ActionOutcome = when (action) {
        is PhoneAction.FindContact -> {
            if (!ensure(AppPermission.CONTACTS)) {
                needs("contacts")
            } else {
                val found = phone.findContacts(action.query)
                if (found.isEmpty()) {
                    ActionOutcome(true, "No contact matches \"${action.query}\".")
                } else {
                    ActionOutcome(true, found.joinToString("\n") { it.line() })
                }
            }
        }
        is PhoneAction.Call -> when (val target = resolve(action.to)) {
            is Target.Failed -> target.outcome
            is Target.Number -> if (!ensure(AppPermission.CALL_PHONE)) {
                needs("phone calls")
            } else {
                val fields = listOfNotNull(
                    ConfirmField("To", target.name ?: target.number),
                    target.name?.let { ConfirmField("Number", target.number) },
                )
                when (confirm(phoneConfirmation(id, ConfirmKind.CALL, "Phone", "Call", Assistant.CALL, fields))) {
                    ConfirmAnswer.DENY -> declined()
                    else -> phone.call(target.number)
                }
            }
        }
        is PhoneAction.SendText -> when (val target = resolve(action.to)) {
            is Target.Failed -> target.outcome
            is Target.Number -> if (!ensure(AppPermission.SMS)) {
                needs("sending texts")
            } else {
                val fields = listOfNotNull(
                    ConfirmField("To", target.name ?: target.number),
                    target.name?.let { ConfirmField("Number", target.number) },
                    ConfirmField("Message", action.message),
                )
                when (confirm(phoneConfirmation(id, ConfirmKind.TEXT, "Text message", "Send text", Assistant.SEND_TEXT, fields))) {
                    ConfirmAnswer.DENY -> declined()
                    else -> phone.sendText(target.number, action.message)
                }
            }
        }
        is PhoneAction.SetReminder -> {
            // A reminder is a notification: without them it would ring unseen and unheard.
            val shown = ensure(AppPermission.NOTIFICATIONS)
            val set = phone.setReminder(action.atMs, action.text)
            if (!shown) {
                ActionOutcome(true, "Reminder set for ${PhoneAction.describe(action.at, now.toLocalDate())}, but notifications are off for Noxi Vision, so it will not show. Ask the user to allow them.")
            } else if (!set.ok) {
                set
            } else {
                val late = if (phone.remindersExact()) "" else " It may ring a few minutes late: the phone has not allowed exact alarms (Settings, Assistant)."
                ActionOutcome(true, "Reminder set for ${PhoneAction.describe(action.at, now.toLocalDate())}: ${action.text}.$late")
            }
        }
        is PhoneAction.Media -> phone.media(action.command)
        is PhoneAction.ListMessages -> if (!messages.connected.value) {
            ActionOutcome(false, NO_NOTIFICATION_ACCESS)
        } else {
            val recent = messages.recent(action.app)
            if (recent.isEmpty()) {
                ActionOutcome(true, "No recent messages${action.app?.let { " from $it" }.orEmpty()}.")
            } else {
                ActionOutcome(true, recent.joinToString("\n") { it.line(clockText(it.timeMs, now)) })
            }
        }
        is PhoneAction.ReplyMessage -> replyTo(id, action)
    }

    private suspend fun replyTo(id: String, action: PhoneAction.ReplyMessage): ActionOutcome {
        if (!messages.connected.value) return ActionOutcome(false, NO_NOTIFICATION_ACCESS)
        val message = messages.find(action.messageId)
            ?: return ActionOutcome(false, "No message with message_id ${action.messageId}: it may have been read or cleared on the phone.")
        if (!message.canReply) return ActionOutcome(false, "${message.app.name} gives no reply field for that message.")
        val to = message.conversation?.takeIf { it != message.sender }?.let { "${message.sender} (in $it)" } ?: message.sender
        val fields = listOf(ConfirmField("To", to), ConfirmField("Message", action.text))
        return when (confirm(phoneConfirmation(id, ConfirmKind.REPLY, message.app.name, "Reply", Assistant.REPLY_MESSAGE, fields))) {
            ConfirmAnswer.DENY -> declined()
            else -> messages.reply(message.id, action.text)
        }
    }

    private sealed interface Target {
        data class Number(val name: String?, val number: String) : Target

        data class Failed(val outcome: ActionOutcome) : Target
    }

    /** A number as it is, or the one contact the name means, with their mobile number. */
    private suspend fun resolve(to: String): Target {
        PhoneNumbers.dialable(to)?.let { return Target.Number(null, it) }
        if (!ensure(AppPermission.CONTACTS)) return Target.Failed(needs("contacts"))
        val found = phone.findContacts(to)
        val reachable = found.filter { it.bestPhone != null }
        val pick = reachable.filter { it.name.equals(to.trim(), ignoreCase = true) }.singleOrNull() ?: reachable.singleOrNull()
        return when {
            pick != null -> Target.Number(pick.name, pick.bestPhone!!.number)
            found.isEmpty() -> Target.Failed(ActionOutcome(false, "No contact matches \"$to\"."))
            reachable.isEmpty() -> Target.Failed(ActionOutcome(false, "${found.first().name} has no phone number."))
            else -> Target.Failed(
                ActionOutcome(false, "Several contacts match \"$to\":\n${reachable.joinToString("\n") { it.line() }}\nAsk the user which one, then use the number."),
            )
        }
    }

    /** The permission is granted, or asked now while the app is on screen (rationale first). */
    private suspend fun ensure(permission: AppPermission): Boolean {
        if (permissions.isGranted(permission)) return true
        if (!uiVisible) return false
        return permissionRequester.request(permission) == PermissionResult.GRANTED
    }

    private fun needs(what: String) = ActionOutcome(
        false,
        "Noxi Vision has no permission for $what on the phone yet. Ask the user to open the app and try again: it will ask them.",
    )

    private fun declined() = ActionOutcome(false, "declined: the user said no")

    private fun clockText(timeMs: Long, now: ZonedDateTime): String {
        val time = ZonedDateTime.ofInstant(Instant.ofEpochMilli(timeMs), now.zone)
        val pattern = if (time.toLocalDate() == now.toLocalDate()) "HH:mm" else "EEE d MMM HH:mm"
        return time.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
    }

    // ── Messages from other apps ───────────────────────────────────────────────────────────────

    private fun onMessage(message: PhoneMessage) {
        val chosen = assistantSettings
        if (!chosen.announceMessages || message.app.packageName in chosen.mutedApps) return
        if (transport.connection.value != ConnectionState.Connected) return
        // A server older than the assistant would take a notice for a message from the user.
        val server = transport.serverKind.value as? ServerKind.Channel ?: return
        if (FEATURE_NOTICES !in server.features) return
        val key = "${message.app.packageName}/${message.conversation ?: message.sender}"
        val now = clock.nowMs()
        val last = lastNotice[key]
        if (last != null && now - last < NOTICE_COOLDOWN_MS) return
        lastNotice[key] = now
        if (transport.sendNotice(message.toNotice())) Log.d(TAG, "notice: a ${message.app.name} message")
    }

    companion object {
        /** A conversation's messages are read out at most once in this time; the rest wait in list_messages. */
        const val NOTICE_COOLDOWN_MS = 60_000L

        private const val FEATURE_NOTICES = "notices"

        private const val NO_NOTIFICATION_ACCESS =
            "Noxi Vision cannot see the phone's notifications yet: the user can allow it in the app, Settings, Assistant."

        private const val TAG = "NoxiVision"
    }
}
