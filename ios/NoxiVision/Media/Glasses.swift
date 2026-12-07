import Combine
import Foundation
import MWDATCamera
import MWDATCore
import NoxiCore
import UIKit

// Meta Wearables Device Access Toolkit 1.1 for iOS. Every SDK name used here is from Meta's DAT
// documentation (v1.1): Wearables.configure(), Wearables.shared, registrationStateStream(),
// devicesStream(), startRegistration(), startUnregistration(), handleUrl(_:),
// checkPermissionStatus(_:), requestPermission(_:), createSession(deviceSelector:),
// AutoDeviceSelector(wearables:), DeviceSession.stateStream()/start()/stop(),
// addCamera(config:), StreamConfiguration(videoCodec:resolution:frameRate:), camera.stream,
// statePublisher / videoFramePublisher / errorPublisher .listen, VideoFrame.makeUIImage(),
// StreamState and StreamError cases.

/** Registration with Meta AI and the paired glasses (Android `GlassesManager`, PARITY H2–H4, H8). */
@MainActor
final class GlassesManager: ObservableObject {
    @Published private(set) var info = GlassesInfo()

    private var started = false
    private var tasks: [Task<Void, Never>] = []

    /** Once at launch: configures the SDK and follows registration and devices. */
    func start() {
        guard !started else { return }
        started = true
        do {
            try Wearables.configure()
        } catch {
            NSLog("NoxiVision: the glasses SDK did not start: \(error)")
            info = GlassesInfo(registration: .unavailable, problem: .failed)
            return
        }
        let wearables = Wearables.shared
        tasks.append(Task { @MainActor [weak self] in
            for await state in wearables.registrationStateStream() {
                self?.apply(state)
            }
        })
        tasks.append(Task { @MainActor [weak self] in
            for await devices in wearables.devicesStream() {
                guard let self else { return }
                self.info = GlassesInfo(
                    registration: self.info.registration,
                    deviceName: self.info.deviceName,
                    deviceConnected: !devices.isEmpty,
                    problem: self.info.problem
                )
            }
        })
    }

    /** Opens Meta AI to register this app (PARITY H3). */
    func startRegistration() {
        Task { @MainActor in
            do {
                try await Wearables.shared.startRegistration()
            } catch {
                NSLog("NoxiVision: registration did not start: \(error)")
                self.info = GlassesInfo(
                    registration: self.info.registration,
                    deviceName: self.info.deviceName,
                    deviceConnected: self.info.deviceConnected,
                    problem: .failed
                )
            }
        }
    }

    /** Opens Meta AI to remove this app's registration. */
    func startUnregistration() {
        Task { @MainActor in
            do {
                try await Wearables.shared.startUnregistration()
            } catch {
                NSLog("NoxiVision: unregistration did not start: \(error)")
            }
        }
    }

    /** Meta AI's callback after registration or a permission request. True when it was one. */
    func handle(url: URL) async -> Bool {
        do {
            return try await Wearables.shared.handleUrl(url)
        } catch {
            NSLog("NoxiVision: Meta AI callback failed: \(error)")
            return true
        }
    }

    private func apply(_ state: RegistrationState) {
        let registration: GlassesRegistration
        switch state {
        case .registered: registration = .registered
        case .registering: registration = .registering
        case .available: registration = .notRegistered
        case .unavailable: registration = .unavailable
        default: registration = .unavailable
        }
        info = GlassesInfo(
            registration: registration,
            deviceName: info.deviceName,
            deviceConnected: info.deviceConnected,
            problem: registration == .registered ? nil : info.problem
        )
    }
}

/**
 * The glasses' camera as a frame source (Android `GlassesSource`, PARITY H5–H11): registration
 * check → camera permission (asked in Meta AI) → DAT session → camera stream (raw, high, 30 fps)
 * → one JPEG every frame interval, and a preview while the session screen shows it.
 *
 * A session that ends by itself shows the error and starts again 3 s later; up to 3 attempts in a
 * row may fail before it waits for the user (PARITY H11). A session that streamed resets the count.
 */
@MainActor
final class GlassesSource {
    private(set) var status: FrameSourceStatus = .disconnected {
        didSet { if oldValue != status { onStatusChanged?(status) } }
    }

