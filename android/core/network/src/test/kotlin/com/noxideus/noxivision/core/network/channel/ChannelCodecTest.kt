package com.noxideus.noxivision.core.network.channel

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.ConfirmField
import com.noxideus.noxivision.core.model.ConfirmPrompt
import com.noxideus.noxivision.core.model.FrameSourceType
import com.noxideus.noxivision.core.model.InstalledApp
import com.noxideus.noxivision.core.model.Notice
import com.noxideus.noxivision.core.model.PhoneProfile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

/** Test vectors from PROTOCOL.md §5. */
class ChannelCodecTest {

    // --- Server → client ---

    @Test
    fun `status connected`() {
        assertThat(ChannelCodec.decode("""{"type":"status","status":"connected"}"""))
            .isEqualTo(ServerFrame.Status("connected"))
    }

    @Test
    fun `thinking`() {
        assertThat(ChannelCodec.decode("""{"type":"thinking","text":"Looking…"}"""))
            .isEqualTo(ServerFrame.Thinking("Looking…"))
    }

    @Test
    fun `reply with audio_url`() {
        val raw = """{"type":"reply","id":"vc1764859200123-1","text":"A red mug.","audio_url":"/files/tts-1764859200456.mp3"}"""
        assertThat(ChannelCodec.decode(raw))
            .isEqualTo(ServerFrame.Reply("vc1764859200123-1", "A red mug.", "/files/tts-1764859200456.mp3"))
    }

    @Test
    fun `edit reuses the id and has no audio_url`() {
        val raw = """{"type":"reply","id":"vc1764859200123-1","text":"A red ceramic mug."}"""
        assertThat(ChannelCodec.decode(raw))
            .isEqualTo(ServerFrame.Reply("vc1764859200123-1", "A red ceramic mug.", null))
    }

    @Test
    fun `reply without audio_url`() {
        val raw = """{"type":"reply","id":"vc1764859299999-2","text":"No audio this time."}"""
        assertThat(ChannelCodec.decode(raw))
            .isEqualTo(ServerFrame.Reply("vc1764859299999-2", "No audio this time.", null))
    }

    @Test
    fun `unknown fields are ignored`() {
        val raw = """{"type":"reply","id":"a","text":"b","audio_url":null,"extra":{"x":1}}"""
        assertThat(ChannelCodec.decode(raw)).isEqualTo(ServerFrame.Reply("a", "b", null))
    }

    @Test
    fun `unknown type is reported, not an error`() {
        assertThat(ChannelCodec.decode("""{"type":"something_new","x":1}"""))
            .isEqualTo(ServerFrame.Unknown("something_new"))
    }

    @Test
    fun `not json is malformed`() {
        assertThat(ChannelCodec.decode("not json")).isInstanceOf(ServerFrame.Malformed::class.java)
    }

    @Test
    fun `json that is not an object is malformed`() {
        assertThat(ChannelCodec.decode("""["reply"]""")).isInstanceOf(ServerFrame.Malformed::class.java)
        assertThat(ChannelCodec.decode("42")).isInstanceOf(ServerFrame.Malformed::class.java)
    }

    @Test
    fun `missing or non-string type is malformed`() {
        assertThat(ChannelCodec.decode("""{"status":"connected"}""")).isInstanceOf(ServerFrame.Malformed::class.java)
        assertThat(ChannelCodec.decode("""{"type":7}""")).isInstanceOf(ServerFrame.Malformed::class.java)
    }

    @Test
    fun `reply missing required fields is malformed`() {
        assertThat(ChannelCodec.decode("""{"type":"reply","text":"no id"}""")).isInstanceOf(ServerFrame.Malformed::class.java)
        assertThat(ChannelCodec.decode("""{"type":"reply","id":"x"}""")).isInstanceOf(ServerFrame.Malformed::class.java)
        assertThat(ChannelCodec.decode("""{"type":"reply","id":"x","text":null}""")).isInstanceOf(ServerFrame.Malformed::class.java)
        assertThat(ChannelCodec.decode("""{"type":"status"}""")).isInstanceOf(ServerFrame.Malformed::class.java)
        assertThat(ChannelCodec.decode("""{"type":"thinking"}""")).isInstanceOf(ServerFrame.Malformed::class.java)
    }

    // --- Client → server ---

    @Test
    fun `text-only frame from the phone has no image key`() {
        val encoded = ChannelCodec.encode(
            OutgoingFrame(
                id = "android-1764859200000-1",
                text = "[Mode: General] You are…\n\nUser: hi",
                source = FrameSourceType.PHONE,
            ),
        )
        assertThat(encoded).isEqualTo(
            """{"id":"android-1764859200000-1","text":"[Mode: General] You are…\n\nUser: hi","source":"iphone"}""",
        )
    }

