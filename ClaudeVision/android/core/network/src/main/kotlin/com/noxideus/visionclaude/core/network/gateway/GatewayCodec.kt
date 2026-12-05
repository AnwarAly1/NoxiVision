package com.noxideus.visionclaude.core.network.gateway

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** `POST /chat` request (PROTOCOL.md §2.3, `server/src/types.ts`). */
@Serializable
internal data class ChatRequestDto(
    val text: String,
    /** Plain base64 JPEGs; at most one, the latest frame. Always present, empty without a frame. */
    val images: List<String>,
    /** Absent on the first turn and after Reset. */
    @SerialName("conversation_id") val conversationId: String? = null,
)

/** A tool Claude called; only the name is shown (PARITY B8). `result` can be any JSON and is ignored. */
@Serializable
internal data class ToolCallDto(val name: String = "")

@Serializable
internal data class ChatResponseDto(
    val text: String = "",
    @SerialName("tool_calls") val toolCalls: List<ToolCallDto> = emptyList(),
    @SerialName("conversation_id") val conversationId: String? = null,
)

/** Error bodies: `{"error": …}`, plus `retryAfter` on 429 (PROTOCOL.md §2.2). */
@Serializable
internal data class ErrorDto(
    val error: String? = null,
    val retryAfter: Int? = null,
)

internal object GatewayCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    fun encode(request: ChatRequestDto): String = json.encodeToString(ChatRequestDto.serializer(), request)

    /** Null when the body is not a chat response. */
    fun decodeResponse(body: String): ChatResponseDto? = decode(body) { json.decodeFromString(ChatResponseDto.serializer(), it) }

    /** Null when the body is not JSON with the expected fields. */
    fun decodeError(body: String): ErrorDto? = decode(body) { json.decodeFromString(ErrorDto.serializer(), it) }

    private inline fun <T> decode(body: String, block: (String) -> T): T? = try {
        block(body)
    } catch (e: SerializationException) {
        null
    } catch (e: IllegalArgumentException) {
        null
    }
}
