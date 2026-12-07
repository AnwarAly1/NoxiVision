import NoxiCore
import SwiftUI

/// Location (Android `LocationContent`, ARCHITECTURE.md §6.7): sharing where the phone is with each
/// message, and its access; then directions, which open in Google Maps, or Apple Maps when Google
/// Maps isn't installed.
///
/// iOS: an app in the background can open nothing, so directions found there arrive as a
/// notification; its row replaces Android's "Appear on top".
struct LocationPage: View {
    @ObservedObject var model: SettingsModel

    var body: some View {
        let share = model.location.shareWithClaude
        let granted = model.locationGranted
        let permanentlyDenied = model.locationDenied?.permanently == true
        GroupedSection(nil, footer: SettingsStrings.locationHelp) {
            NoxiCard {
                SwitchRow(
                    SettingsStrings.locationShare,
                    subtitle: SettingsStrings.locationShareShort,
                    isOn: Binding(get: { model.location.shareWithClaude }, set: { model.onShareLocationChange($0) })
                )
                if share {
                    RowDivider()
                    let accessAction: (() -> Void)? = granted
                        ? nil
                        : (permanentlyDenied ? { model.openAppSettings() } : { model.requestLocationAccess() })
                    ListRow(
                        SettingsStrings.locationAccess,
                        subtitle: granted ? nil : SettingsStrings.locationAccessNeeded,
                        trailing: AnyView(
                            StatusValue(
                                granted ? Graphite.success : Graphite.warning,
                                granted ? SettingsStrings.locationAllowed : SettingsStrings.locationNotAllowed
                            )
                        ),
                        chevron: !granted,
                        chevronIcon: permanentlyDenied ? .openInNew : .chevronRight,
                        accessibilityHint: granted ? nil : (permanentlyDenied ? SettingsStrings.openAppSettings : SettingsStrings.locationAllow),
                        action: accessAction
                    )
                }
            }
            if let denied = model.locationDenied {
                DeniedNotice(
                    message: denied.permanently ? SettingsStrings.locationDeniedSettings : SettingsStrings.locationDenied,
                    showsSettings: denied.permanently,
                    onOpenSettings: { model.openAppSettings() }
                )
            }
        }
        GroupedSection(SettingsStrings.sectionDirections, footer: SettingsStrings.directionsHelp) {
            NoxiCard {
                ListRow(
                    SettingsStrings.directionsMaps,
                    value: model.googleMapsInstalled ? SettingsStrings.directionsGoogleMaps : SettingsStrings.directionsAppleMaps
                )
                RowDivider()
                let allowed = model.notificationsAllowed
                let notificationsAction: (() -> Void)? = allowed
                    ? nil
                    : (model.notificationsDenied ? { model.openAppSettings() } : { model.requestNotifications() })
                ListRow(
                    SettingsStrings.notifications,
                    subtitle: allowed ? SettingsStrings.notificationsOnHelp : SettingsStrings.notificationsOffHelp,
                    trailing: AnyView(
                        StatusValue(
                            allowed ? Graphite.success : Graphite.warning,
                            allowed ? SettingsStrings.notificationsOn : SettingsStrings.notificationsOff
                        )
                    ),
                    chevron: !allowed,
                    chevronIcon: model.notificationsDenied ? .openInNew : .chevronRight,
                    accessibilityHint: allowed ? nil : (model.notificationsDenied ? SettingsStrings.openAppSettings : SettingsStrings.notificationsAllow),
                    action: notificationsAction
                )
            }
            if model.notificationsDenied && !model.notificationsAllowed {
                DeniedNotice(
                    message: SettingsStrings.notificationsDenied,
                    showsSettings: true,
                    onOpenSettings: { model.openAppSettings() }
                )
            }
        }
    }
}