    var onStatusChanged: ((FrameSourceStatus) -> Void)?
    /** The newest preview picture, while the session screen shows the glasses. */
    var onPreview: ((UIImage?) -> Void)?

    static let frameRate: UInt = 30
    static let retryDelaySeconds: UInt64 = 3
    static let maxRetries = 3
    static let startTimeoutSeconds: UInt64 = 30
    /** A frame older than this is never sent. */
    static let staleFrameSeconds: TimeInterval = 3

    private var config = FrameConfig()
    private var runner: Task<Void, Never>?
    private var session: DeviceSession?
    private var tokens: [Any] = []
    private var latest: (jpeg: Data, at: TimeInterval)?
    private var lastJpegAt: TimeInterval = 0
    private var lastPreviewAt: TimeInterval = 0
    private var ended: CheckedContinuation<Attempt, Never>?
    private var streamed = false
    private var lastError: FrameError?

    private struct Attempt {
        let error: FrameError
        let streamed: Bool
    }

    /** Starts capturing. If already running, applies `config` without restarting. */
    func start(_ config: FrameConfig) {
        self.config = config
        guard runner == nil else { return }
        runner = Task { @MainActor [weak self] in await self?.runWithRetry() }
    }

    /** Stops capturing and drops the last frame, so a stale frame is never sent later. */
    func stop() {
        runner?.cancel()
        runner = nil
        finish(.glassesDisconnected)
        teardown()
        status = .disconnected
    }

    func latestJpeg() -> Data? {
        guard let latest, ProcessInfo.processInfo.systemUptime - latest.at < Self.staleFrameSeconds else { return nil }
        return latest.jpeg
    }

    private func runWithRetry() async {
        var retries = 0
        while !Task.isCancelled {
            let attempt = await runOnce()
            teardown()
            if Task.isCancelled { return }
            NSLog("NoxiVision: glasses session ended: \(attempt.error)")
            status = .error(attempt.error)
            if attempt.streamed { retries = 0 }
            if retries >= Self.maxRetries || !Self.retryable(attempt.error) { break }
            retries += 1
            try? await Task.sleep(nanoseconds: Self.retryDelaySeconds * 1_000_000_000)
        }
        runner = nil
    }

