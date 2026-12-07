import NoxiCore
import SwiftUI

/// Settings' subjects, in the index's order (android/design/DECISIONS.md, 2026-12-06). iOS has no
/// Background page: no battery optimization to explain, and the notification it showed is on the
/// Location page here.
enum SettingsPage: String, CaseIterable, Hashable {
    case server
    case modes
    case camera
    case glasses
    case voice
    case location
    case assistant

    var title: String {
        switch self {
        case .server: return SettingsStrings.sectionServer
        case .modes: return SettingsStrings.sectionModes
        case .camera: return SettingsStrings.sectionCamera
        case .glasses: return SettingsStrings.sectionGlasses
        case .voice: return SettingsStrings.sectionVoice
        case .location: return SettingsStrings.sectionLocation
        case .assistant: return AssistantStrings.section
        }
    }

    var icon: NoxiIcon {
        switch self {
        case .server: return .lan
        case .modes: return .psychology
        case .camera: return .photoCamera
        case .glasses: return .eyeglasses
        case .voice: return .mic
        case .location: return .nearMe
        case .assistant: return .assistant
        }
    }
}

/// Settings as an index of subjects, as NoxForge's Settings is (Android `SettingsScreen`,
/// DESIGN.md §9): the connection first, the one thing people come here to do, then a row per
/// subject with what it is set to. A problem shows on its row, in its status colour. A row opens
/// the subject's page.
struct SettingsScreen: View {
    @ObservedObject var model: SettingsModel
    @ObservedObject var modes: ModesModel
    let onBack: () -> Void
    let onOpenPage: (SettingsPage) -> Void

    var body: some View {
        PageScaffold(SettingsStrings.title, compactTitle: false, onBack: onBack) {
            ConnectionCard(model: model)
            NoxiCard {
                ForEach(Array(SettingsPage.allCases.enumerated()), id: \.element) { index, page in
                    if index > 0 { RowDivider(inset: Spacing.rowInsetTile) }
                    let summary = settingsSummary(page, model: model, modes: modes)
                    SubjectRow(page.title, icon: page.icon, summary: summary.text, summaryColor: summary.color) {
                        onOpenPage(page)
                    }
                }
            }
            AboutFooter()
        }
        .refreshesSettingsOnReturn(model)
    }
}

/// A subject's page (Android `SettingsPageScreen`): the compact header, then the subject.
struct SettingsPageScreen: View {
    let page: SettingsPage
    @ObservedObject var model: SettingsModel
    @ObservedObject var modes: ModesModel
    let onBack: () -> Void
    let onOpenModeEditor: (String?) -> Void
    let onOpenGlassesSetup: () -> Void

    var body: some View {
        PageScaffold(page.title, compactTitle: true, toasts: page == .modes ? modes.toasts : nil, onBack: onBack) {
            switch page {
            case .server: ServerPage(model: model)
            case .modes: ModesPage(modes: modes, onOpenEditor: onOpenModeEditor)
            case .camera: CameraPage(model: model)
            case .glasses: GlassesPage(model: model, onOpenSetup: onOpenGlassesSetup)
            case .voice: VoicePage(model: model)
            case .location: LocationPage(model: model)
            case .assistant: AssistantPage(model: model)
            }
        }
        .refreshesSettingsOnReturn(model)
    }
}

extension View {
    /// Back from the Settings app or the App Store, notification and location access, the voices and
    /// Google Maps may have changed: read them again (Android `RefreshOnResume`).
    func refreshesSettingsOnReturn(_ model: SettingsModel) -> some View {
        modifier(SettingsRefreshModifier(model: model))
    }
}

private struct SettingsRefreshModifier: ViewModifier {
    let model: SettingsModel
    @Environment(\.scenePhase) private var scenePhase

    func body(content: Content) -> some View {
        content
            .onAppear { model.refreshBackground() }
            .onChange(of: scenePhase) {
                if scenePhase == .active { model.refreshBackground() }
            }
    }
}

/// The state of the connection, and the one action it allows.
private struct ConnectionCard: View {
    @ObservedObject var model: SettingsModel

