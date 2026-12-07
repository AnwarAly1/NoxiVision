import NoxiCore
import SwiftUI

/// The session (Android `SessionScreen` + `SessionContent`, DESIGN.md §9): the camera edge to edge
/// under the UI (the ground without camera access, PARITY C2); the status capsule and Settings at
/// the top; a banner when something needs saying; an empty state in the middle when there is
/// nothing to see; then the code banner, the quick actions and the caption over the camera; the
/// deck at the foot. The conversation opens as a sheet.
struct SessionScreen: View {
    @ObservedObject var session: SessionController
    let onOpenSettings: () -> Void

    /// The message being typed; kept while the sheet is closed, cleared once a message is accepted.
    @State private var draft = ""
    /// iOS shows the active mode's quick actions for 4 s after a mode change (PARITY I3); here after a wheel tap.
    @State private var quickActionTaps = 0
    @State private var recentModeChange = false
    /// The conversation sheet, and whether it opened to type.
    @State private var conversationOpen = false
    @State private var typing = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// iOS quick actions: visible 4 s, fading in over 0.2 s and out over 0.5 s.
    private static let quickActionsSeconds: TimeInterval = 4
    private static let quickActionsFadeIn: TimeInterval = 0.2
    private static let quickActionsFadeOut: TimeInterval = 0.5

    init(session: SessionController, onOpenSettings: @escaping () -> Void) {
        self.session = session
        self.onOpenSettings = onOpenSettings
    }

    var body: some View {
        let ui = SessionUiState(session.state)
        ZStack {
            Graphite.ground.ignoresSafeArea()
            if ui.showCameraPreview {
                PhoneCameraPreview(session: session.phoneCamera.session)
                    .ignoresSafeArea()
                    .accessibilityHidden(true)
            }
            if ui.showGlassesPreview {
                GlassesPreview(image: session.glassesPreview)
                    .ignoresSafeArea()
            }
            content(ui)
        }
        .toolbar(.hidden, for: .navigationBar)
        // The auto-connect (`onAppStart`) and onUiStarted / onUiStopped are the app's (NoxiVisionApp).
        // iOS buzzes on every code the camera reads (CameraManager.swift:218, PARITY D2).
        .onChange(of: session.state.codesRead) { NoxiHaptics.confirm() }
        .task(id: quickActionTaps) {
            guard quickActionTaps > 0 else { return }
            recentModeChange = true
            try? await Task.sleep(nanoseconds: UInt64(Self.quickActionsSeconds * 1_000_000_000))
            if !Task.isCancelled { recentModeChange = false }
        }
        .sheet(isPresented: $conversationOpen, onDismiss: { typing = false }) {
            ConversationSheet(
                entries: session.state.transcript,
                draft: $draft,
                sendEnabled: !session.state.awaitingReply,
                onSend: send,
                onNewConversation: { session.reset() },
                focusInput: typing,
                onClose: { conversationOpen = false }
            )
        }
    }

