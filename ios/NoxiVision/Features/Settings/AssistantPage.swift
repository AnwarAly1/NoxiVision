import NoxiCore
import SwiftUI

/// The assistant (Android `AssistantPage`, ARCHITECTURE.md §6.8): the phone's own tools and their
/// access, the tools allowed for good, the user's notes for Claude, the Claude account's connectors,
/// and this phone's key.
///
/// iOS: no app reads other apps' notifications, so the Messages section says so in place of
/// Android's notification access; reminders are notifications, so their row is notification access.
struct AssistantPage: View {
    @ObservedObject var model: SettingsModel
    @Environment(\.openURL) private var openURL

    var body: some View {
        GroupedSection(AssistantStrings.phone, footer: AssistantStrings.phoneHelp) {
            NoxiCard {
                let contacts = model.contactsGranted
                ListRow(
                    AssistantStrings.contacts,
                    icon: .person,
                    trailing: AnyView(
                        StatusValue(
                            contacts ? Graphite.success : Graphite.label3,
                            contacts ? AssistantStrings.allowed : AssistantStrings.notAllowed
                        )
                    ),
                    chevron: !contacts,
                    chevronIcon: model.contactsBlocked ? .openInNew : .chevronRight,
                    accessibilityHint: contacts ? nil : (model.contactsBlocked ? SettingsStrings.openAppSettings : AssistantStrings.contacts),
                    action: contacts ? nil : { model.requestContacts() }
                )
                RowDivider(inset: Spacing.rowInsetGlyph)
                let reminders = model.notificationsAllowed
                ListRow(
                    AssistantStrings.reminders,
                    subtitle: reminders ? AssistantStrings.remindersOn : AssistantStrings.remindersOff,
                    icon: .alarm,
                    trailing: AnyView(
                        StatusValue(
                            reminders ? Graphite.success : Graphite.label3,
                            reminders ? AssistantStrings.allowed : AssistantStrings.notAllowed
                        )
                    ),
                    chevron: !reminders,
                    chevronIcon: model.notificationsDenied ? .openInNew : .chevronRight,
                    accessibilityHint: reminders ? nil : (model.notificationsDenied ? SettingsStrings.openAppSettings : SettingsStrings.notificationsAllow),
                    action: reminders ? nil : (model.notificationsDenied ? { model.openAppSettings() } : { model.requestNotifications() })
                )
            }
        }
        GroupedSection(AssistantStrings.messages, footer: AssistantStrings.messagesHelp) {
            NoxiCard {
                ListRow(
                    AssistantStrings.messagesAccess,
                    icon: .notifications,
                    value: AssistantStrings.messagesUnavailable,
                    valueColor: Graphite.label3
                )
            }
        }
        GroupedSection(AssistantStrings.alwaysAllowed, footer: AssistantStrings.alwaysHelp) {
            NoxiCard {
                let tools = model.alwaysAllowed
                if tools.isEmpty {
                    ListRow(AssistantStrings.alwaysNone, titleColor: Graphite.label3)
                }
                ForEach(Array(tools.enumerated()), id: \.element) { index, tool in
                    if index > 0 { RowDivider() }
                    let described = Assistant.describeTool(tool)
                    ListRow(
                        described.action,
                        subtitle: described.app,
                        trailing: AnyView(
                            RowIconButton(.close, accessibilityLabel: AssistantStrings.alwaysForget(described.action)) {
                                model.forgetAlwaysAllowed(tool)
                            }
                        )
                    )
                }
            }
        }
        GroupedSection(AssistantStrings.memory, footer: AssistantStrings.memoryHelp) {
            NoxiCard {
                let notes = model.memory
                if notes.isEmpty {
                    ListRow(AssistantStrings.memoryNone, titleColor: Graphite.label3)
                }
                ForEach(Array(notes.enumerated()), id: \.element) { index, note in
                    if index > 0 { RowDivider() }
                    ListRow(
                        note,
                        trailing: AnyView(
                            RowIconButton(.close, accessibilityLabel: AssistantStrings.memoryForget(note)) {
                                model.forgetNote(note)
                            }
                        )
                    )
                }
            }
        }
        GroupedSection(AssistantStrings.accounts, footer: AssistantStrings.accountsHelp) {
            NoxiCard {
                ListRow(
                    AssistantStrings.connectors,
                    subtitle: AssistantStrings.connectorsShort,
                    leading: AnyView(IconTile(.mail)),
                    chevron: true,
                    chevronIcon: .openInNew,
                    accessibilityHint: AssistantStrings.openConnectors,
                    action: { if let url = URL(string: Self.connectorsUrl) { openURL(url) } }
                )
            }
        }
        GroupedSection(AssistantStrings.device, footer: AssistantStrings.deviceHelp) {
            NoxiCard {
                let id = model.deviceId
                ListRow(
                    AssistantStrings.key,
                    icon: .verifiedUser,
                    value: id.map { String($0.prefix(Self.deviceIdShown)) } ?? (model.deviceIdLoaded ? AssistantStrings.keyNone : ""),
                    valueColor: id == nil && model.deviceIdLoaded ? Graphite.warning : Graphite.label2
                )
            }
        }
        .onAppear { model.refreshDeviceId() }
    }

    private static let connectorsUrl = "https://claude.ai/settings/connectors"
    /// `noxivision.sh devices` shows the id's first 8 digits.
    private static let deviceIdShown = 8
}