    private func runOnce() async -> Attempt {
        lastError = nil
        streamed = false
        let wearables = Wearables.shared
        guard wearables.registrationState == .registered else { return Attempt(error: .glassesNotRegistered, streamed: false) }
        status = .connecting
        if let denied = await cameraPermission() { return Attempt(error: denied, streamed: false) }
        if Task.isCancelled { return Attempt(error: .glassesDisconnected, streamed: false) }

        let session: DeviceSession
        do {
            session = try wearables.createSession(deviceSelector: AutoDeviceSelector(wearables: wearables))
        } catch {
            NSLog("NoxiVision: no glasses session: \(error)")
            return Attempt(error: .glassesNotFound, streamed: false)
        }
        self.session = session
        return await withCheckedContinuation { (continuation: CheckedContinuation<Attempt, Never>) in
            ended = continuation
            // Collected before start(), so no state is missed (Meta's guide).
            let states = session.stateStream()
            tokens.append(Task { @MainActor [weak self] in
                var active = false
                var cameraAdded = false
                for await state in states {
                    guard let self else { return }
                    switch state {
                    case .started:
                        active = true
                        if !cameraAdded {
                            cameraAdded = true
                            self.startCamera(session)
                        }
                    case .stopped:
                        if active { self.finish(self.lastError ?? .glassesDisconnected) }
                    default:
                        active = true
                    }
                }
            } as Task<Void, Never>)
            tokens.append(Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: Self.startTimeoutSeconds * 1_000_000_000)
                guard let self, !Task.isCancelled, !self.streamed else { return }
                self.finish(self.lastError ?? .glassesTimeout)
            } as Task<Void, Never>)
            do {
                try session.start()
            } catch {
                NSLog("NoxiVision: the glasses session did not start: \(error)")
                finish(.glassesNotFound)
            }
        }
    }

    /** Camera access granted in Meta AI (asked there if needed, PARITY H5). */
    private func cameraPermission() async -> FrameError? {
        let wearables = Wearables.shared
        do {
            var status = try await wearables.checkPermissionStatus(.camera)
            if status != .granted {
                status = try await wearables.requestPermission(.camera)
            }
            return status == .granted ? nil : .glassesPermissionDenied
        } catch {
            NSLog("NoxiVision: glasses camera permission failed: \(error)")
            return .glassesSdkError
        }
    }

    private func startCamera(_ session: DeviceSession) {
        let configuration = StreamConfiguration(videoCodec: .raw, resolution: .high, frameRate: Self.frameRate)
        // The SDK's camera and stream types are not named here: `Stream` would clash with Foundation's.
        do {
            guard let camera = Self.optional(try session.addCamera(config: configuration)) else {
                finish(.glassesSdkError)
                return
            }
            let stream = camera.stream
            tokens.append(stream.statePublisher.listen { [weak self] state in
                Task { @MainActor [weak self] in self?.onStreamState(state) }
            })
            tokens.append(stream.videoFramePublisher.listen { [weak self] frame in
                guard let image = frame.makeUIImage() else { return }
                Task { @MainActor [weak self] in self?.onFrame(image) }
            })
            tokens.append(stream.errorPublisher.listen { [weak self] error in
                Task { @MainActor [weak self] in self?.onStreamError(error) }
            })
            _ = try? stream.start()
        } catch {
            NSLog("NoxiVision: no glasses camera: \(error)")
            finish(.glassesSdkError)
        }
    }

    private func onStreamState(_ state: StreamState) {
        switch state {
        case .streaming:
            streamed = true
            status = .connected
        case .stopped:
            if streamed { finish(lastError ?? .glassesDisconnected) }
        default:
            break
        }
    }

    private func onStreamError(_ error: StreamError) {
        NSLog("NoxiVision: glasses stream error: \(error)")
        guard let mapped = Self.frameError(error) else { return }
        lastError = mapped
        status = .error(mapped)
    }

    private func onFrame(_ image: UIImage) {
        let now = ProcessInfo.processInfo.systemUptime
        if now - lastPreviewAt >= 1.0 / 15 {
            lastPreviewAt = now
            onPreview?(image)
        }
        let interval = Double(config.frameIntervalMs) / 1_000
        guard now - lastJpegAt >= interval else { return }
        lastJpegAt = now
        if let jpeg = image.jpegData(compressionQuality: CGFloat(config.jpegQuality) / 100) {
            latest = (jpeg, now)
        }
    }

    private func finish(_ error: FrameError) {
        let continuation = ended
        ended = nil
        continuation?.resume(returning: Attempt(error: error, streamed: streamed))
    }

    private func teardown() {
        for token in tokens {
            (token as? Task<Void, Never>)?.cancel()
        }
        tokens = []
        _ = try? session?.stop()
        session = nil
        latest = nil
        onPreview?(nil)
    }

    private static func optional<T>(_ value: T?) -> T? { value }

    /** DAT's stream errors as the app shows them (PARITY H10). Nil: the stream goes on. */
    private static func frameError(_ error: StreamError) -> FrameError? {
        switch error {
        case .deviceNotFound: return .glassesNotFound
        case .deviceNotConnected: return .glassesDisconnected
        case .permissionDenied: return .glassesPermissionDenied
        case .hingesClosed: return .glassesHingesClosed
        case .thermalHot, .peakPowerLimit: return .glassesHot
        case .batteryLow: return .glassesBatteryLow
        case .timeout: return .glassesTimeout
        case .videoStreamingError: return .glassesStreamFailed
        case .internalError: return .glassesSdkError
        case .photoCaptureFailed, .audioStreamingError: return nil
        default: return .glassesSdkError
        }
    }

    /** Waiting does not fix these: the user has to act. */
    private static func retryable(_ error: FrameError) -> Bool {
        switch error {
        case .glassesNotRegistered, .glassesPermissionDenied, .glassesUpdateRequired, .glassesMetaAiMissing, .glassesBluetoothDenied:
            return false
        default:
            return true
        }
    }
}
