import Foundation

/// Events from the server (PROTOCOL.md §1.2, §2.3).
public enum ServerEvent: Equatable, Hashable, Sendable {
    /// New reply, or an edit of an earlier one with the same `id`. `audioUrl` is absolute. `toolNames`:
    /// the tools a Gateway reply used, in order (PARITY B8); Channel replies have none.
    case reply(id: String, text: String, audioUrl: String?, toolNames: [String] = [])

    case thinking(text: String)

    /// Gateway: the `POST /chat` for message `messageId` got no reply (PARITY K5).
    case requestFailed(messageId: String, failure: RequestFailure)

    /// Channel: Claude Code asks whether a tool may run; the phone answers (PROTOCOL.md §1.8).
    case confirmRequest(ConfirmPrompt)

    /// Channel: a prompt was answered elsewhere, or the server stopped waiting.
    case confirmClosed(id: String)

    /// Channel: Claude called a phone tool; the phone runs it and sends the result back.
    case actionRequest(id: String, name: String, args: [String: String])
}

/// Why a Gateway request got no reply (PROTOCOL.md §2.3, PARITY K5).
public enum RequestFailure: Equatable, Hashable, Sendable {
    /// 401: the gateway key is missing or wrong. The connection stops too.
    case keyRejected

    /// 429: wait `retryAfterSeconds` before the next message (PROTOCOL.md §2.2).
    case rateLimited(retryAfterSeconds: Int)

    /// Any other HTTP error, with the server's `error` text when it sent one (500: Claude or a tool failed).
    case serverError(code: Int, message: String?)

    /// 200, but the body is not a chat response.
    case invalidResponse

    /// No answer within the timeout (120 s, PARITY K1). The server may still finish the turn.
    case timeout

    /// The request never reached the server.
    case unreachable(reason: UnreachableReason)
}

/// A user message for Claude (PROTOCOL.md §1.3). `text` is the full wire text, mode prefix included;
/// `jpeg` is the latest frame of the active source, if any. Its description prints sizes only.
public struct OutgoingMessage: Equatable, Hashable, Sendable, CustomStringConvertible, CustomDebugStringConvertible {
    public var id: String
    public var text: String
    public var source: FrameSourceType
    public var jpeg: Data?

    public init(id: String, text: String, source: FrameSourceType, jpeg: Data? = nil) {
        self.id = id
        self.text = text
        self.source = source
        self.jpeg = jpeg
    }

    /// Kotlin counts `text.length` in UTF-16 units.
    public var description: String {
        "OutgoingMessage(id=\(id), text=\(text.utf16.count) chars, source=\(source.wire), jpeg=\(jpeg?.count ?? 0) B)"
    }

    public var debugDescription: String { description }
}

public enum SendResult: String, CaseIterable, Codable, Hashable, Sendable {
    case sent = "SENT"

    /// No open, confirmed connection; nothing was sent.
    case notConnected = "NOT_CONNECTED"
}

/// Client message ids `android-<epochMillis>-<counter>` (PROTOCOL.md §1.3). The server treats them as
/// opaque and passes them to Claude as `message_id`. `prefix` is an addition for the iOS app (Android
/// always uses `android`); the counter starts at 1 and is shared by all callers.
public final class MessageIdFactory: @unchecked Sendable {
    private let clock: WallClock
    private let prefix: String
    private let lock = NSLock()
    private var counter: Int64 = 0

    public init(clock: WallClock, prefix: String = "android") {
        self.clock = clock
        self.prefix = prefix
    }

    public func next() -> String {
        let now = clock.nowMs()
        lock.lock()
        counter += 1
        let value = counter
        lock.unlock()
        return "\(prefix)-\(now)-\(value)"
    }
}
