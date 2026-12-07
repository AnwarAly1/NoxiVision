import NoxiCore
import SwiftUI

/// The app's screens (Android `AppNavHost`, `PermissionHost` and `MainActivity.setContent`): the
/// session, then Settings, its pages, the mode editor and the glasses setup, pushed on one stack;
/// a permission's rationale over them when one is asked for, and the assistant's confirmations
/// (ARCHITECTURE.md §6.8); the launch splash over everything.
struct RootView: View {
    @ObservedObject var session: SessionController
    @ObservedObject private var permissions: Permissions
    @State private var path: [Route] = []
    /// What Settings' pages share (Android's settings-graph view models): made fresh each time
    /// Settings opens, so an unsaved form does not outlive it.
    @State private var settings: SettingsScope?
    @State private var splash: Bool
    /// The permission whose rationale shows, kept while its sheet leaves.
    @State private var rationale: AppPermission?
    /// The request whose rationale was answered (Continue, Not now or swiped away): its sheet goes,
    /// also while iOS asks.
    @State private var answeredRequest: Int?

    enum Route: Hashable {
        case settings
        case page(SettingsPage)
        case modeEditor(modeId: String?)
        case glassesSetup
    }

    init(session: SessionController) {
        self.session = session
        _permissions = ObservedObject(wrappedValue: session.permissions)
        // Once per process, not over a session already running, not with Reduce Motion.
        _splash = State(initialValue: NoxiSplashGate.shouldPlay(sessionActive: session.state.connection.isActive))
    }

    var body: some View {
        NavigationStack(path: $path) {
            SessionScreen(session: session, onOpenSettings: openSettings)
                .navigationDestination(for: Route.self) { route in
                    destination(route)
                }
        }
        .noxiPermissionRationale(
            isPresented: rationaleShown,
            icon: PermissionStrings.icon(rationale ?? .camera),
            title: PermissionStrings.title(rationale ?? .camera),
            body: PermissionStrings.body(rationale ?? .camera),
            onContinue: {
                answeredRequest = permissions.requestNumber
                permissions.continueToSystemPrompt()
            },
            onNotNow: { permissions.notNow() }
        )
        .noxiConfirmations(session)
        .onAppear { rationale = permissions.pending ?? rationale }
        .onChange(of: permissions.pending) { rationale = permissions.pending ?? rationale }
        .noxiLaunchSplash(isPresented: $splash, gateway: session.settings.settings.server.mode == .gateway)
        .noxiTheme()
    }

    @ViewBuilder
    private func destination(_ route: Route) -> some View {
        if let settings {
            switch route {
            case .settings:
                SettingsScreen(
                    model: settings.model,
                    modes: settings.modes,
                    onBack: { pop(route) },
                    onOpenPage: { push(.page($0)) }
                )
            case .page(let page):
                SettingsPageScreen(
                    page: page,
                    model: settings.model,
                    modes: settings.modes,
                    onBack: { pop(route) },
                    onOpenModeEditor: { push(.modeEditor(modeId: $0)) },
                    onOpenGlassesSetup: { push(.glassesSetup) }
                )
            case .modeEditor(let modeId):
                ModeEditorScreen(
                    store: session.settings,
                    modeId: modeId,
                    // The Modes page, under the editor, shows the Undo toast.
                    onDelete: { settings.modes.delete($0) },
                    onClose: { pop(route) }
                )
            case .glassesSetup:
                GlassesSetupScreen(onClose: { pop(route) })
            }
        }
    }

    private func openSettings() {
        guard path.isEmpty else { return }
        settings = SettingsScope(session: session)
        path.append(.settings)
    }

    private func push(_ route: Route) {
        // A second tap while the page is arriving would push it twice.
        guard path.last != route else { return }
        path.append(route)
    }

    /// Only from the top: a second tap while a page is leaving would pop the page below it too.
    private func pop(_ route: Route) {
        guard path.last == route else { return }
        path.removeLast()
    }

    // MARK: - Permission rationale (Android `PermissionHost`)

    private var rationaleShown: Binding<Bool> {
        Binding(
            get: { permissions.pending != nil && answeredRequest != permissions.requestNumber },
            set: { shown in if !shown { answeredRequest = permissions.requestNumber } }
        )
    }
}

/// Settings' models, shared by its pages while it is open.
@MainActor
final class SettingsScope {
    let model: SettingsModel
    let modes: ModesModel

    init(session: SessionController) {
        model = SettingsModel(session: session)
        modes = ModesModel(store: session.settings)
    }
}