    @Test
    fun `frame with image from the glasses`() {
        val encoded = ChannelCodec.encode(
            OutgoingFrame(
                id = "android-1764859200000-2",
                text = "[Mode: General] …\n\nUser: read this",
                source = FrameSourceType.GLASSES,
                imageBase64 = "/9j/4AAQ",
            ),
        )
        val obj = Json.parseToJsonElement(encoded).jsonObject
        assertThat(obj.keys).containsExactly("id", "text", "source", "image")
        assertThat(obj["source"]!!.jsonPrimitive.content).isEqualTo("rayban")
        assertThat(obj["image"]!!.jsonPrimitive.content).isEqualTo("/9j/4AAQ")
        assertThat(obj["text"]!!.jsonPrimitive.content).isEqualTo("[Mode: General] …\n\nUser: read this")
    }

    @Test
    fun `source wire values are exactly iphone and rayban`() {
        assertThat(FrameSourceType.entries.map { it.wire }).containsExactly("iphone", "rayban")
        FrameSourceType.entries.forEach { type ->
            val obj = Json.parseToJsonElement(ChannelCodec.encode(OutgoingFrame("i", "t", type))) as JsonObject
            assertThat(obj["source"]!!.jsonPrimitive.content).isEqualTo(type.wire)
        }
    }

    @Test
    fun `outgoing toString does not dump text or image`() {
        val frame = OutgoingFrame("id1", "secret words", FrameSourceType.PHONE, "AAAA")
        assertThat(frame.toString()).doesNotContain("secret words")
        assertThat(frame.toString()).doesNotContain("AAAA")
    }

    @Test
    fun `a permission prompt, its closing, and a phone action`() {
        val confirm = ChannelCodec.decode(
            """{"type":"confirm","id":"r1","tool":"mcp__claude_ai_Gmail__send_message","app":"Gmail","action":"Send message",""" +
                """"description":"Send an email","fields":[{"name":"To","value":"sara@example.com"}],"timeout_ms":120000}""",
        )
        assertThat(confirm).isEqualTo(
            ServerFrame.Confirm(
                ConfirmPrompt(
                    id = "r1",
                    tool = "mcp__claude_ai_Gmail__send_message",
                    app = "Gmail",
                    action = "Send message",
                    description = "Send an email",
                    fields = listOf(ConfirmField("To", "sara@example.com")),
                    timeoutMs = 120_000,
                ),
            ),
        )
        assertThat(ChannelCodec.decode("""{"type":"confirm_closed","id":"r1","reason":"timeout"}""")).isEqualTo(ServerFrame.ConfirmClosed("r1", "timeout"))
        assertThat(ChannelCodec.decode("""{"type":"action","id":"a1","name":"set_reminder","args":{"text":"Tea","in_minutes":"20"}}"""))
            .isEqualTo(ServerFrame.Action("a1", "set_reminder", mapOf("text" to "Tea", "in_minutes" to "20")))
        assertThat(ChannelCodec.decode("""{"type":"action","id":"a1"}""")).isInstanceOf(ServerFrame.Malformed::class.java)
    }

    @Test
    fun `the phone's assistant frames`() {
        fun obj(frame: PhoneFrame) = Json.parseToJsonElement(ChannelCodec.encode(frame)).jsonObject.mapValues { it.value.toString() }
        assertThat(obj(PhoneFrame.Hello("android", listOf("call", "media"))))
            .isEqualTo(mapOf("type" to "\"hello\"", "platform" to "\"android\"", "actions" to "[\"call\",\"media\"]"))
        assertThat(obj(PhoneFrame.ConfirmAnswer("r1", allow = false))).isEqualTo(mapOf("type" to "\"confirm_answer\"", "id" to "\"r1\"", "allow" to "false"))
        assertThat(obj(PhoneFrame.ActionResult("a1", ok = true, text = "Calling."))).containsEntry("text", "\"Calling.\"")
        assertThat(obj(PhoneFrame.NoticeFrame(Notice("m1", "WhatsApp", "Ali", "hi")))).isEqualTo(
            mapOf("type" to "\"notice\"", "id" to "\"m1\"", "app" to "\"WhatsApp\"", "sender" to "\"Ali\"", "text" to "\"hi\""),
        )
    }

    @Test
    fun `hello tells the server the phone, its apps and the user's notes`() {
        val profile = PhoneProfile(
            device = "Google Pixel 9, Android 17",
            apps = listOf(InstalledApp("WA Business", "com.whatsapp.w4b", listOf("WhatsApp Business")), InstalledApp("Spotify", "com.spotify.music", music = true)),
            memory = listOf("Play music in Spotify"),
        )
        val json = Json.parseToJsonElement(ChannelCodec.encode(PhoneFrame.Hello("android", listOf("open_app"), profile))).jsonObject
        assertThat(json["device"]?.jsonPrimitive?.content).isEqualTo("Google Pixel 9, Android 17")
        assertThat(json["apps"].toString()).isEqualTo("""[{"name":"WA Business","aka":["WhatsApp Business"]},{"name":"Spotify","music":true}]""")
        assertThat(json["memory"].toString()).isEqualTo("""["Play music in Spotify"]""")
    }
}
