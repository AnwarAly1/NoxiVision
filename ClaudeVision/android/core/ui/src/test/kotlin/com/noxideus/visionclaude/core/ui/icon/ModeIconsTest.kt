package com.noxideus.visionclaude.core.ui.icon

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.noxideus.visionclaude.core.model.BuiltInModes
import com.noxideus.visionclaude.core.model.CustomModeChoices
import org.junit.Test

class ModeIconsTest {

    @Test
    fun `every built-in and custom choice icon has its own drawable`() {
        val names = BuiltInModes.all.map { it.icon } + CustomModeChoices.icons
        assertThat(ModeIcons.knownNames).containsExactlyElementsIn(names)
        assertThat(names.map(ModeIcons::drawable).toSet()).hasSize(names.size)
    }

    @Test
    fun `an unknown icon name falls back to the star`() {
        assertThat(ModeIcons.drawable("sparkles")).isEqualTo(ModeIcons.drawable("star.fill"))
    }

    @Test
    fun `colors are read as iOS reads them`() {
        assertThat(modeColor("#E87B35")).isEqualTo(Color(0xFFE87B35))
        assertThat(modeColor("3B82F6")).isEqualTo(Color(0xFF3B82F6))
        // iOS falls back to orange on anything else.
        assertThat(modeColor("#FFF")).isEqualTo(Color(0xFFE87B35))
        assertThat(modeColor("#GGGGGG")).isEqualTo(Color(0xFFE87B35))
    }
}
