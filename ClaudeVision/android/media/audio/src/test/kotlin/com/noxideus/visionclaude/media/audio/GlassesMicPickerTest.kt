package com.noxideus.visionclaude.media.audio

import android.media.AudioDeviceInfo
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GlassesMicPickerTest {

    private fun pick(vararg devices: MicCandidate) = GlassesMicPicker.pick(devices.toList()) { it }

    private val builtIn = MicCandidate(AudioDeviceInfo.TYPE_BUILTIN_MIC, "Galaxy S26 Ultra")
    private val glassesSco = MicCandidate(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Oakley Meta HSTN")
    private val carSco = MicCandidate(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, "Car kit")
    private val glassesBle = MicCandidate(AudioDeviceInfo.TYPE_BLE_HEADSET, "Ray-Ban Meta")
    private val budsBle = MicCandidate(AudioDeviceInfo.TYPE_BLE_HEADSET, "Galaxy Buds")

    @Test
    fun `glasses names are matched without case`() {
        assertThat(GlassesMicPicker.looksLikeGlasses("Ray-Ban Meta 0A1B")).isTrue()
        assertThat(GlassesMicPicker.looksLikeGlasses("RAYBAN STORIES")).isTrue()
        assertThat(GlassesMicPicker.looksLikeGlasses("Oakley Meta HSTN")).isTrue()
        assertThat(GlassesMicPicker.looksLikeGlasses("Galaxy Buds")).isFalse()
    }

    @Test
    fun `hands-free first, then LE audio, a glasses name winning within each`() {
        assertThat(pick(builtIn, carSco, glassesSco)).isEqualTo(glassesSco)
        assertThat(pick(glassesBle, carSco)).isEqualTo(carSco)
        assertThat(pick(budsBle, glassesBle)).isEqualTo(glassesBle)
        assertThat(pick(builtIn, budsBle)).isEqualTo(budsBle)
    }

    @Test
    fun `no Bluetooth mic, no pick`() {
        assertThat(pick(builtIn)).isNull()
        assertThat(pick()).isNull()
    }
}
