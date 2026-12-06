package com.noxideus.visionclaude.media.audio

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.OnlineStream
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
        val noise = FloatArray(10 * RATE) { (random.nextFloat() - 0.5f) * 0.01f }
        val stream = spotter.createStream()
        val result = spot(stream, noise)
        assertThat(result.decodes).isAtLeast(25)
        assertThat(result.heard).isEmpty()
    }

    @Test
    fun spotsAPhraseInRealSpeech() {
        // "After early nightfall the yellow lamps would light up here and there …"
        val stream = spotter.createStream("▁ L IGHT ▁UP @LIGHT_UP")
        val result = spot(stream, speech())
        assertThat(result.heard).containsExactly("LIGHT_UP")
    }

    @Test
    fun theSameSpeechIsNotHeyClaude() {
        val result = spot(spotter.createStream(), speech())
        assertThat(result.heard).isEmpty()
    }

    private class Spotted(val heard: List<String>, val decodes: Int)

    /** Feeds [samples] then 2 s of silence in 100 ms batches, as the app does. */
    private fun spot(stream: OnlineStream, samples: FloatArray): Spotted {
        val heard = mutableListOf<String>()
        var decodes = 0
        val all = samples + FloatArray(2 * RATE)
        var start = 0
        while (start < all.size) {
            val end = minOf(start + RATE / 10, all.size)
            stream.acceptWaveform(all.copyOfRange(start, end), RATE)
            start = end
            while (spotter.isReady(stream)) {
                spotter.decode(stream)
                decodes++
                val keyword = spotter.getResult(stream).keyword
                if (keyword.isNotEmpty()) {
                    heard += keyword
                    spotter.reset(stream)
                }
            }
        }
        stream.release()
        return Spotted(heard, decodes)
    }

    /** The model archive's sample 0.wav: 16 kHz mono 16-bit PCM. */
    private fun speech(): FloatArray {
        val bytes = assets.open("wakeword-test/light-up.wav").use { it.readBytes() }
        val wav = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        // RIFF chunks after the 12-byte header; the samples are in "data".
        var at = 12
        while (at + 8 <= bytes.size) {
            val id = String(bytes, at, 4, Charsets.US_ASCII)
            val size = wav.getInt(at + 4)
            if (id == "fmt ") {
                assertThat(wav.getShort(at + 8 + 2).toInt()).isEqualTo(1) // mono
                assertThat(wav.getInt(at + 8 + 4)).isEqualTo(RATE)
            }
            if (id == "data") {
                val count = size / 2
                return FloatArray(count) { wav.getShort(at + 8 + it * 2) / 32_768f }
            }
            at += 8 + size + (size and 1)
        }
        error("no data chunk")
    }

    private companion object {
        const val RATE = MicFeed.SAMPLE_RATE
    }
}
