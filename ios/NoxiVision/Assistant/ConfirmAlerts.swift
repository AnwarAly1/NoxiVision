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
    nonisolated static let idKey = "noxivision.confirm.id"
    nonisolated private static let categoryPrefix = "noxivision.confirm."

    private let center = UNUserNotificationCenter.current()

    /** Once, at launch: one category per verb, as a notification's buttons cannot change. */
    static func register() {
        let categories = ConfirmVerb.allCases.map { verb in
            UNNotificationCategory(
                identifier: categoryPrefix + verb.rawValue,
                actions: [
                    UNNotificationAction(identifier: allowAction, title: verb.title, options: [.authenticationRequired]),
                    UNNotificationAction(identifier: denyAction, title: AssistantStrings.cancel, options: [.destructive]),
                ],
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

/** The yes button's word: Call, Send, or Allow (Android `confirmVerb`). */
enum ConfirmVerb: String, CaseIterable {
    case call
    case send
    case allow

    static func of(_ confirmation: Confirmation) -> ConfirmVerb {
        switch confirmation.kind {
        case .call: return .call
        case .text, .reply: return .send
        default: return confirmation.action.lowercased().hasPrefix("send") ? .send : .allow
        }
    }

    var title: String {
        switch self {
        case .call: return AssistantStrings.call
        case .send: return AssistantStrings.send
        case .allow: return AssistantStrings.allow
        }
    }
}
