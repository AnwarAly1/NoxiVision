import Combine
import Foundation
import NoxiCore

/**
 * The assistant (Android `AssistantController`, ARCHITECTURE.md §6.8). Over the Channel server
 * (PROTOCOL.md §1.8):
 * - Claude Code's permission prompts (sending an email, creating an invite) wait here for the user's
 *   answer, as a sheet, a notification, and aloud (`SessionController` reads them out and listens).
 *   Tools that only read may be allowed for good ("Always allow").
 * - The phone tools Claude calls run here: contacts, calls, texts, reminders, the Music app. A call
 *   or a text waits for the user's yes first.
 */
@MainActor
final class AssistantController: ObservableObject {
    /** The confirmation first in line, shown on the sheet and read aloud; nil when none waits. */
    @Published private(set) var pending: Confirmation?

    private let transport: RoutingConnection
    private let settings: SettingsStore
    private let permissions: Permissions
    private let phone = PhoneActions()
    private let alerts = ConfirmAlerts()

    /** Waiting for the user, in order; the first is `pending`. */
    private var queue: [Confirmation] = []
    /** Phone actions waiting for an answer. */
    private var waiters: [String: CheckedContinuation<ConfirmAnswer, Never>] = [:]
    private var expiries: [String: Task<Void, Never>] = [:]
    private var uiVisible = false

    init(transport: RoutingConnection, settings: SettingsStore, permissions: Permissions) {
        self.transport = transport
        self.settings = settings
        self.permissions = permissions
        transport.actions = Assistant.iosActions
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

    private func phoneConfirmation(_ id: String, kind: ConfirmKind, app: String, action: String, tool: String, fields: [ConfirmField]) -> Confirmation {
        Confirmation(
            id: id,
            origin: .phone,
            kind: kind,
            app: app,
            action: action,
            fields: fields,
            tool: tool,
            expiresAtMs: SessionController.nowMs() + Assistant.confirmTimeoutMs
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
        case .call(let to):
            switch await resolve(to) {
            case .failed(let outcome):
                return outcome
            case let .number(name, number):
                var fields = [ConfirmField("To", name ?? number)]
                if name != nil { fields.append(ConfirmField("Number", number)) }
                let answer = await confirm(phoneConfirmation(id, kind: .call, app: "Phone", action: "Call", tool: Assistant.call, fields: fields))
                return answer == .deny ? declined() : await phone.call(number)
            }
        case let .sendText(to, message):
            switch await resolve(to) {
            case .failed(let outcome):
                return outcome
            case let .number(name, number):
                var fields = [ConfirmField("To", name ?? number)]
                if name != nil { fields.append(ConfirmField("Number", number)) }
                fields.append(ConfirmField("Message", message))
                let answer = await confirm(phoneConfirmation(id, kind: .text, app: "Text message", action: "Send text", tool: Assistant.sendText, fields: fields))
                return answer == .deny ? declined() : await phone.sendText(number, message: message)
            }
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
        }
    }

    private enum Target {
        case number(name: String?, number: String)
        case failed(ActionOutcome)
    }

    /** A number as it is, or the one contact the name means, with their mobile number. */
    private func resolve(_ to: String) async -> Target {
        if let number = PhoneNumbers.dialable(to) { return .number(name: nil, number: number) }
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
            "Several contacts match \"\(to)\":\n\(reachable.map { $0.line() }.joined(separator: "\n"))\nAsk the user which one, then use the number."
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
}