    @ViewBuilder
    private func content(_ ui: SessionUiState) -> some View {
        let setup = ui.mainButton == .setup
        let onCamera = ui.showCameraPreview || ui.showGlassesPreview
        let connected = ui.connection == .connected
        let idle = connected && ui.liveTranscript == nil && !ui.awaitingReply && ui.thinking == nil
        let quickActionsShown = !ui.activeMode.quickActions.isEmpty && (recentModeChange || (idle && ui.transcript.isEmpty))

        VStack(spacing: 0) {
            HStack(spacing: 0) {
                StatusCapsule(configured: ui.configured, connection: ui.connection, turn: ui.turn, onTap: onOpenSettings)
                Spacer(minLength: 12)
                RoundIconButton(
                    .settings,
                    accessibilityLabel: SessionStrings.openSettings,
                    container: onCamera ? Graphite.bar : Graphite.surface2,
                    pressedContainer: Graphite.surface3,
                    action: onOpenSettings
                )
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)

            if let banner = ui.banner {
                SessionBannerView(banner: banner, session: session, onOpenSettings: onOpenSettings, onToggleSource: toggleSource)
                    .padding(.horizontal, 16)
                    .padding(.top, 4)
                    .padding(.bottom, 8)
                    .transition(reduceMotion ? AnyTransition.identity : AnyTransition.opacity)
            }

            ZStack {
                if setup {
                    EmptyState.welcome(onOpenSettings: onOpenSettings)
                } else if connected, let notice = ui.cameraNotice {
                    CameraNoticeCard(
                        notice: notice,
                        onRequestCamera: { session.requestCameraAccess() },
                        onOpenAppSettings: { session.permissions.openAppSettings() },
                        onRetrySource: { session.retryFrameSource() },
                        onOpenSettings: onOpenSettings
                    )
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            if !setup {
                VStack(spacing: 8) {
                    if let toast = ui.codeToast {
                        CodeBanner(
                            toast: toast,
                            canSend: ui.canSendCode,
                            onCopied: { session.onCodeCopied() },
                            onSend: { session.sendScannedCode() },
                            onDismiss: { session.dismissCodeToast() }
                        )
                        .padding(.horizontal, 16)
                        .transition(reduceMotion ? AnyTransition.identity : AnyTransition.opacity)
                    }
                    if quickActionsShown {
                        QuickActionBar(mode: ui.activeMode) { action in
                            NoxiHaptics.tick()
                            session.sendText(action)
                        }
                        .transition(quickActionsTransition)
                    }
                    if let caption = captionContent(ui) {
                        SessionCaption(content: caption) {
                            typing = false
                            conversationOpen = true
                        }
                        .padding(.horizontal, 16)
                    }
                }
                .padding(.bottom, 12)
                SessionDeck(
                    modes: ui.modes,
                    activeMode: ui.activeMode,
                    onSelectMode: { mode in
                        if mode.id != ui.activeMode.id {
                            NoxiHaptics.tick()
                            session.selectMode(mode.id)
                        }
                        quickActionTaps += 1
                    },
                    mainButton: ui.mainButton,
                    micAvailable: ui.micAvailable,
                    source: ui.source,
                    sourceStatus: ui.frameStatus,
                    onType: {
                        typing = true
                        conversationOpen = true
                    },
                    onToggleSource: {
                        NoxiHaptics.tick()
                        toggleSource()
                    },
                    onMainButton: onMainButton,
                    onHoldStart: {
                        NoxiHaptics.firm()
                        session.startHoldToTalk()
                    },
                    onHoldEnd: {
                        NoxiHaptics.tick()
                        session.endHoldToTalk()
                    }
                )
            }
        }
        .noxiAnimation(Motion.standard(duration: Motion.fade), value: ui.banner)
        .noxiAnimation(Motion.standard(duration: Motion.fade), value: ui.codeToast)
    }

    private var quickActionsTransition: AnyTransition {
        if reduceMotion { return .identity }
        return .asymmetric(
            insertion: AnyTransition.opacity.animation(.easeInOut(duration: Self.quickActionsFadeIn)),
            removal: AnyTransition.opacity.animation(.easeInOut(duration: Self.quickActionsFadeOut))
        )
    }

    /// Sends the draft; it is cleared only when the message was accepted.
    private func send() {
        if session.sendText(draft) == .sent { draft = "" }
    }

    /// The deck's source button: phone ↔ glasses (PARITY H12).
    private func toggleSource() {
        session.selectFrameSource(session.state.source == .phone ? .glasses : .phone)
    }

    private func onMainButton(_ action: ShutterAction) {
        // iOS: a firmer tap when it interrupts a reply.
        if action == .speaking { NoxiHaptics.firm() } else { NoxiHaptics.tick() }
        switch action {
        case .setup: onOpenSettings()
        case .connect: session.connect()
        case .connecting: break
        case .retry: session.retryNow()
        case .talk, .listening, .speaking: session.onMicTap()
        case .cancel: session.cancelAwaitingReply()
        }
    }
}

/// iOS quick actions (ContentView.swift:249-292, PARITY I3; Android `QuickActionBar`): the active
/// mode's suggestions, on the camera's bar.
private struct QuickActionBar: View {
    let mode: NoxiCore.VisionMode
    let onAction: (String) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(Array(mode.quickActions.enumerated()), id: \.offset) { _, action in
                    NoxiChip(action, container: Graphite.bar) { onAction(action) }
                }
            }
            .padding(.horizontal, 16)
        }
    }
}

