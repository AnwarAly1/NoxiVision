import Foundation

/// Barcode formats the phone camera reads: the 9 iOS types (CameraManager.swift:45-55, PARITY D1), plus
/// UPC-A, which iOS reports as EAN-13. `label` is the readable name used in the message to Claude and
/// on the code banner, instead of Apple's type strings ("org.iso.QRCode") **Δ**.
/// Kotlin: `CodeType`.
public enum CodeType: String, CaseIterable, Codable, Hashable, Sendable {
    case qr = "QR"
    case ean13 = "EAN_13"
    case ean8 = "EAN_8"
    case upcA = "UPC_A"
    case upcE = "UPC_E"
    case code128 = "CODE_128"
    case code39 = "CODE_39"
    case pdf417 = "PDF417"
    case aztec = "AZTEC"
    case dataMatrix = "DATA_MATRIX"

    public var label: String {
        switch self {
        case .qr: return "QR"
        case .ean13: return "EAN-13"
        case .ean8: return "EAN-8"
        case .upcA: return "UPC-A"
        case .upcE: return "UPC-E"
        case .code128: return "Code 128"
        case .code39: return "Code 39"
        case .pdf417: return "PDF417"
        case .aztec: return "Aztec"
        case .dataMatrix: return "Data Matrix"
        }
    }
}

/// A code the camera read (iOS `DetectedCode`).
public struct DetectedCode: Equatable, Hashable, Codable, Sendable {
    public var type: CodeType
    public var value: String

    public init(type: CodeType, value: String) {
        self.type = type
        self.value = value
    }

    /// iOS `"I scanned a \(code.type) code: \(code.value). What is this?"` (SessionViewModel.swift:155, PARITY D3).
    public func scanMessage() -> String {
        "I scanned a \(type.label) code: \(value). What is this?"
    }
}

/// iOS ignores the same value for 3 s (PARITY D2). Here those 3 s count from the last time the value
/// was seen, so a code held in front of the camera is reported once rather than every 3 s, which in
/// QR Scanner mode would send it again after every reply **Δ**. Not thread-safe, like Kotlin's.
public final class CodeDebouncer {
    public static let windowMs: Int64 = 3_000

    private let windowMs: Int64
    private var lastValue: String?
    private var lastSeenMs: Int64 = 0

    public init(windowMs: Int64 = CodeDebouncer.windowMs) {
        self.windowMs = windowMs
    }

    /// True when `value`, seen at `nowMs`, should be reported.
    public func accept(_ value: String, nowMs: Int64) -> Bool {
        let repeated = value == lastValue && nowMs - lastSeenMs < windowMs
        lastValue = value
        lastSeenMs = nowMs
        return !repeated
    }

    public func reset() {
        lastValue = nil
    }
}
