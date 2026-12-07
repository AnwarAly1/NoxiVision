import Foundation

/// URL building for user-entered hosts (IP, hostname, IPv6): plain HTTP on the LAN, or HTTPS when the
/// server is behind a TLS proxy or tunnel (`ServerEndpoint.secure`). Exactly as Android builds them.
public enum EndpointUrls {
    public static func httpBase(_ endpoint: ServerEndpoint) -> HttpUrl? {
        httpBase(host: endpoint.host, port: endpoint.port, secure: endpoint.secure)
    }

    /// `http(s)://<host>:<port>/` with the host trimmed (Kotlin `trim()`) and canonicalized; the port is
    /// left out when it is the scheme's default. Nil for an invalid host or a port outside 1...65535.
    public static func httpBase(host: String, port: Int, secure: Bool = false) -> HttpUrl? {
        HttpUrl(scheme: secure ? "https" : "http", host: Kt.trim(host), port: port)
    }

    public static func isValidHost(_ host: String) -> Bool {
        !Kt.isBlank(host) && httpBase(host: host, port: ServerSettings.defaultPort) != nil
    }

    /// The Channel WebSocket, `/ws`. OkHttp opens it on this `http`/`https` URL; a client that needs
    /// `ws`/`wss` takes `webSocketString`.
    public static func webSocket(_ base: HttpUrl) -> HttpUrl { base.addingPathSegment("ws") }

    public static func health(_ base: HttpUrl) -> HttpUrl { base.addingPathSegment("health") }

    /// Channel `POST /upload` (PROTOCOL.md §1.4).
    public static func upload(_ base: HttpUrl) -> HttpUrl { base.addingPathSegment("upload") }

    /// Gateway `POST /chat` (PROTOCOL.md §2.3).
    public static func chat(_ base: HttpUrl) -> HttpUrl { base.addingPathSegment("chat") }

    /// Gateway `GET /tools`: needs the key when one is set, so it tells whether the key is right.
    public static func tools(_ base: HttpUrl) -> HttpUrl { base.addingPathSegment("tools") }

    /// Resolves a server path such as `/files/tts-1.mp3` (PROTOCOL.md §1.2 rule 3).
    public static func resolve(_ base: HttpUrl, _ path: String) -> String? { base.resolve(path)?.url }
}

/// The shared HTTP client's settings in the Android app (`AppModule`), and OkHttp's defaults it keeps.
public enum NetworkDefaults {
    public static let connectTimeoutMs: Int64 = 5_000

    /// WebSocket pings, as iOS (PARITY A3). A missed pong fails the socket, which triggers a reconnect.
    public static let pingIntervalMs: Int64 = 30_000

    /// OkHttp's default read and write timeouts, which the shared client keeps.
    public static let readTimeoutMs: Int64 = 10_000
    public static let writeTimeoutMs: Int64 = 10_000
}
