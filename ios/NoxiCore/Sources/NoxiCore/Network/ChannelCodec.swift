import Foundation

/// A server → client WebSocket frame (PROTOCOL.md §1.2).
public enum ServerFrame: Equatable, Hashable, Sendable {
    case status(status: String)

    case thinking(text: String)

    /// A new reply, or an edit when `id` was seen before. `audioPath` is the server-relative `audio_url`
    /// (e.g. `/files/tts-1.mp3`); absent on edits.
    case reply(id: String, text: String, audioPath: String?)

    /// Claude Code asks whether a tool may run (PROTOCOL.md §1.8).
    case confirm(ConfirmPrompt)

    /// A prompt was answered on another phone, or the server stopped waiting.
    case confirmClosed(id: String, reason: String)

    /// Claude called a phone tool.
    case action(id: String, name: String, args: [String: String])

    /// A well-formed frame with a type this client does not know. Ignored.
    case unknown(type: String)

    /// Not JSON, not an object, no `type`, or missing required fields. Ignored.
    case malformed(reason: String)
}

/// A client → server WebSocket frame (PROTOCOL.md §1.2). Its description prints sizes only.
public struct OutgoingFrame: Equatable, Hashable, Sendable, CustomStringConvertible, CustomDebugStringConvertible {
    public var id: String
    public var text: String
    public var source: FrameSourceType
    /// Standard base64 of the JPEG bytes, without a `data:` prefix.
    public var imageBase64: String?

    public init(id: String, text: String, source: FrameSourceType, imageBase64: String? = nil) {
        self.id = id
        self.text = text
        self.source = source
        self.imageBase64 = imageBase64
    }

    public var description: String {
        "OutgoingFrame(id=\(id), text=\(text.utf16.count) chars, source=\(source.wire), image=\(imageBase64?.utf16.count ?? 0) chars)"
    }

    public var debugDescription: String { description }
}

/// The phone's assistant frames to the server (PROTOCOL.md §1.8).
public enum PhoneFrame: Equatable, Hashable, Sendable {
    /// Sent once connected, and again when `profile` changes: which phone tools this phone runs, and
    /// what Claude is told about it (its apps, the user's notes for Claude).
    case hello(platform: String, actions: [String], profile: PhoneProfile? = nil)
    case confirmAnswer(id: String, allow: Bool)
    case actionResult(id: String, ok: Bool, text: String)
}

/// The Channel server's frames, read and written as Android's kotlinx.serialization does: unknown fields
/// ignored, a field of the wrong type makes the frame malformed, `image` left out when there is none.
public enum ChannelCodec {
    public static func decode(_ raw: String) -> ServerFrame {
        guard let element = try? KxJsonTree.parse(raw), case .object(let object) = element else {
            return .malformed(reason: "not a JSON object")
        }
        guard case .literal(let type, true)? = object["type"] else {
            return .malformed(reason: "missing type")
        }
        do {
            switch type {
            case "status":
                return .status(status: try requiredString(object, "status"))
            case "thinking":
                return .thinking(text: try requiredString(object, "text"))
            case "reply":
                return .reply(
                    id: try requiredString(object, "id"),
                    text: try requiredString(object, "text"),
                    audioPath: try optionalString(object, "audio_url")
                )
            case "confirm":
                return .confirm(ConfirmPrompt(
                    id: try requiredString(object, "id"),
                    tool: try requiredString(object, "tool"),
                    app: try string(object, "app", default: ""),
                    action: try string(object, "action", default: ""),
                    description: try optionalString(object, "description"),
                    fields: try fields(object["fields"]),
                    timeoutMs: try long(object, "timeout_ms", default: defaultConfirmTimeoutMs)
                ))
            case "confirm_closed":
                return .confirmClosed(id: try requiredString(object, "id"), reason: try string(object, "reason", default: ""))
            case "action":
                return .action(id: try requiredString(object, "id"), name: try requiredString(object, "name"), args: try stringMap(object["args"]))
            default:
                return .unknown(type: type)
            }
        } catch {
            return .malformed(reason: "invalid '\(type)' frame")
        }
    }

    /// `{"id":…,"text":…,"source":…,"image":…}`, in that order; `image` is left out when nil, as iOS
    /// does for text-only messages.
    public static func encode(_ frame: OutgoingFrame) -> String {
        var json = "{\"id\":" + KxJsonWriter.quoted(frame.id)
        json += ",\"text\":" + KxJsonWriter.quoted(frame.text)
        json += ",\"source\":" + KxJsonWriter.quoted(frame.source.wire)
        if let image = frame.imageBase64 { json += ",\"image\":" + KxJsonWriter.quoted(image) }
        return json + "}"
    }

