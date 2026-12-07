import Combine
import Foundation
import MWDATCore
import NoxiCore

// Meta Wearables DAT 1.1 for iOS, voice invocations (development and beta release channels only).
// Every SDK name used here is in MWDATCore 1.1.0's interface and Meta's voice-invocations guide:
// VoiceInvocationsStream(wearables:) and start(deviceIdentifier:) (both throw), stop(),
// invocationsPublisher / errorPublisher .listen, LaunchApp.responseHandle.sendSuccess(actionOutput:)
// (async -> Bool), VoiceInvocationError's cases, AnyListenerToken.cancel(),
// Wearables.shared.deviceForIdentifier(_:), Device.linkState, Device.addLinkStateListener(_:).

/**
 * "Hey Meta, start Noxi Vision" (Android `DatHeyMeta`, ARCHITECTURE.md §6.6). The line
 * (`VoiceInvocationsStream`) is open while Settings want it and registered glasses are linked to the
 * phone; it closes when they go, and opens again when they are back. Each call is answered to Meta AI,
 * then handed to the session (`calls`). The Wearables Developer Center app needs the Voice Invocation
 * capability, and its name is what the wearer says.
 *
 * iOS differs from Android (Meta's guide, "Platform differences"): the line starts on one named device
 * and throws when it can't; it has no state to watch, so a line ends on an error that ends it, or when
 * its glasses' link goes. One that ends is opened again 5 s later; one that fails to start, or ends
 * within 15 s, after twice as long each time, up to 5 minutes. And no launch by Meta AI can be told
 * apart, so only invocations reach `HeyMetaCalls`.
 */
@MainActor
final class DatHeyMeta: ObservableObject {
    /** "Hey Meta, start Noxi Vision" can call the app now: the line is open. */
    @Published private(set) var ready = false
    /** One per call. */
    let calls = PassthroughSubject<Void, Never>()

    /** A line that ran is opened again after this; one that failed, after twice as long each time. */
    static let retryMs: Int64 = 5_000
    static let maxRetryMs: Int64 = 5 * 60_000
    /** A line that ends sooner than this after it started counts as one that did not start. */
    static let settleMs: Int64 = 15_000
    /** How long a call waits for Meta AI to take the answer. */
    static let answerWaitMs: Int64 = 1_500

    private var enabled = false
    private var registered = false
    private var devices: [DeviceIdentifier] = []
    /** Each device and its link listener, and the devices linked to the phone now. */
    private var followed: [DeviceIdentifier: (device: Device, token: any AnyListenerToken)] = [:]
    private var linked: Set<DeviceIdentifier> = []
    private var wanted = false
    private var line: VoiceInvocationsStream?
    private var lineDevice: DeviceIdentifier?
    private var lineTokens: [any AnyListenerToken] = []
    private var lineStartedAt: TimeInterval = 0
    private var retryDelayMs = DatHeyMeta.retryMs
    private var retryJob: Task<Void, Never>?
    /** Invocations being answered, until handed to `merger`. */
    private var answering: Set<Int> = []
    private var answerCount = 0
    private var cancellables = Set<AnyCancellable>()

    private lazy var merger = HeyMetaCalls(
        nowMs: { Int64(ProcessInfo.processInfo.systemUptime * 1_000) },
        schedule: { delayMs, work in
            let job = Task { @MainActor in
                try? await Task.sleep(nanoseconds: UInt64(max(0, delayMs)) * 1_000_000)
                if !Task.isCancelled { work() }
            }
            return { job.cancel() }
        },
        call: { [weak self] in
            NSLog("NoxiVision: Hey Meta: call")
            self?.calls.send(())
        }
    )

    init(glasses: GlassesManager) {
        glasses.$info
            .map { $0.registration == .registered }
            .removeDuplicates()
            .sink { [weak self] on in
                self?.registered = on
                self?.refresh()
            }
            .store(in: &cancellables)
        // Only after the SDK started: the list stays empty until then.
        glasses.$devices
            .removeDuplicates()
            .sink { [weak self] devices in self?.follow(devices) }
            .store(in: &cancellables)
    }

    /** Settings → Voice → "Hey Meta, start Noxi Vision". */
    func setEnabled(_ on: Bool) {
        guard on != enabled else { return }
        enabled = on
        refresh()
    }

    // MARK: - The glasses' link (Android: `GlassesInfo.deviceConnected`, from the link state)

    private func follow(_ now: [DeviceIdentifier]) {
        devices = now
        for id in Array(followed.keys) where !now.contains(id) {
            if let token = followed.removeValue(forKey: id)?.token { Task { await token.cancel() } }
            linked.remove(id)
        }
        for id in now where followed[id] == nil {
            guard let device = Wearables.shared.deviceForIdentifier(id) else { continue }
            if device.linkState == .connected { linked.insert(id) }
            let token = device.addLinkStateListener { [weak self] state in
                Task { @MainActor [weak self] in self?.onLink(id, state) }
            }
            followed[id] = (device, token)
        }
        refresh()
    }

