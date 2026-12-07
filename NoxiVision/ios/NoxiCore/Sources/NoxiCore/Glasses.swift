import Foundation

/// This app's registration with Meta AI (PARITY H2; DAT `RegistrationState`).
public enum GlassesRegistration: String, CaseIterable, Codable, Hashable, Sendable {
    /// Not registered, and no glasses are available to register yet (DAT: Meta AI missing, or no
    /// glasses paired there); also when the SDK could not start.
    case unavailable = "UNAVAILABLE"
    case notRegistered = "NOT_REGISTERED"
    case registering = "REGISTERING"
    case registered = "REGISTERED"
    case unregistering = "UNREGISTERING"
}

/// Why the last registration attempt failed (DAT `RegistrationError`).
public enum GlassesRegistrationProblem: String, CaseIterable, Codable, Hashable, Sendable {
    case metaAiMissing = "META_AI_MISSING"

    /// Meta AI refused this app: Developer Mode off, or the account is not allowed.
    case unauthorized = "UNAUTHORIZED"
    case failed = "FAILED"
}

/// What Settings shows about the glasses (PARITY H8, J7).
public struct GlassesInfo: Equatable, Hashable, Codable, Sendable {
    public var registration: GlassesRegistration
    /// The paired glasses' name ("Oakley Meta HSTN"); nil when Meta AI knows none.
    public var deviceName: String?
    /// The glasses are connected to the phone now.
    public var deviceConnected: Bool
    public var problem: GlassesRegistrationProblem?

    public init(
        registration: GlassesRegistration = .unavailable,
        deviceName: String? = nil,
        deviceConnected: Bool = false,
        problem: GlassesRegistrationProblem? = nil
    ) {
        self.registration = registration
        self.deviceName = deviceName
        self.deviceConnected = deviceConnected
        self.problem = problem
    }
}
