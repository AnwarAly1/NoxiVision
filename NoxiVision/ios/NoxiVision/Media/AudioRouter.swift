import AVFoundation
import Foundation

/**
 * The audio session for the whole app (Android `AndroidAudioRouter`). One `playAndRecord` session:
 * the mic records while listening and replies play while speaking, without a category change in
 * between, which would move the route.
 *
 * With the glasses as the source (and "Hey Claude" off) their hands-free Bluetooth mic is preferred;
 * otherwise the phone's mic, with replies still going to the glasses over A2DP when they are the
 * output (PARITY G2–G6).
 */
@MainActor
final class AudioRouter {
    /** A call, Siri or another app took the audio (PARITY G4). */
    var onInterruption: (() -> Void)?

    private var preferBluetoothMic = false
    private var configuredFor: Bool?
    private var observers: [NSObjectProtocol] = []

    init() {
        let center = NotificationCenter.default
        observers.append(center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] note in
            guard let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
                  AVAudioSession.InterruptionType(rawValue: raw) == .began else { return }
            Task { @MainActor [weak self] in self?.onInterruption?() }
        })
        observers.append(center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor [weak self] in self?.applyPreferredInput() }
        })
    }

    deinit {
        observers.forEach(NotificationCenter.default.removeObserver)
    }

    func setPreferBluetoothMic(_ prefer: Bool) {
        preferBluetoothMic = prefer
        configure()
    }

    /** The mic is about to open. */
    func enterListening() {
        configure()
        activate()
        applyPreferredInput()
    }

    /** A reply is about to play. */
    func enterSpeaking() {
        configure()
        activate()
    }

    /** Nothing plays or records: other apps' audio comes back. */
    func release() {
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }

    private func configure() {
        guard configuredFor != preferBluetoothMic else { return }
        let session = AVAudioSession.sharedInstance()
        var options: AVAudioSession.CategoryOptions = [.defaultToSpeaker, .allowBluetoothA2DP, .duckOthers]
        // Hands-free (HFP) lets the glasses' mic in; without it the phone's mic records and A2DP plays.
        if preferBluetoothMic { options.insert(.allowBluetooth) }
        do {
            try session.setCategory(.playAndRecord, mode: .default, options: options)
            configuredFor = preferBluetoothMic
        } catch {
            NSLog("NoxiVision: audio session category failed: \(error.localizedDescription)")
        }
    }

    private func activate() {
        do {
            try AVAudioSession.sharedInstance().setActive(true)
        } catch {
            NSLog("NoxiVision: audio session did not start: \(error.localizedDescription)")
        }
    }

    /** The glasses' hands-free mic when preferred and present; the built-in mic otherwise. */
    private func applyPreferredInput() {
        let session = AVAudioSession.sharedInstance()
        guard let inputs = session.availableInputs else { return }
        let wanted: AVAudioSessionPortDescription?
        if preferBluetoothMic {
            wanted = inputs.first { $0.portType == .bluetoothHFP }
        } else {
            wanted = inputs.first { $0.portType == .builtInMic }
        }
        guard let wanted, session.preferredInput?.uid != wanted.uid else { return }
        try? session.setPreferredInput(wanted)
    }
}
