package com.noxideus.visionclaude.core.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ModesTest {

    private val chef = VisionMode("custom_1a2b3c4d", "Chef", "fork.knife", "#EF4444", "You are a chef.", listOf("What can I cook?"), false)

    @Test
    fun `a fresh install has General active and every mode shown`() {
        val state = ModesState()
        assertThat(state.active).isEqualTo(BuiltInModes.General)
        assertThat(state.visible).isEqualTo(BuiltInModes.all)
    }

    @Test
    fun `an unknown active id falls back to General`() {
        assertThat(ModesState(activeId = "custom_gone").active).isEqualTo(BuiltInModes.General)
    }

    @Test
    fun `custom modes follow the built-in ones and can be active`() {
        val state = ModesState(custom = listOf(chef), activeId = chef.id)
        assertThat(state.all.last()).isEqualTo(chef)
        assertThat(state.active).isEqualTo(chef)
    }

    @Test
    fun `hidden built-in modes leave the pills, except the active one`() {
        val state = ModesState(hiddenBuiltInIds = setOf("hvac", "plumber"), activeId = "plumber")
        assertThat(state.visible.map { it.id }).doesNotContain("hvac")
        assertThat(state.visible.map { it.id }).contains("plumber")
        assertThat(state.isShown(BuiltInModes.Plumber)).isFalse()
        assertThat(state.isShown(chef)).isTrue()
    }

    @Test
    fun `Save needs a name and a prompt`() {
        assertThat(ModeDraft(name = "Chef", systemPrompt = "Cook.").canSave).isTrue()
        assertThat(ModeDraft(name = "  ", systemPrompt = "Cook.").canSave).isFalse()
        assertThat(ModeDraft(name = "Chef", systemPrompt = " \n ").canSave).isFalse()
    }

    @Test
    fun `a draft becomes a custom mode as on iOS`() {
        val draft = ModeDraft(" Chef ", "fork.knife", "#EF4444", " You are a chef. ", "What can I cook?, , Is this fresh? ,")
        val mode = draft.toMode("custom_1a2b3c4d")
        assertThat(mode).isEqualTo(
            VisionMode("custom_1a2b3c4d", "Chef", "fork.knife", "#EF4444", "You are a chef.", listOf("What can I cook?", "Is this fresh?"), false),
        )
        assertThat(ModeDraft.of(mode).toMode(mode.id)).isEqualTo(mode)
    }

    @Test
    fun `new custom ids are custom_ and 8 lowercase hex digits`() {
        repeat(20) { assertThat(ModeDraft.newId()).matches("custom_[0-9a-f]{8}") }
    }
}

class CodesTest {

    @Test
    fun `the scan message is the iOS sentence with a readable type`() {
        assertThat(DetectedCode(CodeType.QR, "https://example.com").scanMessage())
            .isEqualTo("I scanned a QR code: https://example.com. What is this?")
        assertThat(DetectedCode(CodeType.EAN_13, "6111242100015").scanMessage())
            .isEqualTo("I scanned a EAN-13 code: 6111242100015. What is this?")
    }

    @Test
    fun `the same value is ignored while it stays in view`() {
        val debouncer = CodeDebouncer()
        assertThat(debouncer.accept("A", 0)).isTrue()
        assertThat(debouncer.accept("A", 2_000)).isFalse()
        // Still in view: each sighting restarts the 3 s.
        assertThat(debouncer.accept("A", 4_500)).isFalse()
        // Gone for 3 s, then back.
        assertThat(debouncer.accept("A", 7_500)).isTrue()
    }

    @Test
    fun `a different value is reported at once`() {
        val debouncer = CodeDebouncer()
        assertThat(debouncer.accept("A", 0)).isTrue()
        assertThat(debouncer.accept("B", 100)).isTrue()
        assertThat(debouncer.accept("A", 200)).isTrue()
    }

    @Test
    fun `reset forgets the last value`() {
        val debouncer = CodeDebouncer()
        debouncer.accept("A", 0)
        debouncer.reset()
        assertThat(debouncer.accept("A", 100)).isTrue()
    }
}
