import Foundation
import Network

/** Network came back or changed: the session skips the rest of its backoff (PARITY A4). */
@MainActor
final class NetworkMonitor {
    var onOnline: (() -> Void)?

    private let monitor = NWPathMonitor()
    private var wasOnline = true

    init() {
        monitor.pathUpdateHandler = { [weak self] path in
            let online = path.status == .satisfied
            Task { @MainActor [weak self] in
                guard let self else { return }
                let cameBack = online && !self.wasOnline
                self.wasOnline = online
                if cameBack { self.onOnline?() }
            }
        }
        monitor.start(queue: DispatchQueue(label: "com.noxideus.noxivision.network"))
    }

    deinit {
        monitor.cancel()
    }
}
