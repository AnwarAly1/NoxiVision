package com.noxideus.noxivision.feature.session

import android.util.Log
import com.noxideus.noxivision.core.model.ActionOutcome
import com.noxideus.noxivision.core.model.AppLauncher
import com.noxideus.noxivision.core.model.AppPermission
import com.noxideus.noxivision.core.model.ApplicationScope
import com.noxideus.noxivision.core.model.Assistant
import com.noxideus.noxivision.core.model.AssistantSettings
import com.noxideus.noxivision.core.model.CameraCapture
import com.noxideus.noxivision.core.model.Clock
import com.noxideus.noxivision.core.model.ConfirmAlerts
import com.noxideus.noxivision.core.model.ConfirmAnswer
import com.noxideus.noxivision.core.model.ConfirmField
import com.noxideus.noxivision.core.model.ConfirmKind
import com.noxideus.noxivision.core.model.ConfirmPrompt
import com.noxideus.noxivision.core.model.Confirmation
import com.noxideus.noxivision.core.model.ConnectionState
import com.noxideus.noxivision.core.model.Contact
import com.noxideus.noxivision.core.model.MediaCommand
import com.noxideus.noxivision.core.model.Memory
import com.noxideus.noxivision.core.model.MessageFeed
import com.noxideus.noxivision.core.model.PermissionChecker
import com.noxideus.noxivision.core.model.PermissionRequester
import com.noxideus.noxivision.core.model.PermissionResult
import com.noxideus.noxivision.core.model.PhoneAction
import com.noxideus.noxivision.core.model.PhoneActions
import com.noxideus.noxivision.core.model.PhoneMessage
import com.noxideus.noxivision.core.model.PhoneNumbers
import com.noxideus.noxivision.core.model.PhoneProfile
import com.noxideus.noxivision.core.model.ScreenControl
import com.noxideus.noxivision.core.model.ScreenGesture
import com.noxideus.noxivision.core.model.ScreenWords
import com.noxideus.noxivision.core.model.SettingsRepository
import com.noxideus.noxivision.core.model.Via
import com.noxideus.noxivision.core.network.ServerEvent
import com.noxideus.noxivision.core.network.SessionTransport
import com.noxideus.noxivision.core.network.health.ServerKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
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

    /** A phone tool started, or one took the user into another app ([ActionStep]). */
    val steps: Flow<ActionStep>

    /** Something is being read aloud: an action that would sound over it (music, a call, another app) waits. */
    fun setSpeaking(speaking: Boolean)

    /** No assistant (tests). */
    object None : AssistantPort {
        override val pending: StateFlow<Confirmation?> = MutableStateFlow(null)

        override fun answer(id: String, answer: ConfirmAnswer) = Unit

        override fun setUiVisible(visible: Boolean) = Unit

        override val steps: Flow<ActionStep> = emptyFlow()

        override fun setSpeaking(speaking: Boolean) = Unit
    }
}

/** What the phone's tools do, as the session needs to know it (ARCHITECTURE.md §6.8). */
enum class ActionStep {
    /** A tool started: Claude is still working. */
    STARTED,

    /**
     * The user is in another app now, or music plays: play_music, open_app, media that plays, a call,
     * a WhatsApp message. Claude's reply to it is shown, not read out, and the mic doesn't open again.
     */
    HANDED_OVER,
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
    private val apps: AppLauncher,
    private val screen: ScreenControl,
    private val capture: CameraCapture,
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

    private val _steps = MutableSharedFlow<ActionStep>(extraBufferCapacity = 8)
    override val steps: Flow<ActionStep> = _steps.asSharedFlow()
    private val speaking = MutableStateFlow(false)