    /// The phone's assistant frames, field for field as Android's kotlinx.serialization writes them.
    public static func encode(_ frame: PhoneFrame) -> String {
        switch frame {
        case let .hello(platform, actions, profile):
            var json = "{\"type\":\"hello\",\"platform\":" + KxJsonWriter.quoted(platform)
                + ",\"actions\":" + stringArray(actions)
            // Absent fields are left out (Android's `explicitNulls = false`).
            if let profile {
                json += ",\"device\":" + KxJsonWriter.quoted(profile.device)
                json += ",\"apps\":[" + profile.apps.map(app).joined(separator: ",") + "]"
                json += ",\"memory\":" + stringArray(profile.memory)
            }
            return json + "}"
        case let .confirmAnswer(id, allow):
            return "{\"type\":\"confirm_answer\",\"id\":" + KxJsonWriter.quoted(id) + ",\"allow\":" + (allow ? "true" : "false") + "}"
        case let .actionResult(id, ok, text):
            return "{\"type\":\"action_result\",\"id\":" + KxJsonWriter.quoted(id) + ",\"ok\":" + (ok ? "true" : "false")
                + ",\"text\":" + KxJsonWriter.quoted(text) + "}"
        }
    }

    /// An app for Claude: `{"name":…,"aka":[…],"music":true}`, `aka` and `music` only when there are some.
    private static func app(_ app: InstalledApp) -> String {
        var json = "{\"name\":" + KxJsonWriter.quoted(app.label)
        if !app.aliases.isEmpty { json += ",\"aka\":" + stringArray(app.aliases) }
        if app.music { json += ",\"music\":true" }
        return json + "}"
    }

    private static func stringArray(_ values: [String]) -> String {
        "[" + values.map(KxJsonWriter.quoted).joined(separator: ",") + "]"
    }

    /// The server's default (channel/assistant.ts `CONFIRM_TIMEOUT_MS`), for a frame without one.
    static let defaultConfirmTimeoutMs: Int64 = 120_000

    /// A `String = default` property: absent is the default; otherwise it must be a quoted string.
    static func string(_ object: KxJsonObject, _ key: String, default value: String) throws -> String {
        switch object[key] {
        case nil: return value
        case .literal(let content, true)?: return content
        default: throw KxJsonError(message: "invalid \(key)")
        }
    }

    /// A `Long = default` property: absent is the default; otherwise an unquoted whole number.
    static func long(_ object: KxJsonObject, _ key: String, default value: Int64) throws -> Int64 {
        switch object[key] {
        case nil: return value
        case .literal(let content, false)?:
            guard let number = Int64(content) else { throw KxJsonError(message: "invalid \(key)") }
            return number
        default: throw KxJsonError(message: "invalid \(key)")
        }
    }

    /// `List<FieldDto> = emptyList()`: each an object with quoted `name` and `value`.
    static func fields(_ element: KxJsonElement?) throws -> [ConfirmField] {
        switch element {
        case nil: return []
        case .array(let items)?:
            return try items.map { item in
                guard case .object(let field) = item else { throw KxJsonError(message: "invalid fields") }
                return ConfirmField(try requiredString(field, "name"), try requiredString(field, "value"))
            }
        default: throw KxJsonError(message: "invalid fields")
        }
    }

    /// `Map<String, String> = emptyMap()`: an object of quoted strings.
    static func stringMap(_ element: KxJsonElement?) throws -> [String: String] {
        switch element {
        case nil: return [:]
        case .object(let object)?:
            var map: [String: String] = [:]
            for units in object.keys {
                let key = String(decoding: units, as: UTF16.self)
                guard case .literal(let content, true)? = object[key] else { throw KxJsonError(message: "invalid args") }
                map[key] = content
            }
            return map
        default: throw KxJsonError(message: "invalid args")
        }
    }

    /// A non-null `String` property of a tree-decoded class: present and a quoted string.
    static func requiredString(_ object: KxJsonObject, _ key: String) throws -> String {
        guard case .literal(let content, true)? = object[key] else { throw KxJsonError(message: "invalid \(key)") }
        return content
    }

    /// A `String? = null` property: absent or `null` is nil; otherwise it must be a quoted string.
    static func optionalString(_ object: KxJsonObject, _ key: String) throws -> String? {
        switch object[key] {
        case nil, .null?: return nil
        case .literal(let content, true)?: return content
        default: throw KxJsonError(message: "invalid \(key)")
        }
    }
}
