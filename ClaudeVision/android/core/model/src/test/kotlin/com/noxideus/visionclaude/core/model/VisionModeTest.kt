package com.noxideus.visionclaude.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.io.File

class VisionModeTest {

    @Test
    fun `wire text matches the iOS format exactly`() {
        val mode = BuiltInModes.General.copy(name = "General", systemPrompt = "Prompt.")
        assertThat(mode.wireText("hi")).isEqualTo("[Mode: General] Prompt.\n\nUser: hi")
    }

    @Test
    fun `General is copied verbatim from the Swift source`() {
        val swift = File(SWIFT_MODES).readText()
        val block = swift.substringAfter("static let general = VisionMode(").substringBefore("\n    )")
        fun field(name: String) = Regex("""$name: "((?:[^"\\]|\\.)*)"""").find(block)!!.groupValues[1]
        val actions = Regex("""quickActions: \[(.*)]""").find(block)!!.groupValues[1]
            .split("\", \"").map { it.trim('"') }

        val general = BuiltInModes.General
        assertThat(general.id).isEqualTo(field("id"))
        assertThat(general.name).isEqualTo(field("name"))
        assertThat(general.icon).isEqualTo(field("icon"))
        assertThat(general.color).isEqualTo(field("color"))
        assertThat(general.systemPrompt).isEqualTo(field("systemPrompt"))
        assertThat(general.quickActions).isEqualTo(actions)
    }

    private companion object {
        /** Tests run from the module directory (`android/core/model`). */
        const val SWIFT_MODES = "../../../ios/ClaudeVision/Models/VisionMode.swift"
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
}
