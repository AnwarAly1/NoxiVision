import NoxiCore
import SwiftUI

extension FrameSourceStatus {
    /// iOS `frameSourceColor` in NoxForge's semantic colours: success, warning, danger, else label 3.
    var statusColor: Color {
        switch self {
        case .connected: return Graphite.success
        case .connecting: return Graphite.warning
        case .error: return Graphite.danger
        case .disconnected: return Graphite.label3
        }
    }
}

/// iOS `FrameSourceStatus.label` (PARITY C8; Android `frameStatusLabel`).
func frameStatusLabel(_ status: FrameSourceStatus) -> String {
    switch status {
    case .disconnected: return NoxiStrings.frameDisconnected
    case .connecting: return NoxiStrings.frameConnecting
    case .connected: return NoxiStrings.frameConnected
    case .error(let error): return NoxiStrings.frameError(frameErrorText(error))
    }
}

/// Why the source cannot deliver frames, in lower case to follow "Error: " or "Claude can't see: "
/// (Android `frameErrorText`).
func frameErrorText(_ error: FrameError) -> String {
    switch error {
    case .noCamera: return NoxiStrings.frameErrorNoCamera
    case .inUse: return NoxiStrings.frameErrorInUse
    case .disabled: return NoxiStrings.frameErrorDisabled
    case .doNotDisturb: return NoxiStrings.frameErrorDoNotDisturb
    case .other: return NoxiStrings.frameErrorOther
    case .glassesNotRegistered: return NoxiStrings.frameErrorGlassesNotRegistered
    case .glassesNotFound: return NoxiStrings.frameErrorGlassesNotFound
    case .glassesDisconnected: return NoxiStrings.frameErrorGlassesDisconnected
    case .glassesPermissionDenied: return NoxiStrings.frameErrorGlassesPermission
    case .glassesHingesClosed: return NoxiStrings.frameErrorGlassesHinges
    case .glassesHot: return NoxiStrings.frameErrorGlassesHot
    case .glassesBatteryLow: return NoxiStrings.frameErrorGlassesBattery
    case .glassesTimeout: return NoxiStrings.frameErrorGlassesTimeout
    case .glassesStreamFailed: return NoxiStrings.frameErrorGlassesStream
    case .glassesUpdateRequired: return NoxiStrings.frameErrorGlassesUpdate
    case .glassesMetaAiMissing: return NoxiStrings.frameErrorGlassesMetaAI
    case .glassesBluetoothDenied: return NoxiStrings.frameErrorGlassesBluetooth
    case .glassesSdkError: return NoxiStrings.frameErrorGlassesSDK
    }
}
