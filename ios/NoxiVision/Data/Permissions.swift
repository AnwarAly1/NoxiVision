import AVFoundation
import Combine
import Contacts
import CoreBluetooth
import CoreLocation
import Foundation
import NoxiCore
import Speech
import UIKit
import UserNotifications

/**
 * Runtime permissions, asked at the moment of use with a rationale first (Android
 * `PermissionCoordinator` + `PermissionHost`, ARCHITECTURE.md §9). Non-UI code calls `request`;
 * the UI shows the rationale for `pending`, then calls `continueToSystemPrompt` or `notNow`.
 *
 * iOS asks only once: after a refusal only the Settings app can grant a permission, which is
 * reported as `deniedPermanently`. The local network has no API to ask for: iOS asks by itself at
 * the first connection to the LAN, so it counts as granted here.
 */
@MainActor
final class Permissions: NSObject, ObservableObject, CLLocationManagerDelegate {
    /** The permission whose rationale the UI shows now. */
    @Published private(set) var pending: AppPermission?
    /** Counts the rationales shown, so the UI can tell a new request for the same permission apart. */
    @Published private(set) var requestNumber = 0

    /** Location and notifications answer asynchronously; these are kept current. */
    @Published private(set) var locationStatus: CLAuthorizationStatus
    @Published private(set) var notificationsAllowed = false

    private var waiting: CheckedContinuation<PermissionResult, Never>?
    private var queue: [(AppPermission, CheckedContinuation<PermissionResult, Never>)] = []
    private let locationManager = CLLocationManager()
    private var locationContinuation: CheckedContinuation<Void, Never>?
    private var bluetoothManager: CBCentralManager?
    private var bluetoothContinuation: CheckedContinuation<Void, Never>?
    private var bluetoothDelegate: BluetoothAuthorizationDelegate?

    override init() {
        locationStatus = CLLocationManager().authorizationStatus
        super.init()
        locationManager.delegate = self
        locationStatus = locationManager.authorizationStatus
        refreshNotifications()
    }

    func isGranted(_ permission: AppPermission) -> Bool {
        switch permission {
        case .localNetwork:
            return true
        case .camera:
            return AVCaptureDevice.authorizationStatus(for: .video) == .authorized
        case .microphone:
            return AVAudioApplication.shared.recordPermission == .granted &&
                SFSpeechRecognizer.authorizationStatus() == .authorized
        case .bluetooth:
            return CBManager.authorization == .allowedAlways
        case .notifications:
            return notificationsAllowed
        case .location:
            return locationStatus == .authorizedWhenInUse || locationStatus == .authorizedAlways
        case .contacts:
            let status = CNContactStore.authorizationStatus(for: .contacts)
            if status == .authorized { return true }
            // iOS 18: the user may share only some contacts; those are enough to look people up.
            if #available(iOS 18.0, *), status == .limited { return true }
            return false
        case .callPhone, .sms:
            // iOS asks before each call, and the user sends each text from the composer.
            return true
        }
    }

    /** True when iOS will not show its prompt again: only the Settings app can change it. */
    func isDeniedForGood(_ permission: AppPermission) -> Bool {
        switch permission {
        case .localNetwork, .notifications, .callPhone, .sms:
            return false
        case .camera:
            let status = AVCaptureDevice.authorizationStatus(for: .video)
            return status == .denied || status == .restricted
        case .microphone:
            let speech = SFSpeechRecognizer.authorizationStatus()
            return AVAudioApplication.shared.recordPermission == .denied || speech == .denied || speech == .restricted
        case .bluetooth:
            return CBManager.authorization == .denied || CBManager.authorization == .restricted
        case .location:
            return locationStatus == .denied || locationStatus == .restricted
        case .contacts:
            let status = CNContactStore.authorizationStatus(for: .contacts)
            return status == .denied || status == .restricted
        }
    }

    /** Rationale, then the system prompt. One request at a time; a granted permission answers at once. */
    func request(_ permission: AppPermission) async -> PermissionResult {
        if isGranted(permission) { return .granted }
        if isDeniedForGood(permission) { return .deniedPermanently }
        return await withCheckedContinuation { continuation in
            queue.append((permission, continuation))
            if pending == nil { serveNext() }
        }
    }

    /** The rationale's Continue: the system prompt. */
    func continueToSystemPrompt() {
        guard let permission = pending else { return }
        Task { @MainActor in
            await askSystem(permission)
            if isGranted(permission) {
                finish(.granted)
            } else {
                finish(isDeniedForGood(permission) ? .deniedPermanently : .denied)
            }
        }
    }

    /** The rationale's Not now. */
    func notNow() {
        finish(.denied)
    }

    /** Opens this app's page in the Settings app, where a refused permission can be granted. */
    func openAppSettings() {
        guard let url = URL(string: UIApplication.openSettingsURLString) else { return }
        UIApplication.shared.open(url)
    }

    func refreshNotifications() {
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            let allowed = settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional
            Task { @MainActor [weak self] in self?.notificationsAllowed = allowed }
        }
    }

    private func serveNext() {
        guard pending == nil, !queue.isEmpty else { return }
        let (permission, continuation) = queue.removeFirst()
        if isGranted(permission) {
            continuation.resume(returning: .granted)
            serveNext()
            return
        }
        waiting = continuation
        requestNumber += 1
        pending = permission
    }

    private func finish(_ result: PermissionResult) {
        let continuation = waiting
        waiting = nil
        pending = nil
        continuation?.resume(returning: result)
        serveNext()
    }

    private func askSystem(_ permission: AppPermission) async {
        switch permission {
        case .localNetwork:
            return
        case .camera:
            _ = await AVCaptureDevice.requestAccess(for: .video)
        case .microphone:
            _ = await AVAudioApplication.requestRecordPermission()
            if SFSpeechRecognizer.authorizationStatus() == .notDetermined {
                await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
                    SFSpeechRecognizer.requestAuthorization { _ in continuation.resume() }
                }
            }
        case .bluetooth:
            guard CBManager.authorization == .notDetermined else { return }
            await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
                bluetoothContinuation = continuation
                let delegate = BluetoothAuthorizationDelegate { [weak self] in
                    self?.bluetoothContinuation?.resume()
                    self?.bluetoothContinuation = nil
                }
                bluetoothDelegate = delegate
                // Creating a central manager shows the system prompt; its first state update follows the answer.
                bluetoothManager = CBCentralManager(delegate: delegate, queue: nil)
            }
        case .notifications:
            _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
            let settings = await UNUserNotificationCenter.current().notificationSettings()
            notificationsAllowed = settings.authorizationStatus == .authorized || settings.authorizationStatus == .provisional
        case .contacts:
            _ = try? await CNContactStore().requestAccess(for: .contacts)
        case .callPhone, .sms:
            return
        case .location:
            guard locationManager.authorizationStatus == .notDetermined else { return }
            await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
                locationContinuation = continuation
                locationManager.requestWhenInUseAuthorization()
            }
        }
    }

    nonisolated func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        let status = manager.authorizationStatus
        Task { @MainActor [weak self] in
            guard let self else { return }
            self.locationStatus = status
            if status != .notDetermined {
                self.locationContinuation?.resume()
                self.locationContinuation = nil
            }
        }
    }
}

/** Reports when Bluetooth's authorization was answered (the central manager's first state). */
private final class BluetoothAuthorizationDelegate: NSObject, CBCentralManagerDelegate {
    private let answered: @MainActor () -> Void

    init(answered: @escaping @MainActor () -> Void) {
        self.answered = answered
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        guard CBManager.authorization != .notDetermined else { return }
        Task { @MainActor in self.answered() }
    }
}
