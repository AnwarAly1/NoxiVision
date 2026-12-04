package com.noxideus.visionclaude.core.network.channel

import com.noxideus.visionclaude.core.model.FrameSourceType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement

/** A server → client WebSocket frame (PROTOCOL.md §1.2). */
sealed interface ServerFrame {
    data class Status(val status: String) : ServerFrame

    data class Thinking(val text: String) : ServerFrame

    /**
     * A new reply, or an edit when [id] was seen before. [audioPath] is the
     * server-relative `audio_url` (e.g. `/files/tts-1.mp3`); absent on edits.
     */
    data class Reply(val id: String, val text: String, val audioPath: String?) : ServerFrame

    /** A well-formed frame with a type this client does not know. Ignored. */
    data class Unknown(val type: String) : ServerFrame

    /** Not JSON, not an object, no `type`, or missing required fields. Ignored. */
    data class Malformed(val reason: String) : ServerFrame
}

/** A client → server WebSocket frame (PROTOCOL.md §1.2). */
data class OutgoingFrame(
    val id: String,
    val text: String,
    val source: FrameSourceType,
    /** Standard base64 of the JPEG bytes, without a `data:` prefix. */
    val imageBase64: String? = null,
) {
    override fun toString(): String =
        "OutgoingFrame(id=$id, text=${text.length} chars, source=${source.wire}, image=${imageBase64?.length ?: 0} chars)"
}

object ChannelCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    @Serializable
    private data class StatusDto(val status: String)

    @Serializable
    private data class ThinkingDto(val text: String)

    @Serializable
    private data class ReplyDto(
        val id: String,
        val text: String,
        @SerialName("audio_url") val audioUrl: String? = null,
    )

    @Serializable
    private data class ClientDto(
        val id: String,
        val text: String,
        val source: String,
        val image: String? = null,
    )

    fun decode(raw: String): ServerFrame {
        val obj = try {
            json.parseToJsonElement(raw) as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: return ServerFrame.Malformed("not a JSON object")

        val type = (obj["type"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: return ServerFrame.Malformed("missing type")

        return try {
            when (type) {
                "status" -> ServerFrame.Status(json.decodeFromJsonElement<StatusDto>(obj).status)
                "thinking" -> ServerFrame.Thinking(json.decodeFromJsonElement<ThinkingDto>(obj).text)
                "reply" -> json.decodeFromJsonElement<ReplyDto>(obj).let {
                    ServerFrame.Reply(it.id, it.text, it.audioUrl)
                }
                else -> ServerFrame.Unknown(type)
            }
        } catch (e: SerializationException) {
            ServerFrame.Malformed("invalid '$type' frame")
        } catch (e: IllegalArgumentException) {
            ServerFrame.Malformed("invalid '$type' frame")
        }
    }

    /** `image` is omitted when null, as iOS does for text-only messages. */
    fun encode(frame: OutgoingFrame): String = json.encodeToString(
        ClientDto.serializer(),
        ClientDto(
            id = frame.id,
            text = frame.text,
            source = frame.source.wire,
            image = frame.imageBase64,
        ),
    )
}
