import SwiftUI
import UIKit
import UserNotifications

/**
 * The app's entry (Android's `NoxiVisionApp` + `MainActivity`). One `AppModel` lives for the whole
 * process, as Android's singletons do: the session goes on while the app is in the background.
 */
@main
struct NoxiVisionApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView(session: appDelegate.model.session)
                .onOpenURL { url in
                    // Meta AI comes back here after registration (noxivision://…).
                    Task { _ = await appDelegate.model.glasses.handle(url: url) }
                }
                .onAppear { appDelegate.model.launch() }
        }
        .onChange(of: scenePhase) { _, phase in
            switch phase {
            case .active: appDelegate.model.session.onUiStarted()
            case .background: appDelegate.model.session.onUiStopped()
            default: break
            }
        }
    }
}

/** Everything that lives as long as the process. */
@MainActor
final class AppModel {
    let settings: SettingsStore
    let permissions: Permissions
    let glasses: GlassesManager
    let session: SessionController
    private var launched = false

    init() {
        settings = SettingsStore()
        permissions = Permissions()
        glasses = GlassesManager()
        session = SessionController(settings: settings, permissions: permissions, glasses: glasses)
    }

    /** Once: the glasses SDK, and the auto-connect (PARITY A8). */
    func launch() {
        guard !launched else { return }
        launched = true
        glasses.start()
        session.onAppStart()
    }
}

/**
 * Notifications: directions found while the app was in the background start Maps when the
 * notification is tapped (Android's directions notification, ARCHITECTURE.md §6.7).
 */
@MainActor
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    let model = AppModel()

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        return true
    }

    /** In the foreground the directions start at once, so a notification is only shown as a banner. */
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound])
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let info = response.notification.request.content.userInfo
        let link = info[Navigator.urlKey] as? String
        Task { @MainActor in
            if let link, let url = URL(string: link) {
                UIApplication.shared.open(url)
            }
            completionHandler()
        }
    }
}