    var body: some View {
        let connection = model.connection
        NoxiCard {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 2) {
                    ConnectionStatusView(connection, showDetail: true)
                    // Which server Auto found, or the fixed mode reached (PARITY J10).
                    if let type = model.serverType, connection.isActive {
                        Text(type == .gateway ? SettingsStrings.serverIsGateway : SettingsStrings.serverIsChannel)
                            .noxiText(.caption)
                            .foregroundStyle(Graphite.label3)
                            .padding(.leading, 16)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if connection.isActive {
                    PillButton(SettingsStrings.disconnect, small: true) { model.disconnect() }
                } else {
                    PillButton(SettingsStrings.connect, style: .primary, small: true) { model.connect() }
                }
            }
            .padding(.leading, 16)
            .padding(.trailing, 12)
            .padding(.vertical, 12)
        }
    }
}

/// What a subject is set to, in a line under its name; a problem in its status colour.
struct SettingsSummary {
    let text: String
    var color: Color = Graphite.label3
}

@MainActor
func settingsSummary(_ page: SettingsPage, model: SettingsModel, modes: ModesModel) -> SettingsSummary {
    switch page {
    case .server:
        if model.secretsUnreadable {
            return SettingsSummary(text: SettingsStrings.summaryServerSecret, color: Graphite.danger)
        }
        let host = model.host.trimmingCharacters(in: .whitespacesAndNewlines)
        if host.isEmpty {
            return SettingsSummary(text: SettingsStrings.summaryServerNone, color: Graphite.warning)
        }
        return SettingsSummary(text: SettingsStrings.summaryPair(host, connectionModeLabel(model.mode)))
    case .modes:
        return SettingsSummary(text: SettingsStrings.summaryModes(modes.active.name, modes.shownCount))
    case .camera:
        let source = model.source == .glasses ? SettingsStrings.sourceGlasses : SettingsStrings.sourcePhone
        let status = model.cameraStatus
        if case .error = status {
            return SettingsSummary(text: SettingsStrings.summaryPair(source, frameStatusLabel(status)), color: Graphite.danger)
        }
        return SettingsSummary(text: SettingsStrings.summaryCamera(source, Double(model.camera.frameIntervalMs) / 1000))
    case .glasses:
        let glasses = model.glasses
        let registration = registrationLabel(glasses.registration)
        return SettingsSummary(
            text: glasses.deviceName.map { SettingsStrings.summaryPair($0, registration) } ?? registration,
            color: glasses.problem != nil || model.bluetoothDenied != nil ? Graphite.warning : Graphite.label3
        )
    case .voice:
        if !model.speechAvailable {
            return SettingsSummary(text: SettingsStrings.summaryVoiceNone, color: Graphite.danger)
        }
        return SettingsSummary(
            text: SettingsStrings.summaryPair(
                model.speech.wakeWord ? SettingsStrings.summaryWakeOn
                    : model.speech.heyMeta ? SettingsStrings.summaryHeyMetaOn : SettingsStrings.summaryWakeOff,
                languageDisplayName(model.speech.languageTag)
            ),
            color: model.wakeMicDenied != nil ? Graphite.warning : Graphite.label3
        )
    case .location:
        let maps = model.googleMapsInstalled ? SettingsStrings.summaryMapsGoogle : SettingsStrings.summaryMapsApple
        if !model.location.shareWithClaude {
            return SettingsSummary(text: SettingsStrings.summaryPair(SettingsStrings.summaryLocationOff, maps))
        }
        if !model.locationGranted {
            return SettingsSummary(text: SettingsStrings.summaryPair(SettingsStrings.summaryLocationNeeded, maps), color: Graphite.warning)
        }
        return SettingsSummary(text: SettingsStrings.summaryPair(SettingsStrings.summaryLocationShared, maps))
    case .assistant:
        return SettingsSummary(text: AssistantStrings.summary)
    }
}

/// Android `modeLabel`.
func connectionModeLabel(_ mode: ConnectionMode) -> String {
    switch mode {
    case .auto: return SettingsStrings.modeAuto
    case .channel: return SettingsStrings.modeChannel
    case .gateway: return SettingsStrings.modeGateway
    }
}

/// Android `registrationLabel`. Not registered, and no glasses available to register yet: iOS also
/// says "Not registered".
func registrationLabel(_ registration: GlassesRegistration) -> String {
    switch registration {
    case .unavailable, .notRegistered: return SettingsStrings.glassesNotRegistered
    case .registering: return SettingsStrings.glassesRegistering
    case .registered: return SettingsStrings.glassesRegistered
    case .unregistering: return SettingsStrings.glassesUnregistering
    }
}
