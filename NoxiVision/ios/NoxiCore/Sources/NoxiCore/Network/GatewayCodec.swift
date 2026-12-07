import Foundation

/// `POST /chat` request (PROTOCOL.md §2.3, `server/src/types.ts`).
public struct ChatRequestDto: Equatable, Hashable, Sendable {
    public var text: String
    /// Plain base64 JPEGs; at most one, the latest frame. Always present, empty without a frame.
    public var images: [String]
    /// Absent on the first turn and after Reset. Kotlin: `conversationId` (`conversation_id`).
    public var conversationId: String?

    public init(text: String, images: [String], conversationId: String? = nil) {
        self.text = text
        self.images = images
        self.conversationId = conversationId
    }
}

/// A tool Claude called; only the name is shown (PARITY B8). `result` can be any JSON and is ignored.
public struct ToolCallDto: Equatable, Hashable, Sendable {
    public var name: String

    public init(name: String = "") {
        self.name = name
    }
}

/// The `POST /chat` answer.
public struct ChatResponseDto: Equatable, Hashable, Sendable {
    public var text: String
    public var toolCalls: [ToolCallDto]
    public var conversationId: String?

    public init(text: String = "", toolCalls: [ToolCallDto] = [], conversationId: String? = nil) {
        self.text = text
        self.toolCalls = toolCalls
        self.conversationId = conversationId
    }
}

/// Error bodies: `{"error": …}`, plus `retryAfter` on 429 (PROTOCOL.md §2.2).
public struct ErrorDto: Equatable, Hashable, Sendable {
    public var error: String?
    public var retryAfter: Int?

    public init(error: String? = nil, retryAfter: Int? = nil) {
        self.error = error
        self.retryAfter = retryAfter
    }
}

/// The Gateway's bodies, as Android's kotlinx.serialization reads and writes them: unknown fields
/// ignored, missing ones at their defaults, `conversation_id` left out when nil.
public enum GatewayCodec {
    /// `{"text":…,"images":[…]}` plus `"conversation_id":…` when there is one.
    public static func encode(_ request: ChatRequestDto) -> String {
        var json = "{\"text\":" + KxJsonWriter.quoted(request.text)
        json += ",\"images\":[" + request.images.map(KxJsonWriter.quoted).joined(separator: ",") + "]"
        if let conversationId = request.conversationId {
            json += ",\"conversation_id\":" + KxJsonWriter.quoted(conversationId)
        }
        return json + "}"
    }

    /// Nil when the body is not a chat response.
    public static func decodeResponse(_ body: String) -> ChatResponseDto? {
        try? KxStreaming.decode(body) { lexer in
            var response = ChatResponseDto()
            try KxStreaming.object(lexer, names: ["text", "tool_calls", "conversation_id"]) { index in
                switch index {
                case 0: response.text = try KxStreaming.string(lexer)
                case 1: response.toolCalls = try KxStreaming.list(lexer, decodeToolCall)
                default: response.conversationId = try KxStreaming.nullableString(lexer)
                }
            }
            return response
        }
    }

    private static func decodeToolCall(_ lexer: KxLexer) throws -> ToolCallDto {
        var call = ToolCallDto()
        try KxStreaming.object(lexer, names: ["name"]) { _ in
            call.name = try KxStreaming.string(lexer)
        }
        return call
    }

    /// Nil when the body is not JSON with the expected fields.
    public static func decodeError(_ body: String) -> ErrorDto? {
        try? KxStreaming.decode(body) { lexer in
            var error = ErrorDto()
            try KxStreaming.object(lexer, names: ["error", "retryAfter"]) { index in
                if index == 0 {
                    error.error = try KxStreaming.nullableString(lexer)
                } else {
                    error.retryAfter = try KxStreaming.nullableInt(lexer)
                }
            }
            return error
        }
    }
}