/// PARITY C7, C8: why Claude cannot see, with the way to fix it when there is one.
private struct CameraNoticeCard: View {
    let notice: CameraNotice
    let onRequestCamera: () -> Void
    let onOpenAppSettings: () -> Void
    let onRetrySource: () -> Void
    let onOpenSettings: () -> Void

    var body: some View {
        EmptyStateCard {
            NoxiIconView(.noPhotography, size: 36)
                .foregroundStyle(Graphite.label2)
            switch notice {
            case .accessNeeded(let permanently):
                Text(SessionStrings.cameraOffTitle)
                    .noxiText(.heading)
                    .foregroundStyle(Graphite.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(permanently ? SessionStrings.cameraOffBodySettings : SessionStrings.cameraOffBody)
                    .noxiText(.supporting)
                    .foregroundStyle(Graphite.label2)
                if permanently {
                    PillButton(SessionStrings.bannerActionAppSettings, style: .primary, small: true, action: onOpenAppSettings)
                } else {
                    PillButton(SessionStrings.cameraAllow, style: .primary, small: true, action: onRequestCamera)
                }
            case .unavailable(let error, let action):
                Text(SessionStrings.cameraUnavailable(frameErrorText(error)))
                    .noxiText(.supporting)
                    .foregroundStyle(Graphite.ink)
                if action == .retry {
                    PillButton(SessionStrings.bannerActionTryAgain, style: .primary, small: true, action: onRetrySource)
                } else if action == .openSettings {
                    PillButton(NoxiStrings.sessionActionOpenSettings, style: .primary, small: true, action: onOpenSettings)
                }
            }
        }
    }
}

/// A banner's words and its one action (Android `SessionBannerView`).
private struct SessionBannerView: View {
    let banner: SessionBanner
    @ObservedObject var session: SessionController
    let onOpenSettings: () -> Void
    let onToggleSource: () -> Void

    /// A Gateway error text can be a whole stack trace; the banner keeps the start.
    private static let gatewayErrorChars = 160

    private struct Action {
        let label: String
        let run: () -> Void
    }

    var body: some View {
        if case .rateLimited(let untilMs) = banner {
            RateLimitedBanner(untilMs: untilMs) { session.dismissBanner() }
        } else {
            let shown = content
            ErrorBanner(shown.message, actionLabel: shown.action?.label, onAction: shown.action?.run) { session.dismissBanner() }
        }
    }

    private var openSettings: Action { Action(label: NoxiStrings.sessionActionOpenSettings, run: onOpenSettings) }

    private var appSettings: Action {
        let session = session
        return Action(label: SessionStrings.bannerActionAppSettings, run: { session.permissions.openAppSettings() })
    }

    private var tryMicAgain: Action {
        let session = session
        return Action(label: SessionStrings.bannerActionTryAgain, run: { session.onMicTap() })
    }

