import NoxiCore
import SwiftUI

/// Glasses (Android `GlassesContent`, PARITY H3–H8, J7): the paired glasses and their stream, this
/// app's registration with Meta AI and the one action it allows, the setup instructions, then what to
/// do next. iOS has no simulated glasses (MockDeviceKit is an Android debug tool).
struct GlassesPage: View {
    @ObservedObject var model: SettingsModel
    let onOpenSetup: () -> Void

    var body: some View {
        let glasses = model.glasses
        let registration = glasses.registration
        let stream: FrameSourceStatus? = model.source == .glasses ? model.cameraStatus : nil
        GroupedSection(nil) {
            NoxiCard {
                ListRow(
                    glasses.deviceName ?? SettingsStrings.glassesNoDevice,
                    subtitle: stream.map { SettingsStrings.glassesStream(frameStatusLabel($0)) },
                    subtitleColor: stream == .connected ? Graphite.success : Graphite.label3,
                    icon: .eyeglasses,
                    trailing: glasses.deviceConnected
                        ? AnyView(StatusChip(SettingsStrings.glassesPaired, color: Graphite.success, icon: .checkCircle))
                        : nil
                )
                RowDivider(inset: Spacing.rowInsetGlyph)
                ListRow(
                    SettingsStrings.glassesRegistration,
                    icon: .link,
                    value: registrationLabel(registration),
                    valueColor: registration == .registered ? Graphite.success : Graphite.warning
                )
                switch registration {
                case .unavailable, .notRegistered:
                    RowDivider(inset: Spacing.rowInsetGlyph)
                    ListRow(
                        SettingsStrings.glassesConnect,
                        icon: .openInNew,
                        chevron: true,
                        chevronIcon: .openInNew,
                        action: { model.connectGlasses() }
                    )
                case .registered:
                    RowDivider(inset: Spacing.rowInsetGlyph)
                    ListRow(
                        SettingsStrings.glassesDisconnect,
                        icon: .linkOff,
                        chevron: true,
                        chevronIcon: .openInNew,
                        action: { model.disconnectGlasses() }
                    )
                case .registering, .unregistering:
                    EmptyView()
                }
                RowDivider(inset: Spacing.rowInsetGlyph)
                ListRow(
                    SettingsStrings.glassesSetup,
                    icon: .menuBook,
                    chevron: true,
                    action: onOpenSetup
                )
            }
            if let denied = model.bluetoothDenied {
                DeniedNotice(
                    message: denied.permanently ? SettingsStrings.glassesBluetoothDeniedSettings : SettingsStrings.glassesBluetoothDenied,
                    showsSettings: denied.permanently,
                    onOpenSettings: { model.openAppSettings() }
                )
            }
            GlassesFooter(model: model)
        }
    }
}

/// What to do next (the old iOS footer), or the registration problem when there is one.
private struct GlassesFooter: View {
    @ObservedObject var model: SettingsModel
    @Environment(\.openURL) private var openURL

    var body: some View {
        let glasses = model.glasses
        if let problem = glasses.problem {
            VStack(alignment: .leading, spacing: 8) {
                SectionFooter(problemText(problem), color: Graphite.danger)
                if problem == .metaAiMissing, let url = URL(string: GlassesLinks.metaAIAppStore) {
                    PillButton(SettingsStrings.glassesGetMetaAI, small: true, icon: .openInNew) {
                        openURL(url)
                    }
                }
            }
        } else {
            SectionFooter(footerText(glasses))
        }
    }

    private func problemText(_ problem: GlassesRegistrationProblem) -> String {
        switch problem {
        case .metaAiMissing: return SettingsStrings.glassesProblemMetaAI
        case .unauthorized: return SettingsStrings.glassesProblemUnauthorized
        case .failed: return SettingsStrings.glassesProblemFailed
        }
    }

    private func footerText(_ glasses: GlassesInfo) -> String {
        let streaming = model.source == .glasses && model.cameraStatus == .connected
        if glasses.registration == .unavailable { return SettingsStrings.glassesFooterUnavailable }
        if model.source != .glasses || streaming { return SettingsStrings.glassesFooterDefault }
        if glasses.registration == .registered { return SettingsStrings.glassesFooterNotStreaming }
        return SettingsStrings.glassesFooterRegister
    }
}
