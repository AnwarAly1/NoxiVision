package com.noxideus.visionclaude.core.network.gateway

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** PROTOCOL.md §5, Gateway vectors. */
class GatewayCodecTest {

    @Test
    fun `first turn has text and the image, no conversation id`() {
        assertThat(GatewayCodec.encode(ChatRequestDto("…", listOf("/9j/4AAQ…"))))
            .isEqualTo("""{"text":"…","images":["/9j/4AAQ…"]}""")
    }

    @Test
    fun `later turn has no image and the conversation id`() {
        assertThat(GatewayCodec.encode(ChatRequestDto("…", emptyList(), "6f1c…")))
            .isEqualTo("""{"text":"…","images":[],"conversation_id":"6f1c…"}""")
    }

    @Test
    fun `response with tool calls whose results are any JSON`() {
        val dto = GatewayCodec.decodeResponse(
            """{"text":"That's a mug.","tool_calls":[{"name":"slack_send","result":{"ok":true}},{"name":"n","result":"x"},{"name":"m","result":null}],"conversation_id":"uuid","extra":1}""",
        )
        assertThat(dto).isEqualTo(
            ChatResponseDto("That's a mug.", listOf(ToolCallDto("slack_send"), ToolCallDto("n"), ToolCallDto("m")), "uuid"),
        )
    }

    @Test
    fun `not a response`() {
        assertThat(GatewayCodec.decodeResponse("<html>")).isNull()
        assertThat(GatewayCodec.decodeResponse("[1,2]")).isNull()
    }

    @Test
    fun `error bodies`() {
        assertThat(GatewayCodec.decodeError("""{"error":"Too many requests — try again later","retryAfter":42}"""))
            .isEqualTo(ErrorDto("Too many requests — try again later", 42))
        assertThat(GatewayCodec.decodeError("""{"error":"Must provide text or images"}"""))
            .isEqualTo(ErrorDto("Must provide text or images", null))
        assertThat(GatewayCodec.decodeError("Bad Gateway")).isNull()
    }
}
