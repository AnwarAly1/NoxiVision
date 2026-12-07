package com.noxideus.noxivision.core.network.channel

import com.noxideus.noxivision.core.model.ConfirmField
import com.noxideus.noxivision.core.model.ConfirmPrompt
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.Notice
import com.noxideus.noxivision.core.model.PhoneProfile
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

    /** Claude Code asks whether a tool may run (PROTOCOL.md §1.8). */
    data class Confirm(val prompt: ConfirmPrompt) : ServerFrame

    /** A prompt was answered (by this phone or another) or timed out: its sheet closes. */
    data class ConfirmClosed(val id: String, val reason: String) : ServerFrame

    /** Claude asks the phone to do something (PROTOCOL.md §1.8): [name] is a phone tool, [args] its arguments as text. */
    data class Action(val id: String, val name: String, val args: Map<String, String>) : ServerFrame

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

/** The phone's other frames to the server (PROTOCOL.md §1.8). */
sealed interface PhoneFrame {
    /**
     * Sent once connected, and again when [profile] changes: which phone tools this phone runs, and
     * what Claude is told about it (its apps, the user's notes for Claude).
     */
    data class Hello(val platform: String, val actions: List<String>, val profile: PhoneProfile? = null) : PhoneFrame

    data class ConfirmAnswer(val id: String, val allow: Boolean) : PhoneFrame

    data class ActionResult(val id: String, val ok: Boolean, val text: String) : PhoneFrame

    data class NoticeFrame(val notice: Notice) : PhoneFrame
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
    private data class FieldDto(val name: String, val value: String)

    @Serializable
    private data class ConfirmDto(
        val id: String,
        val tool: String,
        val app: String = "",
        val action: String = "",
        val description: String? = null,
        val fields: List<FieldDto> = emptyList(),
        @SerialName("timeout_ms") val timeoutMs: Long = DEFAULT_CONFIRM_TIMEOUT_MS,
    )

    @Serializable
    private data class ConfirmClosedDto(val id: String, val reason: String = "")

    @Serializable
    private data class ActionDto(val id: String, val name: String, val args: Map<String, String> = emptyMap())

    @Serializable
    private data class HelloDto(
        val type: String = "hello",
        val platform: String,
        val actions: List<String>,
        val device: String? = null,
        val apps: List<AppDto>? = null,
        val memory: List<String>? = null,
    )

    /** An app for Claude: its name, the other names it goes by, whether play_music can use it. */
    @Serializable
    private data class AppDto(val name: String, val aka: List<String>? = null, val music: Boolean? = null)

    @Serializable
    private data class ConfirmAnswerDto(val type: String = "confirm_answer", val id: String, val allow: Boolean)

    @Serializable
    private data class ActionResultDto(val type: String = "action_result", val id: String, val ok: Boolean, val text: String)

    @Serializable
    private data class NoticeDto(
        val type: String = "notice",
        val id: String,
        val app: String,
        val sender: String,
        val text: String,
        val conversation: String? = null,
    )

    /** The server's default (channel/assistant.ts `CONFIRM_TIMEOUT_MS`), for a frame without one. */
    private const val DEFAULT_CONFIRM_TIMEOUT_MS = 120_000L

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
                "confirm" -> json.decodeFromJsonElement<ConfirmDto>(obj).let {
                    ServerFrame.Confirm(
                        ConfirmPrompt(
                            id = it.id,
                            tool = it.tool,
                            app = it.app,
                            action = it.action,
                            description = it.description,
                            fields = it.fields.map { f -> ConfirmField(f.name, f.value) },
                            timeoutMs = it.timeoutMs,
                        ),
                    )
                }
                "confirm_closed" -> json.decodeFromJsonElement<ConfirmClosedDto>(obj).let { ServerFrame.ConfirmClosed(it.id, it.reason) }
                "action" -> json.decodeFromJsonElement<ActionDto>(obj).let { ServerFrame.Action(it.id, it.name, it.args) }
                else -> ServerFrame.Unknown(type)
            }
        } catch (e: SerializationException) {
            ServerFrame.Malformed("invalid '$type' frame")
        } catch (e: IllegalArgumentException) {
            ServerFrame.Malformed("invalid '$type' frame")
        }
    }

    fun encode(frame: PhoneFrame): String = when (frame) {
        is PhoneFrame.Hello -> json.encodeToString(
            HelloDto.serializer(),
            HelloDto(
                platform = frame.platform,
                actions = frame.actions,
                device = frame.profile?.device,
                apps = frame.profile?.apps?.map { app ->
                    AppDto(name = app.label, aka = app.aliases.takeIf { it.isNotEmpty() }, music = true.takeIf { app.music })
                },
                memory = frame.profile?.memory,
            ),
        )
        is PhoneFrame.ConfirmAnswer -> json.encodeToString(ConfirmAnswerDto.serializer(), ConfirmAnswerDto(id = frame.id, allow = frame.allow))
        is PhoneFrame.ActionResult -> json.encodeToString(ActionResultDto.serializer(), ActionResultDto(id = frame.id, ok = frame.ok, text = frame.text))
        is PhoneFrame.NoticeFrame -> frame.notice.let {
            json.encodeToString(NoticeDto.serializer(), NoticeDto(id = it.id, app = it.app, sender = it.sender, text = it.text, conversation = it.conversation))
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
