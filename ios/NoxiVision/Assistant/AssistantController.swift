import Combine
import Foundation
import NoxiCore

/** take_photo (Android `CameraCapture`): the session's cameras. */
@MainActor
protocol CameraCapture: AnyObject {
    func takePhoto() async -> ActionOutcome
}

/**
 * The assistant (Android `AssistantController`, ARCHITECTURE.md §6.8). Over the Channel server
 * (PROTOCOL.md §1.8):
 * - Claude Code's permission prompts (sending an email, creating an invite) wait here for the user's
 *   answer, as a sheet, a notification, and aloud (`SessionController` reads them out and listens).
 *   Tools that only read may be allowed for good ("Always allow").
 * - The phone tools Claude calls run here: contacts, calls, texts, reminders, the Music app, apps
 *   opened by name, photos with the glasses, the user's notes for Claude (remember, forget). A call
 *   or a message waits for the user's yes first.
 *   WhatsApp: iOS lets no app start a WhatsApp call or press its Send, so the alternate is never
 *   offered here; a message asked for on WhatsApp opens its chat, written, for the user to send.
 *   Videos and the screen are Android's.
 * - What Claude is told about the phone (the apps it opens, the user's notes) goes in `hello`, again
 *   on each change.
 */
@MainActor
final class AssistantController: ObservableObject {
    /** The confirmation first in line, shown on the sheet and read aloud; nil when none waits. */
    @Published private(set) var pending: Confirmation?

    private let transport: RoutingConnection
    private let settings: SettingsStore
    private let permissions: Permissions
    private let phone = PhoneActions()
    private let apps = AppLauncher()
    private let alerts = ConfirmAlerts()
    /** The session's cameras, for take_photo. */
    weak var capture: CameraCapture?

    /** Waiting for the user, in order; the first is `pending`. */
    private var queue: [Confirmation] = []
    /** Phone actions waiting for an answer. */
    private var waiters: [String: CheckedContinuation<ConfirmAnswer, Never>] = [:]
    private var expiries: [String: Task<Void, Never>] = [:]
    private var uiVisible = false
    private var cancellables = Set<AnyCancellable>()

    init(transport: RoutingConnection, settings: SettingsStore, permissions: Permissions) {
        self.transport = transport
        self.settings = settings
        self.permissions = permissions
        transport.actions = Assistant.iosActions
        // What Claude is told about the phone: the apps it opens and the user's notes, again on each change.
        settings.$settings
            .map(\.assistant.memory)
            .removeDuplicates()
            .sink { memory in
                transport.setProfile(PhoneProfile(device: AppLauncher.phoneName, apps: AppLauncher.apps, memory: memory))
            }
            .store(in: &cancellables)
    }

    /** The user's answer, from the sheet, a notification or their voice. */
    func answer(_ id: String, _ answer: ConfirmAnswer) {
        guard let confirmation = queue.first(where: { $0.id == id }) else { return }
        NSLog("NoxiVision: confirmation \(confirmation.tool): \(answer.rawValue.lowercased())")
        waiters.removeValue(forKey: id)?.resume(returning: answer)
        remove(id)
        guard confirmation.origin == .prompt else { return }
        transport.answerConfirm(id: id, allow: answer != .deny)
        if answer == .always, confirmation.offerAlways {
            var assistant = settings.settings.assistant
            assistant.alwaysAllowed.insert(confirmation.tool)
            settings.updateAssistant(assistant)
        }
    }

    /** The app's screen is visible: confirmations show on it, otherwise as notifications. */
    func setUiVisible(_ visible: Bool) {
        guard uiVisible != visible else { return }
        uiVisible = visible
        guard let head = pending else { return }
        if visible { alerts.cancel(head.id) } else { showAlert(head) }
    }

    /** Without a connection nothing can be answered: the server asks again on the next one. */
    func onConnection(_ state: ConnectionState) {
        guard state != .connected, !queue.isEmpty else { return }
        for confirmation in queue {
            waiters.removeValue(forKey: confirmation.id)?.resume(returning: .deny)
            remove(confirmation.id)
        }
    }

    func onEvent(_ event: ServerEvent) {
        switch event {
        case .confirmRequest(let prompt):
            onPrompt(prompt)
        case .confirmClosed(let id):
            // Answered on another phone, or the server stopped waiting.
            waiters.removeValue(forKey: id)?.resume(returning: .deny)
            remove(id)
        case let .actionRequest(id, name, args):
            Task { @MainActor in
                let outcome = await self.run(name, id: id, args: args)
                NSLog("NoxiVision: action \(name): \(outcome.ok ? "done" : "failed")")
                self.transport.sendActionResult(id: id, ok: outcome.ok, text: outcome.text)
            }
        default:
            break
        }
    }

