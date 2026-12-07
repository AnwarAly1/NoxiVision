import Foundation

/// Wall-clock time, injectable for tests. Kotlin: `fun interface Clock { fun nowMs(): Long }`; renamed
/// because Swift's concurrency library already has a `Clock` protocol.
public protocol WallClock {
    /// Milliseconds since the Unix epoch.
    func nowMs() -> Int64
}

/// The system's wall clock.
public struct SystemWallClock: WallClock, Sendable {
    public init() {}

    public func nowMs() -> Int64 {
        Int64((Date().timeIntervalSince1970 * 1_000).rounded(.down))
    }
}

/// A clock that asks `now` (Kotlin builds one from a lambda: `Clock { now }`).
public struct FunctionClock: WallClock {
    private let now: () -> Int64

    public init(_ now: @escaping () -> Int64) {
        self.now = now
    }

    public func nowMs() -> Int64 { now() }
}

public enum Role: String, CaseIterable, Codable, Hashable, Sendable {
    case user = "USER"
    case assistant = "ASSISTANT"
}

/// One bubble in the transcript (PARITY B7). Not `Identifiable`: a user entry and an assistant entry may
/// in theory carry the same id, so a list should be keyed by position.
public struct TranscriptEntry: Equatable, Hashable, Codable, Sendable {
    /// User entries: the client message id (`android-…`). Assistant entries: the server reply id
    /// (`vc…`, or `gw-…` for Gateway replies). The two roles never match each other's ids.
    public var id: String
    public var role: Role
    public var text: String
    public var timestampMs: Int64
    /// A user message the transport could not send.
    public var notSent: Bool
    /// A user message sent with a camera frame.
    public var withImage: Bool
    /// Gateway replies: the tools Claude called for this answer, shown as badges (PARITY B8).
    public var toolNames: [String]

    public init(
        id: String,
        role: Role,
        text: String,
        timestampMs: Int64,
        notSent: Bool = false,
        withImage: Bool = false,
        toolNames: [String] = []
    ) {
        self.id = id
        self.role = role
        self.text = text
        self.timestampMs = timestampMs
        self.notSent = notSent
        self.withImage = withImage
        self.toolNames = toolNames
    }
}

public struct ReplyUpsert: Equatable, Hashable, Sendable {
    public var entries: [TranscriptEntry]
    public var isEdit: Bool

    public init(entries: [TranscriptEntry], isEdit: Bool) {
        self.entries = entries
        self.isEdit = isEdit
    }
}

extension Array where Element == TranscriptEntry {
    /// Applies a server reply (PARITY B4, PROTOCOL.md §1.2 rule 2): a known assistant id replaces that
    /// entry's text in place, keeping its position, time and tool names; any other id appends a new
    /// assistant entry. User entries are never edited, even if Claude passes a user message id to
    /// `edit_message`.
    public func upsertReply(id: String, text: String, nowMs: Int64, toolNames: [String] = []) -> ReplyUpsert {
        guard let index = firstIndex(where: { $0.role == .assistant && $0.id == id }) else {
            return ReplyUpsert(
                entries: self + [TranscriptEntry(id: id, role: .assistant, text: text, timestampMs: nowMs, toolNames: toolNames)],
                isEdit: false
            )
        }
        var updated = self
        updated[index].text = text
        return ReplyUpsert(entries: updated, isEdit: true)
    }
}
