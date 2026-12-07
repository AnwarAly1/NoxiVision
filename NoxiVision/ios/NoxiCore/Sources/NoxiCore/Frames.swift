import Foundation

/// Why a frame source cannot deliver frames (shown to the user; PARITY C8). Kotlin: `FrameError`.
public enum FrameError: String, CaseIterable, Codable, Hashable, Sendable {
    /// The device has no usable back camera.
    case noCamera = "NO_CAMERA"

    /// Another app is using the camera.
    case inUse = "IN_USE"

    /// A device policy or the system disabled the camera.
    case disabled = "DISABLED"

    /// Do Not Disturb blocks the camera on some devices.
    case doNotDisturb = "DO_NOT_DISTURB"

    case other = "OTHER"

    // Glasses (PARITY H10, iOS `RayBanManager` wording).

    /// The app is not registered with Meta AI yet.
    case glassesNotRegistered = "GLASSES_NOT_REGISTERED"

    /// No glasses in reach: off, folded, or not paired.
    case glassesNotFound = "GLASSES_NOT_FOUND"

    /// The glasses went away during the session.
    case glassesDisconnected = "GLASSES_DISCONNECTED"

    /// Camera access for this app was refused in Meta AI.
    case glassesPermissionDenied = "GLASSES_PERMISSION_DENIED"

    case glassesHingesClosed = "GLASSES_HINGES_CLOSED"
    case glassesHot = "GLASSES_HOT"
    case glassesBatteryLow = "GLASSES_BATTERY_LOW"
    case glassesTimeout = "GLASSES_TIMEOUT"

    /// The video stream broke and could not be decoded or restarted.
    case glassesStreamFailed = "GLASSES_STREAM_FAILED"

    /// The glasses or their DAT app need an update in Meta AI.
    case glassesUpdateRequired = "GLASSES_UPDATE_REQUIRED"

    /// Meta AI is not installed on this phone.
    case glassesMetaAiMissing = "GLASSES_META_AI_MISSING"

    /// The Nearby devices (Bluetooth) permission is missing.
    case glassesBluetoothDenied = "GLASSES_BLUETOOTH_DENIED"

    /// Any other SDK failure.
    case glassesSdkError = "GLASSES_SDK_ERROR"
}

/// iOS `FrameSourceStatus` (PARITY C8). Kotlin: sealed interface `FrameSourceStatus`.
public enum FrameSourceStatus: Equatable, Hashable, Codable, Sendable {
    case disconnected
    case connecting
    case connected
    case error(FrameError)
}

/// Capture settings (PARITY C3, C4, J4): one JPEG every `frameIntervalMs` at `jpegQuality` percent.
/// Defaults are the iOS defaults (1.0 s, 0.85).
public struct FrameConfig: Equatable, Hashable, Codable, Sendable {
    public static let defaultFrameIntervalMs: Int64 = 1_000
    public static let defaultJpegQuality = 85

    /// iOS slider: 0.5 to 5.0 s, step 0.5 s.
    public static let frameIntervalRangeMs: ClosedRange<Int64> = 500...5_000
    public static let frameIntervalStepMs: Int64 = 500

    /// iOS slider: 0.1 to 1.0, step 0.1. Android uses step 5 so the 85 default is a slider position.
    public static let jpegQualityRange: ClosedRange<Int> = 10...100
    public static let jpegQualityStep = 5

    public var frameIntervalMs: Int64
    public var jpegQuality: Int

    public init(frameIntervalMs: Int64 = FrameConfig.defaultFrameIntervalMs, jpegQuality: Int = FrameConfig.defaultJpegQuality) {
        self.frameIntervalMs = frameIntervalMs
        self.jpegQuality = jpegQuality
    }

    /// Clamped to the ranges the settings screen offers.
    public func coerced() -> FrameConfig {
        FrameConfig(
            frameIntervalMs: frameIntervalMs.coerceIn(FrameConfig.frameIntervalRangeMs),
            jpegQuality: jpegQuality.coerceIn(FrameConfig.jpegQualityRange)
        )
    }
}

extension Comparable {
    /// Kotlin `coerceIn(range)`.
    func coerceIn(_ range: ClosedRange<Self>) -> Self {
        Swift.min(Swift.max(self, range.lowerBound), range.upperBound)
    }
}
