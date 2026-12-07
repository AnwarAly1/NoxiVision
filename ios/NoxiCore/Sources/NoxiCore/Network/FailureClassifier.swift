import Foundation

/// A failed request or socket, as Android's code sees it: the JVM exception class it tests for, the
/// message, and the cause (OkHttp wraps the socket error, so causes are searched too). The app maps its
/// platform errors to this.
public struct IOErrorInfo: Equatable, Hashable, Sendable {
    public enum Kind: String, CaseIterable, Codable, Hashable, Sendable {
        /// `java.net.UnknownHostException`.
        case unknownHost
        /// `java.net.SocketTimeoutException` (an `InterruptedIOException`).
        case socketTimeout
        /// A plain `java.io.InterruptedIOException`, such as OkHttp's call timeout.
        case interruptedIO
        /// `java.net.NoRouteToHostException`.
        case noRouteToHost
        /// `java.net.ConnectException`.
        case connect
        /// Any other `IOException`.
        case other
    }

    public var kind: Kind
    public var message: String?
    private var causes: [IOErrorInfo]

    public var cause: IOErrorInfo? { causes.first }

    public init(_ kind: Kind, message: String? = nil, cause: IOErrorInfo? = nil) {
        self.kind = kind
        self.message = message
        self.causes = cause.map { [$0] } ?? []
    }

    /// `is InterruptedIOException` (a socket timeout is one).
    public var isInterruptedIO: Bool { kind == .socketTimeout || kind == .interruptedIO }
}

/// Turns failures into user-meaningful causes (PARITY A10).
public enum FailureClassifier {
    private static let maxDepth = 8

    /// `httpStatus`: the HTTP response the failure came with, if any. `opened`: the WebSocket had opened
    /// before failing. A 401 is not classified here: callers treat it as an auth failure.
    public static func classify(_ error: IOErrorInfo, httpStatus: Int?, opened: Bool) -> ConnectionFailure {
        if let httpStatus { return .httpError(code: httpStatus) }
        if opened { return .dropped }
        return .unreachable(reason: unreachableReason(error))
    }

    /// The whole cause chain is searched (8 levels). On Android 17 a LAN connect without
    /// `ACCESS_LOCAL_NETWORK` shows up as a timeout.
    public static func unreachableReason(_ error: IOErrorInfo) -> UnreachableReason {
        var current: IOErrorInfo? = error
        var depth = 0
        while let error = current, depth < maxDepth {
            switch error.kind {
            case .unknownHost: return .dns
            case .socketTimeout: return .timeout
            case .noRouteToHost: return .noRoute
            case .connect:
                let message = Kt.lowercase(error.message ?? "")
                if Kt.contains(message, "refused") { return .refused }
                if Kt.contains(message, "timed out") || Kt.contains(message, "timeout") { return .timeout }
                if Kt.contains(message, "unreachable") { return .noRoute }
            case .interruptedIO, .other:
                break
            }
            current = error.cause
            depth += 1
        }
        return .other
    }
}