    private func onLink(_ id: DeviceIdentifier, _ state: LinkState) {
        guard followed[id] != nil else { return }
        if state == .connected { linked.insert(id) } else { linked.remove(id) }
        refresh()
    }

    // MARK: - The line

    private func refresh() {
        let now = enabled && registered && !linked.isEmpty
        if now != wanted {
            wanted = now
            if now {
                retryDelayMs = Self.retryMs
                open()
            } else {
                retryJob?.cancel()
                retryJob = nil
                close()
            }
        } else if now, let lineDevice, !linked.contains(lineDevice) {
            // Its glasses went and others are here: the line moves to them.
            close()
            open()
        }
    }

    /** Opens the line on linked glasses; listeners first, so no invocation is missed (Meta's guide). */
    private func open() {
        retryJob?.cancel()
        retryJob = nil
        guard wanted, line == nil, let device = devices.first(where: { linked.contains($0) }) else { return }
        let stream: VoiceInvocationsStream
        do {
            stream = try VoiceInvocationsStream(wearables: Wearables.shared)
        } catch {
            NSLog("NoxiVision: Hey Meta line did not start: \(error)")
            return lineEnded(started: false)
        }
        let id = ObjectIdentifier(stream)
        let tokens: [any AnyListenerToken] = [
            stream.invocationsPublisher.listen { [weak self] invocation in
                Task { @MainActor [weak self] in self?.answer(invocation) }
            },
            stream.errorPublisher.listen { [weak self] error in
                Task { @MainActor [weak self] in self?.onLineError(error, line: id) }
            },
        ]
        do {
            try stream.start(deviceIdentifier: device)
        } catch {
            NSLog("NoxiVision: Hey Meta line did not start: \(error)")
            for token in tokens { Task { await token.cancel() } }
            return lineEnded(started: false)
        }
        line = stream
        lineDevice = device
        lineTokens = tokens
        lineStartedAt = ProcessInfo.processInfo.systemUptime
        ready = true
        NSLog("NoxiVision: Hey Meta line: started")
    }

    private func close() {
        ready = false
        let tokens = lineTokens
        lineTokens = []
        for token in tokens { Task { await token.cancel() } }
        line?.stop()
        line = nil
        lineDevice = nil
    }

    /** The line stopped, or did not start: it opens again later (Android `keepOpen`). */
    private func lineEnded(started: Bool) {
        close()
        guard wanted else { return }
        retryDelayMs = started ? Self.retryMs : min(retryDelayMs * 2, Self.maxRetryMs)
        let delayMs = retryDelayMs
        retryJob?.cancel()
        retryJob = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(delayMs) * 1_000_000)
            guard !Task.isCancelled, let self else { return }
            self.retryJob = nil
            self.open()
        }
    }

    /** Errors that end the line close it; one message that went wrong leaves it open. */
    private func onLineError(_ error: VoiceInvocationError, line id: ObjectIdentifier) {
        NSLog("NoxiVision: Hey Meta: \(error.description)")
        guard let line, ObjectIdentifier(line) == id else { return }
        switch error {
        case .initRequestError, .failToSendInitRequest:
            NSLog("NoxiVision: Hey Meta line: stopped")
            lineEnded(started: false)
        case .channelNotConnected, .channelError, .deviceNotFound, .invalidSessionState:
            let ranMs = Int64((ProcessInfo.processInfo.systemUptime - lineStartedAt) * 1_000)
            NSLog("NoxiVision: Hey Meta line: stopped")
            lineEnded(started: ranMs >= Self.settleMs)
        default:
            break
        }
    }

    // MARK: - Calls

    /** Every invocation is answered exactly once (Meta's rule), before the mic opens. */
    private func answer(_ invocation: any VoiceInvocation) {
        guard let launch = invocation as? LaunchApp else {
            NSLog("NoxiVision: Hey Meta: unknown invocation \(type(of: invocation))")
            return
        }
        answerCount += 1
        let id = answerCount
        answering.insert(id)
        let handle = launch.responseHandle
        Task { @MainActor [weak self] in
            let delivered = await handle.sendSuccess(actionOutput: nil)
            NSLog("NoxiVision: Hey Meta: answered (\(delivered))")
            self?.handOver(id)
        }
        // Meta AI lets go of the glasses once answered; a slow answer does not hold the call up.
        Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(Self.answerWaitMs) * 1_000_000)
            self?.handOver(id)
        }
    }

    private func handOver(_ id: Int) {
        guard answering.remove(id) != nil else { return }
        merger.onInvocation()
    }
}
