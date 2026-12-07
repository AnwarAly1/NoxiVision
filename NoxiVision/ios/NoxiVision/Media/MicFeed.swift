import AVFoundation
import Foundation

/**
 * One recording of the mic, shared by "Hey Claude" and speech recognition (Android `MicFeed`). It
 * keeps the last few seconds, so the recognizer can hear from just before the wake phrase was
 * detected: the words said right after "Hey Claude" are not lost.
 *
 * Times are `ProcessInfo.systemUptime` seconds (Android's `elapsedRealtime`).
 */
final class MicFeed: @unchecked Sendable {
    typealias Consumer = (AVAudioPCMBuffer) -> Void

    static let historySeconds: TimeInterval = 4

    private let engine = AVAudioEngine()
    private let lock = NSLock()
    private var history: [(at: TimeInterval, buffer: AVAudioPCMBuffer)] = []
    private var consumers: [UUID: Consumer] = [:]
    private var users = Set<String>()
    private var running = false
    private var configObserver: NSObjectProtocol?

    init() {
        configObserver = NotificationCenter.default.addObserver(
            forName: .AVAudioEngineConfigurationChange, object: engine, queue: .main
        ) { [weak self] _ in
            // The route changed (the glasses connected, say): the input format may have too.
            self?.restart()
        }
    }

    deinit {
        if let configObserver { NotificationCenter.default.removeObserver(configObserver) }
    }

    /** `user` needs the mic ("wake" or "stt"). The first one opens it. Main thread. */
    @discardableResult
    func open(for user: String) -> Bool {
        users.insert(user)
        if running { return true }
        return startEngine()
    }

    /** `user` is done with the mic. The last one closes it. Main thread. */
    func close(for user: String) {
        users.remove(user)
        guard users.isEmpty, running else { return }
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        running = false
        lock.lock()
        history.removeAll()
        lock.unlock()
    }

    /** Hears what the mic recorded since `since` (from the kept seconds), then everything live. */
    func addConsumer(since: TimeInterval?, _ consumer: @escaping Consumer) -> UUID {
        let id = UUID()
        lock.lock()
        let replay = since.map { start in history.filter { $0.at >= start }.map(\.buffer) } ?? []
        consumers[id] = consumer
        lock.unlock()
        replay.forEach(consumer)
        return id
    }

    func removeConsumer(_ id: UUID) {
        lock.lock()
        consumers[id] = nil
        lock.unlock()
    }

    static func now() -> TimeInterval {
        ProcessInfo.processInfo.systemUptime
    }

    private func startEngine() -> Bool {
        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else {
            NSLog("NoxiVision: no microphone input")
            return false
        }
        input.installTap(onBus: 0, bufferSize: 1_024, format: format) { [weak self] buffer, _ in
            self?.deliver(buffer)
        }
        engine.prepare()
        do {
            try engine.start()
            running = true
            return true
        } catch {
            input.removeTap(onBus: 0)
            NSLog("NoxiVision: the mic did not open: \(error.localizedDescription)")
            return false
        }
    }

    private func restart() {
        guard running else { return }
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        running = false
        lock.lock()
        history.removeAll()
        lock.unlock()
        _ = startEngine()
    }

    /** Audio thread. */
    private func deliver(_ buffer: AVAudioPCMBuffer) {
        guard let copy = buffer.copied() else { return }
        let now = Self.now()
        let at = now - Double(copy.frameLength) / copy.format.sampleRate
        lock.lock()
        history.append((at, copy))
        while let first = history.first, first.at < now - Self.historySeconds { history.removeFirst() }
        let live = Array(consumers.values)
        lock.unlock()
        live.forEach { $0(copy) }
    }
}

private extension AVAudioPCMBuffer {
    /** The tap's buffer may be reused by the engine: kept audio is a copy. */
    func copied() -> AVAudioPCMBuffer? {
        guard let copy = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frameLength) else { return nil }
        copy.frameLength = frameLength
        let channels = Int(format.channelCount)
        let frames = Int(frameLength)
        if let source = floatChannelData, let target = copy.floatChannelData {
            for channel in 0..<channels {
                target[channel].update(from: source[channel], count: frames)
            }
        } else if let source = int16ChannelData, let target = copy.int16ChannelData {
            for channel in 0..<channels {
                target[channel].update(from: source[channel], count: frames)
            }
        } else {
            return nil
        }
        return copy
    }
}
