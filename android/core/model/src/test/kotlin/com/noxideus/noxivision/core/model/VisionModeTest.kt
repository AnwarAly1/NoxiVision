package com.noxideus.noxivision.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class VisionModeTest {

    @Test
    fun `wire text matches the iOS format exactly`() {
        val mode = BuiltInModes.General.copy(name = "General", systemPrompt = "Prompt.")
        assertThat(mode.wireText("hi", manner = null)).isEqualTo("[Mode: General] Prompt.\n\nUser: hi")
    }

    @Test
    fun `Android adds the butler manner after the mode's prompt, keeping iOS's layout`() {
        val mode = BuiltInModes.General.copy(name = "General", systemPrompt = "Prompt.")
        assertThat(mode.wireText("hi")).isEqualTo("[Mode: General] Prompt. ${Manner.BUTLER}\n\nUser: hi")
        assertThat(Manner.BUTLER).contains("British")
        assertThat(Manner.BUTLER).contains("\"sir\"")
        assertThat(Manner.BUTLER).doesNotContain("\n")
    }

    @Test
    fun `the 9 built-in modes are the same in the Swift source (NoxiCore), in the same order`() {
        val swift = File(SWIFT_MODES).readText()
        val order = Regex("""static let all: \[VisionMode] = \[(.*?)]""", RegexOption.DOT_MATCHES_ALL)
            .find(swift)!!.groupValues[1].split(",").map(String::trim)
        assertThat(order).hasSize(9)
        assertThat(BuiltInModes.all).hasSize(9)
        order.zip(BuiltInModes.all).forEach { (swiftName, mode) ->
            val block = swift.substringAfter("static let $swiftName = VisionMode(").substringBefore("\n    )")
            fun field(name: String) = Regex("""$name: "((?:[^"\\]|\\.)*)"""").find(block)!!.groupValues[1]
            val actions = Regex("""quickActions: \[(.*)]""").find(block)!!.groupValues[1]
                .split("\", \"").map { it.trim('"') }
            assertThat(mode.id).isEqualTo(field("id"))
            assertThat(mode.name).isEqualTo(field("name"))
            assertThat(mode.icon).isEqualTo(field("icon"))
            assertThat(mode.color).isEqualTo(field("color"))
            assertThat(mode.systemPrompt).isEqualTo(field("systemPrompt"))
            assertThat(mode.quickActions).isEqualTo(actions)
            assertThat(mode.quickActions).hasSize(4)
            assertThat(mode.isBuiltIn).isTrue()
        }
        assertThat(BuiltInModes.QrScanner.id).isEqualTo(BuiltInModes.QR_SCANNER_ID)
    }

    @Test
    fun `the custom-mode icons and colors are the same in the Swift source (NoxiCore)`() {
        val swift = File(SWIFT_CHOICES).readText()
        fun list(name: String) = Regex("""public static let $name: \[String] = \[(.*?)]""", RegexOption.DOT_MATCHES_ALL)
            .find(swift)!!.groupValues[1].split(",").map { it.trim().trim('"') }.filter(String::isNotEmpty)
        assertThat(CustomModeChoices.icons).isEqualTo(list("icons"))
        assertThat(CustomModeChoices.icons).hasSize(52)
        assertThat(CustomModeChoices.colors).isEqualTo(list("colors"))
        assertThat(CustomModeChoices.colors).hasSize(12)
    }

    private companion object {
        /** Tests run from the module directory (`android/core/model`). */
        const val SWIFT_MODES = "../../../ios/NoxiCore/Sources/NoxiCore/VisionMode.swift"
        const val SWIFT_CHOICES = "../../../ios/NoxiCore/Sources/NoxiCore/CustomModeChoices.swift"
    }
}

class TranscriptTest {

    private val user = TranscriptEntry("android-1-1", Role.USER, "hi", 1)
    private val reply = TranscriptEntry("vc10-1", Role.ASSISTANT, "A red mug.", 2)

    @Test
    fun `a new reply id appends an assistant entry`() {
        val result = listOf(user).upsertReply("vc10-1", "A red mug.", 2)
        assertThat(result.isEdit).isFalse()
        assertThat(result.entries).containsExactly(user, reply).inOrder()
    }

    @Test
    fun `a known reply id edits in place, keeping position and time`() {
        val later = TranscriptEntry("vc10-2", Role.ASSISTANT, "Anything else?", 3)
        val result = listOf(user, reply, later).upsertReply("vc10-1", "A red ceramic mug.", 99)
        assertThat(result.isEdit).isTrue()
        assertThat(result.entries).containsExactly(user, reply.copy(text = "A red ceramic mug."), later).inOrder()
    }

    @Test
    fun `an edit aimed at a user message id becomes a new assistant entry`() {
        val result = listOf(user).upsertReply("android-1-1", "Edited?", 5)
        assertThat(result.isEdit).isFalse()
        assertThat(result.entries.first()).isEqualTo(user)
        assertThat(result.entries.last()).isEqualTo(TranscriptEntry("android-1-1", Role.ASSISTANT, "Edited?", 5))
    }

    @Test
    fun `a gateway reply keeps the tools it used (PARITY B8)`() {
        val result = listOf(user).upsertReply("gw-android-1-1", "Sent.", 6, listOf("slack_send", "gmail_draft"))
        assertThat(result.entries.last().toolNames).containsExactly("slack_send", "gmail_draft").inOrder()
    }
}
