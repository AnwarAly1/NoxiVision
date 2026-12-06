package com.noxideus.visionclaude.media.audio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.k2fsa.sherpa.onnx.KeywordSpotter
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.random.Random

/**
 * The "Hey Claude" model on a real phone, with the app's own assets, settings and native libraries
 * (ARCHITECTURE.md §6.6). The model of 2026-12-05 (the "-mobile" archive) ended the app on its
 * first decode; these tests would have caught it.
 */
@RunWith(AndroidJUnit4::class)
class WakeWordModelTest {

    private val assets = InstrumentationRegistry.getInstrumentation().targetContext.assets
    private val spotter = KeywordSpotter(assets, wakeWordConfig())

    @After
    fun tearDown() = spotter.release()

    @Test
    fun decodesTenSecondsOfQuietNoiseWithoutAWake() {
        val random = Random(42)
        val noise = FloatArray(10 * MicFeed.SAMPLE_RATE) { (random.nextFloat() - 0.5f) * 0.01f }
        val result = spotter.spot(noise)
        assertThat(result.decodes).isAtLeast(25)
        assertThat(result.heard).isEmpty()
    }

    @Test
    fun spotsAPhraseInRealSpeech() {
        // "After early nightfall the yellow lamps would light up here and there …"
        val result = spotter.spot(speech(), keywords = "▁ L IGHT ▁UP @LIGHT_UP")
        assertThat(result.heard).containsExactly("LIGHT_UP")
    }

    @Test
    fun theSameSpeechIsNotHeyClaude() {
        assertThat(spotter.spot(speech()).heard).isEmpty()
    }

    /** The model archive's sample 0.wav: 16 kHz mono 16-bit PCM. */
    private fun speech(): FloatArray {
        val wav = readWav(assets.open("wakeword-test/light-up.wav").use { it.readBytes() })
        assertThat(wav.rate).isEqualTo(MicFeed.SAMPLE_RATE)
        return wav.samples
    }
}
