import Foundation
import NoxiCore
import UserNotifications

/**
 * A confirmation while the app is away (Android `AndroidConfirmAlerts`, ARCHITECTURE.md §6.8): a
 * notification with what would go out, the verb and Cancel. The verb needs the iPhone unlocked
 * (`.authenticationRequired`), so nobody can say yes on a locked phone; iOS hides the details on the
 * lock screen unless the user chose to show previews there. A tap opens the app and its sheet.
 */
@MainActor
final class ConfirmAlerts {
    nonisolated static let allowAction = "noxivision.confirm.allow"
    nonisolated static let denyAction = "noxivision.confirm.deny"
    /** The other way offered (`Confirmation.alternate`), between the verb and Cancel. */
    nonisolated static let alternateAction = "noxivision.confirm.alternate"
    nonisolated static let idKey = "noxivision.confirm.id"
    nonisolated private static let categoryPrefix = "noxivision.confirm."

    private let center = UNUserNotificationCenter.current()

    /**
     * Once, at launch: one category per verb, as a notification's buttons cannot change. The verbs
     * beside another way ("Phone call", "Send as a text") also get its button, named for the only
     * one there is, WhatsApp. The iPhone cannot tell who has WhatsApp, so it offers none today.
     */
    static func register() {
        let categories = ConfirmVerb.allCases.map { verb in
            var actions = [UNNotificationAction(identifier: allowAction, title: verb.title, options: [.authenticationRequired])]
            if verb.offersAlternate {
                actions.append(UNNotificationAction(identifier: alternateAction, title: Assistant.whatsApp, options: [.authenticationRequired]))
            }
            actions.append(UNNotificationAction(identifier: denyAction, title: AssistantStrings.cancel, options: [.destructive]))
            return UNNotificationCategory(
                identifier: categoryPrefix + verb.rawValue,
                actions: actions,
                intentIdentifiers: [],
                options: [.customDismissAction]
            )
        }
        UNUserNotificationCenter.current().getNotificationCategories { existing in
            let others = existing.filter { !$0.identifier.hasPrefix(categoryPrefix) }
            UNUserNotificationCenter.current().setNotificationCategories(others.union(categories))
        }
    }

    /** True for one of these notifications. */
    nonisolated static func isConfirmation(_ categoryIdentifier: String) -> Bool { categoryIdentifier.hasPrefix(categoryPrefix) }

    func show(_ confirmation: Confirmation) {
        let content = UNMutableNotificationContent()
        content.title = AssistantStrings.title(confirmation)
        content.subtitle = confirmation.app
        content.body = confirmation.fields.map { "\($0.name): \($0.value)" }.joined(separator: "\n")
        content.sound = .default
        content.categoryIdentifier = Self.categoryPrefix + ConfirmVerb.of(confirmation).rawValue
        content.userInfo = [Self.idKey: confirmation.id]
        content.threadIdentifier = "noxivision.confirm"
        center.add(UNNotificationRequest(identifier: Self.identifier(confirmation.id), content: content, trigger: nil))
    }

    func cancel(_ id: String) {
        center.removeDeliveredNotifications(withIdentifiers: [Self.identifier(id)])
        center.removePendingNotificationRequests(withIdentifiers: [Self.identifier(id)])
    }

    private static func identifier(_ id: String) -> String { "confirm-" + id }
}

/** The yes button's word: Call, Send, Press, or Allow; "Phone call" and "Send as a text" beside WhatsApp (Android `confirmVerb`). */
enum ConfirmVerb: String, CaseIterable {
    case call
    case callPhone
    case send
    case sendText
    case press
    case allow

    static func of(_ confirmation: Confirmation) -> ConfirmVerb {
        if confirmation.kind == .call, confirmation.alternate != nil { return .callPhone }
        if confirmation.kind == .text, confirmation.alternate != nil { return .sendText }
        switch confirmation.kind {
        case .screen: return .press
        case .call: return .call
        case .text, .reply: return .send
        default: return confirmation.action.lowercased().hasPrefix("send") ? .send : .allow
        }
    }

    var title: String {
        switch self {
        case .call: return AssistantStrings.call
        case .callPhone: return AssistantStrings.callPhone
        case .send: return AssistantStrings.send
        case .sendText: return AssistantStrings.sendText
        case .press: return AssistantStrings.press
        case .allow: return AssistantStrings.allow
        }
    }

    /** The verb of the usual way, beside another one. */
    var offersAlternate: Bool { self == .callPhone || self == .sendText }
}