    init {
        scope.launch { settings.settings.collect { assistantSettings = it.assistant } }
        scope.launch { transport.events.collect(::onEvent) }
        // Without a connection nothing can be answered: the server asks again on the next one
        // (prompts), or has failed the action already (PROTOCOL.md §1.8).
        scope.launch {
            transport.connection.collect { if (it != ConnectionState.Connected) dropAll() }
        }
        scope.launch { messages.incoming.collect(::onMessage) }
        // What Claude is told about the phone: its apps and the user's notes, again on each change.
        scope.launch {
            combine(apps.apps, settings.settings.map { it.assistant.memory }.distinctUntilChanged()) { list, memory ->
                PhoneProfile(device = apps.phoneName, apps = list, memory = memory)
            }.collect(transport::setProfile)
        }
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

    override fun setSpeaking(speaking: Boolean) {
        this.speaking.value = speaking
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
                _steps.tryEmit(ActionStep.STARTED)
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

    private fun phoneConfirmation(
        id: String,
        kind: ConfirmKind,
        app: String,
        action: String,
        tool: String,
        fields: List<ConfirmField>,
        alternate: String? = null,
    ) = Confirmation(
        id = id,
        origin = Confirmation.Origin.PHONE,
        kind = kind,
        app = app,
        action = action,
        fields = fields,
        tool = tool,
        expiresAtMs = clock.nowMs() + Assistant.CONFIRM_TIMEOUT_MS,
        alternate = alternate,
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
            is Target.Number -> callTo(id, target, action.via)
        }
        is PhoneAction.SendText -> when (val target = resolve(action.to)) {
            is Target.Failed -> target.outcome
            is Target.Number -> textTo(id, target, action.message, action.via)
        }
        is PhoneAction.OpenApp -> handOver { apps.open(action.name, uiVisible) }
        is PhoneAction.PlayMusic -> handOver { apps.playMusic(action.query, action.app, uiVisible) }
        is PhoneAction.TakePhoto -> capture.takePhoto()
        is PhoneAction.RecordVideo -> if (action.start) capture.startVideo(action.seconds) else capture.stopVideo()
        is PhoneAction.ReadScreen -> if (!screen.enabled.value) {
            ActionOutcome(false, SCREEN_CONTROL_OFF)
        } else {
            screen.read()?.let { ActionOutcome(true, "App: ${it.app}\n${it.text}") }
                ?: ActionOutcome(false, "The screen could not be read (it may be locked).")
        }
        is PhoneAction.ScreenAct -> actOnScreen(id, action)
        is PhoneAction.SwitchScreenControl -> switchScreenControl(id, action.on)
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
        is PhoneAction.Media -> if (action.command == MediaCommand.PAUSE) phone.media(action.command) else handOver { phone.media(action.command) }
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
        is PhoneAction.Remember -> changeMemory { Memory.remember(it, action.note) }
        is PhoneAction.Forget -> changeMemory { Memory.forget(it, action.note) }
    }

    /** The user's notes for Claude, kept in settings; the result lists them as they are now. */
    private suspend fun changeMemory(change: (List<String>) -> Memory.Change): ActionOutcome {
        val current = settings.current().assistant
        return when (val result = change(current.memory)) {
            is Memory.Change.Done -> {
                if (result.notes != current.memory) settings.updateAssistant(current.copy(memory = result.notes))
                Log.d(TAG, "memory: ${result.notes.size} notes")
                ActionOutcome(true, result.text)
            }
            is Memory.Change.Refused -> ActionOutcome(false, result.text)
        }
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

    /**
     * A call, confirmed first. Someone on WhatsApp is offered both ways unless Claude said which:
     * "Shall I call Sara, sir? On your phone, or on WhatsApp?".
     */
    private suspend fun callTo(id: String, target: Target.Number, via: Via?): ActionOutcome {
        val onWhatsApp = target.contact?.whatsApp == true
        if (via == Via.WHATSAPP && !onWhatsApp) return notOnWhatsApp(target)
        if (via != Via.WHATSAPP && !ensure(AppPermission.CALL_PHONE)) return needs("phone calls")
        val fields = listOfNotNull(
            ConfirmField("To", target.name ?: target.number),
            target.name?.let { ConfirmField("Number", target.number) },
        )
        val confirmation = phoneConfirmation(
            id, ConfirmKind.CALL,
            app = if (via == Via.WHATSAPP) Assistant.WHATSAPP else "Phone",
            action = "Call",
            tool = Assistant.CALL,
            fields = fields,
            alternate = Assistant.WHATSAPP.takeIf { via == null && onWhatsApp },
        )
        return when (confirm(confirmation)) {
            ConfirmAnswer.DENY -> declined()
            ConfirmAnswer.ALTERNATE -> handOver { phone.callOnWhatsApp(target.contact!!, uiVisible) }
            else -> handOver { if (via == Via.WHATSAPP) phone.callOnWhatsApp(target.contact!!, uiVisible) else phone.call(target.number) }
        }
    }

    /**
     * A text by SMS, or on WhatsApp: there the message is written in the chat, where the user sees
     * it, then sent with their yes (screen control presses Send).
     */
    private suspend fun textTo(id: String, target: Target.Number, message: String, via: Via?): ActionOutcome {
        val onWhatsApp = target.contact?.whatsApp == true
        // WhatsApp's chat link takes any number: WhatsApp says so itself if they are not on it.
        if (via == Via.WHATSAPP) return whatsAppMessage(id, target, message, confirmed = false)
        if (!ensure(AppPermission.SMS)) return needs("sending texts")
        val fields = listOfNotNull(
            ConfirmField("To", target.name ?: target.number),
            target.name?.let { ConfirmField("Number", target.number) },
            ConfirmField("Message", message),
        )
        val confirmation = phoneConfirmation(
            id, ConfirmKind.TEXT, "Text message", "Send text", Assistant.SEND_TEXT, fields,
            alternate = Assistant.WHATSAPP.takeIf { via == null && onWhatsApp },
        )
        return when (confirm(confirmation)) {
            ConfirmAnswer.DENY -> declined()
            ConfirmAnswer.ALTERNATE -> whatsAppMessage(id, target, message, confirmed = true)
            else -> phone.sendText(target.number, message)
        }
    }

    /**
     * The user says yes in Noxi Vision first (already, when [confirmed]); then WhatsApp opens the chat
     * with the message written, shows it a moment, and screen control presses Send, without another
     * word. With screen control off, the user taps Send themselves, which is their yes.
     */
    private suspend fun whatsAppMessage(id: String, target: Target.Number, message: String, confirmed: Boolean): ActionOutcome {
        val who = target.name ?: target.number
        if (!screen.enabled.value) {
            return handOver {
                val opened = phone.writeOnWhatsApp(target.number, message, uiVisible)
                if (!opened.ok) {
                    opened
                } else {
                    ActionOutcome(
                        true,
                        "WhatsApp is open on the chat with $who, the message written in its box but not sent: Noxi Vision's screen " +
                            "control is off, so the user taps Send themselves (screen control: the app, Settings, Assistant).",
                    )
                }
            }
        }
        if (!confirmed) {
            val fields = listOf(ConfirmField("To", who), ConfirmField("Message", message))
            val answer = confirm(phoneConfirmation(id, ConfirmKind.TEXT, Assistant.WHATSAPP, "Send message", Assistant.SEND_TEXT, fields))
            if (answer == ConfirmAnswer.DENY) return declined()
        }
        return handOver {
            val opened = phone.writeOnWhatsApp(target.number, message, uiVisible)
            if (!opened.ok) {
                opened
            } else {
                // The user sees it written before it goes.
                delay(WHATSAPP_SHOWN_MS)
                screen.pressWhatsAppSend()
            }
        }
    }

    /**
     * An action that takes the user into another app or starts music: it waits until nothing is read
     * aloud (Claude may speak before acting), then runs; done, the session hears it handed over.
     */
    private suspend fun handOver(action: suspend () -> ActionOutcome): ActionOutcome {
        withTimeoutOrNull(QUIET_WAIT_MS) { speaking.first { !it } }
        val outcome = action()
        if (outcome.ok) _steps.tryEmit(ActionStep.HANDED_OVER)
        return outcome
    }

    private fun notOnWhatsApp(target: Target.Number) =
        ActionOutcome(false, "${target.name ?: target.number} is not on WhatsApp in the phone's contacts; the phone's own line works.")

    /** A tap that sends, pays or deletes is confirmed first; typing never goes into a password field. */
    private suspend fun actOnScreen(id: String, action: PhoneAction.ScreenAct): ActionOutcome {
        if (!screen.enabled.value) return ActionOutcome(false, SCREEN_CONTROL_OFF)
        val element = action.element?.let { number ->
            screen.element(number) ?: return ActionOutcome(false, "No element $number in the last reading: read the screen again.")
        }
        if (action.gesture == ScreenGesture.TYPE && element?.secret == true) {
            return ActionOutcome(false, "That is a password field: the user types passwords themselves.")
        }
        if (action.gesture == ScreenGesture.TAP && element != null && ScreenWords.isConsequential(element.label)) {
            val fields = listOf(ConfirmField("Button", element.label))
            val answer = confirm(phoneConfirmation(id, ConfirmKind.SCREEN, element.app, "Press", Assistant.SCREEN_ACTION, fields))
            if (answer == ConfirmAnswer.DENY) return declined()
        }
        return screen.act(action.gesture, action.element, action.text)
    }

    /**
     * Screen control off for an app that refuses to run beside it (a bank), or on again. Off at once;
     * on after the user's yes, as it lets Claude read other apps, and only if the phone may do it.
     */
    private suspend fun switchScreenControl(id: String, on: Boolean): ActionOutcome {
        if (!on) {
            return if (screen.turn(on = false)) {
                ActionOutcome(true, "Screen control is off: apps that refuse it, such as banks, open now. Turn it on again when the user is done.")
            } else {
                ActionOutcome(false, SCREEN_CONTROL_STAYS_ON)
            }
        }
        if (screen.enabled.value) return ActionOutcome(true, "Screen control is already on.")
        if (!screen.canTurnOn()) return ActionOutcome(false, SCREEN_CONTROL_NEEDS_USER)
        val fields = listOf(ConfirmField("Screen control", "On"))
        val answer = confirm(phoneConfirmation(id, ConfirmKind.SCREEN, "Noxi Vision", "Turn on", Assistant.SCREEN_CONTROL, fields))
        if (answer == ConfirmAnswer.DENY) return declined()
        return if (screen.turn(on = true)) ActionOutcome(true, "Screen control is on.") else ActionOutcome(false, SCREEN_CONTROL_NEEDS_USER)
    }

    private sealed interface Target {
        /** [contact]: who the number belongs to, when the phone knows. */
        data class Number(val name: String?, val number: String, val contact: Contact? = null) : Target

        data class Failed(val outcome: ActionOutcome) : Target
    }

    /**
     * The one contact the name means, with their mobile number; or a number as it is, named when it
     * is in the contacts (so it is not read out to the user).
     */
    private suspend fun resolve(to: String): Target {
        PhoneNumbers.dialable(to)?.let { number ->
            val known = if (permissions.isGranted(AppPermission.CONTACTS)) phone.contactForNumber(number) else null
            return Target.Number(known?.name, number, known)
        }
        if (!ensure(AppPermission.CONTACTS)) return Target.Failed(needs("contacts"))
        val found = phone.findContacts(to)
        val reachable = found.filter { it.bestPhone != null }
        val pick = reachable.filter { it.name.equals(to.trim(), ignoreCase = true) }.singleOrNull() ?: reachable.singleOrNull()
        return when {
            pick != null -> Target.Number(pick.name, pick.bestPhone!!.number, pick)
            found.isEmpty() -> Target.Failed(ActionOutcome(false, "No contact matches \"$to\"."))
            reachable.isEmpty() -> Target.Failed(ActionOutcome(false, "${found.first().name} has no phone number."))
            else -> Target.Failed(
                ActionOutcome(false, "Several contacts match \"$to\":\n${reachable.joinToString("\n") { it.line() }}\nAsk the user which one, then use their full name."),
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

        /** How long a WhatsApp message stays on screen, written, before it is sent. */
        const val WHATSAPP_SHOWN_MS = 1_500L

        /** How long an action that hands over waits for what is read aloud to end. */
        const val QUIET_WAIT_MS = 20_000L

        private const val SCREEN_CONTROL_STAYS_ON =
            "Screen control could not be turned off from the app: the user can tap the \"Screen control\" tile in Quick Settings, " +
                "or turn it off in Android's accessibility settings."

        private const val SCREEN_CONTROL_NEEDS_USER =
            "The phone can't turn screen control on by itself: the user taps the \"Screen control\" tile in Quick Settings, " +
                "or turns it on in the app, Settings, Assistant, Screen control."

        private const val SCREEN_CONTROL_OFF =
            "Noxi Vision's screen control is off: the user can turn it on in the app, Settings, Assistant, Screen control."

        private const val NO_NOTIFICATION_ACCESS =
            "Noxi Vision cannot see the phone's notifications yet: the user can allow it in the app, Settings, Assistant."

        private const val TAG = "NoxiVision"
    }
}
