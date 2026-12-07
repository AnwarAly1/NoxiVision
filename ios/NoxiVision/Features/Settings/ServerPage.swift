import NoxiCore
import SwiftUI

/// Server (Android `ServerContent`, PARITY J1–J3, J10): where the computer is (an address on the
/// Wi-Fi, or an https one such as a Cloudflare Tunnel), which server it runs, the secret each
/// server asks for, then Save and Test side by side and what the test found. The fields are form
/// rows: the name on the left, the value typed on the right.
struct ServerPage: View {
    @ObservedObject var model: SettingsModel

    var body: some View {
        NoxiCard {
            FormTextRow(
                SettingsStrings.host,
                value: Binding(get: { model.host }, set: { model.onHostChange($0) }),
                placeholder: SettingsStrings.hostPlaceholder,
                error: model.hostError.map { fieldErrorText($0, invalid: SettingsStrings.errorHostInvalid) }
            )
            .keyboardType(.URL)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled()
            .submitLabel(.next)
            RowDivider()
            FormTextRow(
                SettingsStrings.port,
                value: Binding(get: { model.port }, set: { model.onPortChange($0) }),
                error: model.portError.map { fieldErrorText($0, invalid: SettingsStrings.errorPortInvalid) }
            )
            .keyboardType(.numberPad)
            RowDivider()
            SwitchRow(
                SettingsStrings.secure,
                subtitle: SettingsStrings.secureShort,
                isOn: Binding(get: { model.secure }, set: { model.onSecureChange($0) })
            )
        }
        GroupedSection(SettingsStrings.serverType, footer: modeHelp(model.mode)) {
            SegmentedControl(
                options: ConnectionMode.allCases,
                selected: model.mode,
                onSelect: { model.onModeChange($0) },
                label: { connectionModeLabel($0) }
            )
        }
        if model.mode != .gateway {
            GroupedSection(SettingsStrings.serverIsChannel, footer: SettingsStrings.tokenHelp) {
                NoxiCard {
                    FormTextRow(
                        SettingsStrings.token,
                        value: Binding(get: { model.token }, set: { model.onTokenChange($0) }),
                        placeholder: SettingsStrings.notSet,
                        error: model.tokenError.map { fieldErrorText($0, invalid: SettingsStrings.errorRequired) },
                        isSecure: !model.tokenVisible,
                        trailing: AnyView(
                            SecretRowActions(
                                visible: model.tokenVisible,
                                pasteLabel: SettingsStrings.tokenPaste,
                                showLabel: SettingsStrings.tokenShow,
                                hideLabel: SettingsStrings.tokenHide,
                                onPaste: { model.onTokenChange($0) },
                                onToggleVisible: { model.tokenVisible.toggle() }
                            )
                        )
                    )
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.done)
                }
            }
        }
        if model.mode != .channel {
            GroupedSection(SettingsStrings.serverIsGateway, footer: SettingsStrings.gatewayKeyHelp) {
                NoxiCard {
                    FormTextRow(
                        SettingsStrings.gatewayKey,
                        value: Binding(get: { model.gatewayKey }, set: { model.onGatewayKeyChange($0) }),
                        placeholder: SettingsStrings.optional,
                        isSecure: !model.gatewayKeyVisible,
                        trailing: AnyView(
                            SecretRowActions(
                                visible: model.gatewayKeyVisible,
                                pasteLabel: SettingsStrings.gatewayKeyPaste,
                                showLabel: SettingsStrings.gatewayKeyShow,
                                hideLabel: SettingsStrings.gatewayKeyHide,
                                onPaste: { model.onGatewayKeyChange($0) },
                                onToggleVisible: { model.gatewayKeyVisible.toggle() }
                            )
                        )
                    )
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.done)
                }
            }
        }
        VStack(alignment: .leading, spacing: 12) {
            if model.secretsUnreadable {
                SectionFooter(SettingsStrings.secretsUnreadable, color: Graphite.danger)
            }
            HStack(spacing: 8) {
                PillButton(model.dirty ? SettingsStrings.save : SettingsStrings.saved, style: .primary, fullWidth: true) {
                    model.save()
                }
                .disabled(!model.dirty)
                PillButton(model.test == .running ? SettingsStrings.testing : SettingsStrings.test, fullWidth: true) {
                    model.testConnection()
                }
                .disabled(model.test == .running)
            }
            TestResultView(test: model.test)
        }
    }

    private func modeHelp(_ mode: ConnectionMode) -> String {
        switch mode {
        case .auto: return SettingsStrings.modeAutoHelp
        case .channel: return SettingsStrings.modeChannelHelp
        case .gateway: return SettingsStrings.modeGatewayHelp
        }
    }

    private func fieldErrorText(_ error: FieldError, invalid: String) -> String {
        switch error {
        case .required: return SettingsStrings.errorRequired
        case .invalid: return invalid
        }
    }
}

/// What the last test found, or that it is running.
private struct TestResultView: View {
    let test: ConnectionTestState

    var body: some View {
        switch test {
        case .idle:
            EmptyView()
        case .running:
            HStack(spacing: 8) {
                NoxiSpinner(color: Graphite.ink, size: 18)
                Text(SettingsStrings.testing)
                    .noxiText(.supporting)
                    .foregroundStyle(Graphite.label2)
            }
        case .done(let result):
            ResultLine(ok: Self.isOk(result), text: testResultText(result))
        }
    }

    private static func isOk(_ result: ConnectionTestResult) -> Bool {
        switch result {
        case .channelOk, .gatewayOk: return true
        default: return false
        }
    }
}

/// Android `testResultText`.
func testResultText(_ result: ConnectionTestResult) -> String {
    switch result {
    case .channelOk(_, let serverTts):
        let tts: String
        switch serverTts {
        case true?: tts = SettingsStrings.testTtsOn
        case false?: tts = SettingsStrings.testTtsOff
        case nil: tts = SettingsStrings.testTtsUnknown
        }
        return SettingsStrings.testOk(tts)
    case .tokenRejected: return SettingsStrings.testToken
    case .unreachable(let reason): return SettingsStrings.testUnreachable(unreachableText(reason))
    case .httpError(let code): return SettingsStrings.testHttp(code)
    case .gatewayOk: return SettingsStrings.testGatewayOk
    case .gatewayKeyRejected: return SettingsStrings.testGatewayKey
    case .wrongServer(let found): return found == .gateway ? SettingsStrings.testWrongGateway : SettingsStrings.testWrongChannel
    case .unknownServer: return SettingsStrings.testUnknown
    case .noHandshake: return SettingsStrings.testNoHandshake
    case .notPaired: return AssistantStrings.testNotPaired
    case .invalidAddress: return SettingsStrings.testInvalid
    }
}
