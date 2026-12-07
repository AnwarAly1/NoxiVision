import Foundation

/// The five session states shown in the status capsule (PARITY L2, iOS SessionViewModel).
public enum TurnState: String, CaseIterable, Codable, Hashable, Sendable {
    case disconnected = "DISCONNECTED"
    case ready = "READY"
    case listening = "LISTENING"
    case thinking = "THINKING"
    case speaking = "SPEAKING"
}

/// Wire value of the client's `source` field. The server accepts exactly these two values
/// (PROTOCOL.md §1.2); no others may be added.
public enum FrameSourceType: String, CaseIterable, Codable, Hashable, Sendable {
    case phone = "PHONE"
    case glasses = "GLASSES"

    /// `"iphone"` for the phone camera, `"rayban"` for the glasses (any model).
    public var wire: String {
        switch self {
        case .phone: return "iphone"
        case .glasses: return "rayban"
        }
    }
}