    private func onPrompt(_ prompt: ConfirmPrompt) {
        // Sent again after a reconnect.
        guard !queue.contains(where: { $0.id == prompt.id }) else { return }
        if settings.settings.assistant.alwaysAllowed.contains(prompt.tool), Assistant.isReadOnlyTool(prompt.tool) {
            transport.answerConfirm(id: prompt.id, allow: true)
            return
        }
        enqueue(Assistant.confirmationFor(prompt, nowMs: SessionController.nowMs()))
    }

    private func enqueue(_ confirmation: Confirmation) {
        queue.append(confirmation)
        let id = confirmation.id
        let waitMs = max(0, confirmation.expiresAtMs - SessionController.nowMs())
        expiries[id] = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(waitMs) * 1_000_000)
            guard let self, !Task.isCancelled else { return }
            self.waiters.removeValue(forKey: id)?.resume(returning: .deny)
            self.remove(id)
        }
        refresh()
    }

    private func remove(_ id: String) {
        expiries.removeValue(forKey: id)?.cancel()
        let before = queue.count
        queue.removeAll { $0.id == id }
        guard queue.count != before else { return }
        alerts.cancel(id)
        refresh()
    }

    private func refresh() {
        let head = queue.first
        guard pending?.id != head?.id else { return }
        pending = head
        if let head, !uiVisible { showAlert(head) }
    }

    private func showAlert(_ confirmation: Confirmation) {
        guard permissions.notificationsAllowed else { return }
        alerts.show(confirmation)
    }

    /** Waits for the user's answer to a phone action; no answer in time is a "no". */
    private func confirm(_ confirmation: Confirmation) async -> ConfirmAnswer {
        await withCheckedContinuation { continuation in
            waiters[confirmation.id] = continuation
            enqueue(confirmation)
        }
    }

    private func phoneConfirmation(
        _ id: String,
        kind: ConfirmKind,
        app: String,
        action: String,
        tool: String,
        fields: [ConfirmField],
        alternate: String? = nil
    ) -> Confirmation {
        Confirmation(
            id: id,
            origin: .phone,
            kind: kind,
            app: app,
            action: action,
            fields: fields,
            tool: tool,
            expiresAtMs: SessionController.nowMs() + Assistant.confirmTimeoutMs,
            alternate: alternate
        )
    }

    // MARK: - The phone's tools

    private func run(_ name: String, id: String, args: [String: String]) async -> ActionOutcome {
        let now = SessionController.nowMs()
        switch PhoneAction.parse(name, args, nowMs: now, timeZone: .current) {
        case .invalid(let reason):
            return ActionOutcome(false, reason)
        case .ok(let action):
            return await perform(id, action, nowMs: now)
        }
    }

    private func perform(_ id: String, _ action: PhoneAction, nowMs: Int64) async -> ActionOutcome {
        switch action {
        case .findContact(let query):
            guard await ensure(.contacts) else { return needs("contacts") }
            let found = await phone.findContacts(query)
            return found.isEmpty
                ? ActionOutcome(true, "No contact matches \"\(query)\".")
                : ActionOutcome(true, found.map { $0.line() }.joined(separator: "\n"))
        case let .call(to, via):
            // iOS lets no app start a WhatsApp call: the phone's line only.
            if via == .whatsApp { return ActionOutcome(false, Self.noWhatsAppCalls) }
            switch await resolve(to) {
            case .failed(let outcome):
                return outcome
            case let .number(name, number):
                var fields = [ConfirmField("To", name ?? number)]
                if name != nil { fields.append(ConfirmField("Number", number)) }
                let answer = await confirm(phoneConfirmation(id, kind: .call, app: "Phone", action: "Call", tool: Assistant.call, fields: fields))
                return answer == .deny ? declined() : await phone.call(number)
            }
        case let .sendText(to, message, via):
            switch await resolve(to) {
            case .failed(let outcome):
                return outcome
            case let .number(name, number):
                if via == .whatsApp { return await whatsAppMessage(id, name: name, number: number, message: message) }
                var fields = [ConfirmField("To", name ?? number)]
                if name != nil { fields.append(ConfirmField("Number", number)) }
                fields.append(ConfirmField("Message", message))
                let answer = await confirm(phoneConfirmation(id, kind: .text, app: "Text message", action: "Send text", tool: Assistant.sendText, fields: fields))
                return answer == .deny ? declined() : await phone.sendText(number, message: message)
            }
        case .openApp(let name):
            return await apps.open(name)
        case let .playMusic(query, app):
            return await apps.playMusic(query, app: app)
        case .takePhoto:
            return await capture?.takePhoto() ?? ActionOutcome(false, "No camera can take it now.")
        case .recordVideo:
            return ActionOutcome(false, "Recording videos is Android only: on iPhone, take_photo takes photos with the glasses.")
        case .readScreen, .screenAct:
            return ActionOutcome(false, "Reading and acting on the screen is Android only: iOS lets no app see or touch other apps.")
        case let .setReminder(text, atMs):
            // A reminder is a notification: without them it would ring unseen and unheard.
            let shown = await ensure(.notifications)
            let set = await phone.setReminder(atMs: atMs, text: text)
            let when = PhoneAction.describe(atMs: atMs, nowMs: nowMs, timeZone: .current)
            if !shown {
                return ActionOutcome(true, "Reminder set for \(when), but notifications are off for Noxi Vision, so it will not show. Ask the user to allow them.")
            }
            return set.ok ? ActionOutcome(true, "Reminder set for \(when): \(text).") : set
        case .media(let command):
            return phone.media(command)
        case .remember(let note):
            return changeMemory { Memory.remember($0, note) }
        case .forget(let note):
            return changeMemory { Memory.forget($0, note) }
        }
    }

    /** The user's notes for Claude, kept in settings; the result lists them as they are now. */
    private func changeMemory(_ change: ([String]) -> Memory.Change) -> ActionOutcome {
        var current = settings.settings.assistant
        switch change(current.memory) {
        case let .done(notes, text):
            if notes != current.memory {
                current.memory = notes
                settings.updateAssistant(current)
            }
            NSLog("NoxiVision: memory: \(notes.count) notes")
            return ActionOutcome(true, text)
        case .refused(let text):
            return ActionOutcome(false, text)
        }
    }

    /**
     * A message on WhatsApp, confirmed here first. iOS lets no app press WhatsApp's Send, so on the
     * yes WhatsApp opens on the chat with the message written, and the user sends it there (Android
     * sends it itself, with screen control).
     */
    private func whatsAppMessage(_ id: String, name: String?, number: String, message: String) async -> ActionOutcome {
        if let problem = phone.whatsAppProblem(number) { return problem }
        let who = name ?? number
        let fields = [ConfirmField("To", who), ConfirmField("Message", message)]
        let answer = await confirm(phoneConfirmation(id, kind: .text, app: Assistant.whatsApp, action: "Send message", tool: Assistant.sendText, fields: fields))
        if answer == .deny { return declined() }
        return await phone.writeOnWhatsApp(number, message: message, who: who)
    }

    private enum Target {
        case number(name: String?, number: String)
        case failed(ActionOutcome)
    }

    /**
     * The one contact the name means, with their mobile number; or a number as it is, named when it
     * is in the contacts (so it is not read out to the user).
     */
    private func resolve(_ to: String) async -> Target {
        if let number = PhoneNumbers.dialable(to) {
            let known = permissions.isGranted(.contacts) ? await phone.contactForNumber(number) : nil
            return .number(name: known?.name, number: number)
        }
        guard await ensure(.contacts) else { return .failed(needs("contacts")) }
        let found = await phone.findContacts(to)
        let reachable = found.filter { $0.bestPhone != nil }
        let exact = reachable.filter { $0.name.lowercased() == to.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() }
        if let pick = exact.count == 1 ? exact.first : (reachable.count == 1 ? reachable.first : nil), let phone = pick.bestPhone {
            return .number(name: pick.name, number: phone.number)
        }
        if found.isEmpty { return .failed(ActionOutcome(false, "No contact matches \"\(to)\".")) }
        if reachable.isEmpty { return .failed(ActionOutcome(false, "\(found[0].name) has no phone number.")) }
        return .failed(ActionOutcome(
            false,
            "Several contacts match \"\(to)\":\n\(reachable.map { $0.line() }.joined(separator: "\n"))\nAsk the user which one, then use their full name."
        ))
    }

    /** The permission is granted, or asked now while the app is on screen (rationale first). */
    private func ensure(_ permission: AppPermission) async -> Bool {
        if permissions.isGranted(permission) { return true }
        guard uiVisible else { return false }
        return await permissions.request(permission) == .granted
    }

    private func needs(_ what: String) -> ActionOutcome {
        ActionOutcome(false, "Noxi Vision has no permission for \(what) on the phone yet. Ask the user to open the app and try again: it will ask them.")
    }

    private func declined() -> ActionOutcome { ActionOutcome(false, "declined: the user said no") }

    private static let noWhatsAppCalls =
        "WhatsApp calls are Android only: iOS lets no app start one. A call on the phone's own line works (leave out via)."
}
