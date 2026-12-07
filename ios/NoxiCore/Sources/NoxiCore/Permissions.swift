import Foundation

/// Runtime permissions the app asks for at the moment of use (ARCHITECTURE.md §9). The comments name
/// Android's permissions; iOS maps each to its own prompt (or has none, e.g. notifications on iOS).
public enum AppPermission: String, CaseIterable, Codable, Hashable, Sendable {
    /// `ACCESS_LOCAL_NETWORK`, required on Android 17+ for any TCP to the LAN.
    case localNetwork = "LOCAL_NETWORK"

    /// `CAMERA`, for the phone camera preview and frames (PARITY C7).
    case camera = "CAMERA"

    /// `RECORD_AUDIO`, asked at the first mic tap (PARITY E8).
    case microphone = "MICROPHONE"

    /// `BLUETOOTH_CONNECT` (Android 12+), asked when switching to the glasses or registering them.
    case bluetooth = "BLUETOOTH"

    /// `POST_NOTIFICATIONS` (Android 13+), asked when the session service starts after a Connect tap.
    /// Without it the service still runs; only its notification is hidden.
    case notifications = "NOTIFICATIONS"

    /// Fine with coarse location (the user may allow only the approximate one, which counts as
    /// granted). Asked at the first Connect tap while sharing the location with Claude is on, and from
    /// Settings (ARCHITECTURE.md §6.7).
    case location = "LOCATION"

    /// `READ_CONTACTS`; iOS: Contacts. Asked when Claude first looks someone up, or calls or texts a name.
    case contacts = "CONTACTS"

    /// `CALL_PHONE`, asked before the first call. iOS needs none: it asks before each call itself.
    case callPhone = "CALL_PHONE"

    /// `SEND_SMS`, asked before the first text. iOS needs none: the user sends each text from its composer.
    case sms = "SMS"
}

public enum PermissionResult: String, CaseIterable, Codable, Hashable, Sendable {
    case granted = "GRANTED"
    case denied = "DENIED"
    case deniedPermanently = "DENIED_PERMANENTLY"
}

/// Bridges a permission request from non-UI code (controller, view models) to the UI, which shows the
/// rationale and the system prompt, then reports the result (Kotlin `PermissionCoordinator`).
///
/// Requests are served one at a time, in order. Kotlin exposes `pending` as a `StateFlow`; here it is
/// a property plus `onPendingChange`, called (outside the lock) each time it changes.
public final class PermissionCoordinator: @unchecked Sendable {
    private struct Entry {
        let id: UInt64
        let permission: AppPermission
        let continuation: CheckedContinuation<PermissionResult, Error>
    }

    private let lock = NSLock()
    private var entries: [Entry] = []
    private var cancelledIds: Set<UInt64> = []
    private var nextId: UInt64 = 0
    private var currentPending: AppPermission?
    private var pendingObserver: ((AppPermission?) -> Void)?

    public init() {}

    /// The permission the UI should ask for now, or nil.
    public var pending: AppPermission? {
        lock.lock()
        defer { lock.unlock() }
        return currentPending
    }

    /// Called with the new `pending` value each time it changes.
    public var onPendingChange: ((AppPermission?) -> Void)? {
        get {
            lock.lock()
            defer { lock.unlock() }
            return pendingObserver
        }
        set {
            lock.lock()
            pendingObserver = newValue
            lock.unlock()
        }
    }

    /// Waits until the UI reports a result. Requests are served one at a time. Throws
    /// `CancellationError` when the calling task is cancelled; `pending` is then cleared (or moves to
    /// the next request).
    public func request(_ permission: AppPermission) async throws -> PermissionResult {
        let id = makeId()
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<PermissionResult, Error>) in
                lock.lock()
                if cancelledIds.remove(id) != nil {
                    lock.unlock()
                    continuation.resume(throwing: CancellationError())
                    return
                }
                entries.append(Entry(id: id, permission: permission, continuation: continuation))
                let becameActive = entries.count == 1
                if becameActive { currentPending = permission }
                let observer = pendingObserver
                lock.unlock()
                if becameActive { observer?(permission) }
            }
        } onCancel: {
            cancel(id)
        }
    }

    /// The UI's answer. Ignored unless `permission` is the one pending.
    public func onResult(_ permission: AppPermission, _ result: PermissionResult) {
        lock.lock()
        guard let head = entries.first, currentPending == permission else {
            lock.unlock()
            return
        }
        entries.removeFirst()
        currentPending = entries.first?.permission
        let next = currentPending
        let observer = pendingObserver
        lock.unlock()
        head.continuation.resume(returning: result)
        // Kotlin clears `pending` when a request ends, then the next request sets it.
        observer?(nil)
        if let next { observer?(next) }
    }

    private func makeId() -> UInt64 {
        lock.lock()
        defer { lock.unlock() }
        nextId += 1
        return nextId
    }

    private func cancel(_ id: UInt64) {
        lock.lock()
        guard let index = entries.firstIndex(where: { $0.id == id }) else {
            cancelledIds.insert(id)
            lock.unlock()
            return
        }
        let entry = entries.remove(at: index)
        let wasActive = index == 0
        if wasActive { currentPending = entries.first?.permission }
        let next = currentPending
        let observer = pendingObserver
        lock.unlock()
        entry.continuation.resume(throwing: CancellationError())
        if wasActive {
            observer?(nil)
            if let next { observer?(next) }
        }
    }
}