    private var content: (message: String, action: Action?) {
        switch banner {
        case .setupNeeded:
            return (SessionStrings.bannerSetup, openSettings)
        case .tokenRejected:
            return (SessionStrings.bannerToken, openSettings)
        case .gatewayKeyRejected:
            return (SessionStrings.bannerGatewayKey, openSettings)
        case .wrongServer(let found):
            switch found {
            case .some(.channel): return (SessionStrings.bannerWrongServerChannel, openSettings)
            case .some(.gateway): return (SessionStrings.bannerWrongServerGateway, openSettings)
            case .none: return (SessionStrings.bannerWrongServerOther, openSettings)
            }
        case .notSent:
            return (SessionStrings.bannerNotSent, nil)
        case .rateLimited:
            // Drawn by `RateLimitedBanner`, which counts down.
            return (SessionStrings.bannerRateLimitOver, nil)
        case .gatewayError(let code, let message):
            guard let code else { return (SessionStrings.bannerGatewayInvalid, nil) }
            if let message {
                return (SessionStrings.bannerGatewayErrorMessage(code, String(message.prefix(Self.gatewayErrorChars))), nil)
            }
            return (SessionStrings.bannerGatewayError(code), nil)
        case .gatewayUnreachable:
            return (SessionStrings.bannerGatewayUnreachable, nil)
        case .replyTimeout:
            return (SessionStrings.bannerReplyTimeout, nil)
        case .micDenied(let permanently):
            if permanently { return (SessionStrings.bannerMicDeniedSettings, appSettings) }
            return (SessionStrings.bannerMicDenied, tryMicAgain)
        case .speechUnavailable:
            return (SessionStrings.bannerSpeechUnavailable, nil)
        case .speechError(let error):
            return (SessionStrings.bannerSpeechError(sttErrorText(error)), error == .languageUnavailable ? openSettings : nil)
        case .systemVoiceFallback(let languageTag):
            return (SessionStrings.bannerVoiceFallback(languageDisplayName(languageTag)), nil)
        case .elevenLabsFailed(let httpCode):
            switch httpCode {
            case .some(401): return (SessionStrings.bannerElevenLabsKey, openSettings)
            case .none: return (SessionStrings.bannerElevenLabsNoAnswer, nil)
            case .some(let code): return (SessionStrings.bannerElevenLabsFailed(code), nil)
            }
        case .noVoice:
            return (SessionStrings.bannerNoVoice, nil)
        case .bluetoothDenied(let permanently):
            if permanently { return (SessionStrings.bannerBluetoothDeniedSettings, appSettings) }
            return (SessionStrings.bannerBluetoothDenied, Action(label: SessionStrings.bannerActionTryAgain, run: onToggleSource))
        case .wakeWordUnavailable:
            return (SessionStrings.bannerWakeWordUnavailable, nil)
        case .mapsUnavailable:
            return (SessionStrings.bannerMapsUnavailable, nil)
        case .directionsBlocked:
            return (SessionStrings.bannerDirectionsBlocked, openSettings)
        }
    }
}

/// The Gateway's rate limit, counting the seconds down once per second.
private struct RateLimitedBanner: View {
    let untilMs: Int64
    let onDismiss: () -> Void
    @State private var seconds = 0

    private func left() -> Int {
        let nowMs = Int64(Date().timeIntervalSince1970 * 1_000)
        return max(0, Int((untilMs - nowMs + 999) / 1_000))
    }

    var body: some View {
        ErrorBanner(
            seconds > 0 ? SessionStrings.bannerRateLimited(seconds) : SessionStrings.bannerRateLimitOver,
            onDismiss: onDismiss
        )
        .task(id: untilMs) {
            seconds = left()
            while seconds > 0 {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                if Task.isCancelled { return }
                seconds = left()
            }
        }
    }
}

/// PARITY E7: the end of "Mic: …".
func sttErrorText(_ error: SttError) -> String {
    switch error {
    case .noSpeech: return SessionStrings.sttNoSpeech
    case .noPermission: return SessionStrings.sttNoPermission
    case .audio: return SessionStrings.sttAudio
    case .network: return SessionStrings.sttNetwork
    case .busy: return SessionStrings.sttBusy
    case .languageUnavailable: return SessionStrings.sttLanguage
    case .server: return SessionStrings.sttServer
    case .other: return SessionStrings.sttOther
    }
}

/// "Arabic (Morocco)" in the phone's language; the tag itself when the system has no name for it.
func languageDisplayName(_ tag: String) -> String {
    let name = Locale.current.localizedString(forIdentifier: tag) ?? ""
    return name.isEmpty ? tag : name
}
