import NoxiCore
import SwiftUI

extension TurnState {
    /// iOS `stateColor` in NoxForge's palette (Android `TurnState.color()`): status in its semantic
    /// colour, a live microphone in danger, Claude's own activity in the ink and the accent. The word
    /// beside the dot always carries the state too, so colour is never alone.
    var statusColor: Color {
        switch self {
        case .disconnected: return Graphite.danger
        case .ready: return Graphite.success
        case .listening: return Graphite.danger
        case .thinking: return Graphite.label2
        case .speaking: return Graphite.accent
        }
    }

    /// The state in one word, for the status capsule (Android `TurnState.label()`).
    var statusLabel: String {
        switch self {
        case .disconnected: return NoxiStrings.turnDisconnected
        case .ready: return NoxiStrings.turnReady
        case .listening: return NoxiStrings.turnListening
        case .thinking: return NoxiStrings.turnThinking
        case .speaking: return NoxiStrings.turnSpeaking
        }
    }
}
