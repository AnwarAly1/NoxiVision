import Foundation

/// A server → client WebSocket frame (PROTOCOL.md §1.2).
public enum ServerFrame: Equatable, Hashable, Sendable {
    case status(status: String)

    case thinking(text: String)

    /// A new reply, or an edit when `id` was seen before. `audioPath` is the server-relative `audio_url`
    /// (e.g. `/files/tts-1.mp3`); absent on edits.
    case reply(id: String, text: String, audioPath: String?)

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
