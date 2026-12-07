import Foundation

/// Which server the app talks to (PROTOCOL.md §3, PARITY J10). `auto` asks `/health` on every Connect;
/// the other two skip the question.
public enum ConnectionMode: String, CaseIterable, Codable, Hashable, Sendable {
    case auto = "AUTO"
    case channel = "CHANNEL"
    case gateway = "GATEWAY"
}

/// The two Noxi Vision servers: `channel/server.ts` and the `server/` Gateway.
public enum ServerType: String, CaseIterable, Codable, Hashable, Sendable {
    case channel = "CHANNEL"
    case gateway = "GATEWAY"
}

/// Where the server is and how to authenticate (PARITY J1, J10). `token` is the Channel token;
/// `gatewayKey` the optional `X-Gateway-Key` (PROTOCOL.md §2.1). `secure`: `https` and `wss`, for a
/// server behind a TLS proxy or tunnel (`docs/hosting.md`); off, plain `http` and `ws` on the LAN.
/// Its description never prints a secret.
public struct ServerSettings: Equatable, Hashable, Codable, Sendable, CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    public static let defaultPort = 18790

    /// The HTTPS port, which a public address such as a Cloudflare Tunnel uses.
    public static let defaultSecurePort = 443
    public static let portRange: ClosedRange<Int> = 1...65535

    public var host: String
    public var port: Int
    public var token: String
    public var mode: ConnectionMode
    public var gatewayKey: String
    public var secure: Bool

    public init(
        host: String = "",
        port: Int = ServerSettings.defaultPort,
        token: String = "",
        mode: ConnectionMode = .auto,
        gatewayKey: String = "",
        secure: Bool = false
    ) {
        self.host = host
        self.port = port
        self.token = token
        self.mode = mode
        self.gatewayKey = gatewayKey
        self.secure = secure
    }

    /// Host and port are set; a token too when only the Channel server will do (a Gateway needs none).
    public var isComplete: Bool {
        !Kt.isBlank(host) && ServerSettings.portRange.contains(port) && (mode != .channel || !Kt.isBlank(token))
    }

    /// Trims host, token and key (Kotlin `trim()`: Unicode whitespace).
    public func toEndpoint() -> ServerEndpoint {
        ServerEndpoint(host: Kt.trim(host), port: port, token: Kt.trim(token), mode: mode, gatewayKey: Kt.trim(gatewayKey), secure: secure)
    }

    public var description: String {
        "ServerSettings(host=\(host), port=\(port), token=\(redacted(token)), mode=\(mode.rawValue), gatewayKey=\(redacted(gatewayKey)), secure=\(secure))"
    }

    public var debugDescription: String { description }

    public var customMirror: Mirror {
        Mirror(self, children: ["description": description])
    }
}

/// A resolved server address plus credentials and mode. Its description never prints a secret.
public struct ServerEndpoint: Equatable, Hashable, Codable, Sendable, CustomStringConvertible, CustomDebugStringConvertible, CustomReflectable {
    public var host: String
    public var port: Int
    public var token: String
    public var mode: ConnectionMode
    public var gatewayKey: String
    /// `https` and `wss` instead of `http` and `ws` (`ServerSettings.secure`).
    public var secure: Bool

    public init(host: String, port: Int, token: String, mode: ConnectionMode = .auto, gatewayKey: String = "", secure: Bool = false) {
        self.host = host
        self.port = port
        self.token = token
        self.mode = mode
        self.gatewayKey = gatewayKey
        self.secure = secure
    }

    public var description: String {
        "ServerEndpoint(host=\(host), port=\(port), token=<redacted>, mode=\(mode.rawValue), gatewayKey=\(redacted(gatewayKey)), secure=\(secure))"
    }

    public var debugDescription: String { description }

    public var customMirror: Mirror {
        Mirror(self, children: ["description": description])
    }
}

func redacted(_ secret: String) -> String {
    secret.isEmpty ? "<empty>" : "<redacted>"
}

public struct AppSettings: Equatable, Hashable, Codable, Sendable {
    public var server: ServerSettings
    public var camera: FrameConfig
    public var speech: SpeechSettings
    public var elevenLabs: ElevenLabsSettings
    public var location: LocationSettings
    public var assistant: AssistantSettings
    /// Where pictures come from: the last source picked, kept across starts.
    public var source: FrameSourceType
    /// A stored secret could not be decrypted (for example, the key was reset). The affected secret
    /// reads as empty and must be entered again.
    public var secretsUnreadable: Bool

    public init(
        server: ServerSettings = ServerSettings(),
        camera: FrameConfig = FrameConfig(),
        speech: SpeechSettings = SpeechSettings(),
        elevenLabs: ElevenLabsSettings = ElevenLabsSettings(),
        location: LocationSettings = LocationSettings(),
        assistant: AssistantSettings = AssistantSettings(),
        source: FrameSourceType = .phone,
        secretsUnreadable: Bool = false
    ) {
        self.server = server
        self.camera = camera
        self.speech = speech
        self.elevenLabs = elevenLabs
        self.location = location
        self.assistant = assistant
        self.source = source
        self.secretsUnreadable = secretsUnreadable
    }
}
