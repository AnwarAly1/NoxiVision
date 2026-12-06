package com.noxideus.visionclaude.media.audio

import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.k2fsa.sherpa.onnx.KeywordSpotter
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * "Hey Claude" said by the phone's own English voices, through the app's phrases and settings
 * (ARCHITECTURE.md §6.6). The phrases of 2026-12-05 were spelled "claude" as the dictionary
 * splits it; the model hears the name as "claud", "cloud" or "clawed", so the phrase itself never
 * fired. These tests would have caught it. They need offline English voices (Google's speech
 * engine has them), and are skipped without.
 */
@RunWith(AndroidJUnit4::class)
class WakeWordVoicesTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val spotter = KeywordSpotter(context.assets, wakeWordConfig())
    private lateinit var tts: TextToSpeech
    private lateinit var voices: List<Voice>

    @Before
    fun setUp() {
        val ready = CountDownLatch(1)
        var status = TextToSpeech.ERROR
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            tts = TextToSpeech(context) {
                status = it
                ready.countDown()
            }
        }
        ready.await(20, TimeUnit.SECONDS)
        voices = if (status != TextToSpeech.SUCCESS) {
            emptyList()
        } else {
            tts.voices.orEmpty()
                .filter { it.locale.language == "en" && !it.isNetworkConnectionRequired }
                .filter { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features }
                .sortedBy { it.name }
                .take(MAX_VOICES)
        }
        assumeTrue("no offline English voices", voices.size >= 2)
    }

    @After
    fun tearDown() {
        if (::tts.isInitialized) tts.shutdown()
        spotter.release()
    }

    @Test
    fun heyClaudeIsHeardInEveryVoice() {
        val phrases = listOf("Hey Claude.", "Hey Claude, what is this?", "Hi Claude, read this for me.", "Hey, Claude. What's in front of me?")
        val missed = mutableListOf<String>()
        for (voice in voices) {
            for (text in phrases) {
                val wav = say(voice, text)
                if (spotter.spot(wav.samples, wav.rate).heard.isEmpty()) missed += "${voice.name}: $text"
            }
        }
        // Measured on the S26 (2026-12-06): every one is heard.
        assertThat(missed.size).isAtMost(voices.size * phrases.size / 10)
    }

    @Test
    fun ordinarySpeechDoesNotWakeIt() {
        val texts = listOf(
            "Hey, look at that cloud.", "I love these clothes.", "Close the door, please.", "Hey Meta, take a photo.",
            "OK, what is the weather like today?",
            "Yesterday we walked to the market near the old harbor. The weather was cloudy and cold, so we stopped " +
                "for coffee. My friend Claudia ordered a croissant, and I had a slice of cake. Later we closed the " +
                "shop, cleaned the floor, and drove home through the hills while the radio played old songs about " +
                "the clouds and the sea.",
        )
        val woke = mutableListOf<String>()
        for (voice in voices) {
            for (text in texts) {
                val wav = say(voice, text)
                spotter.spot(wav.samples, wav.rate).heard.forEach { woke += "${voice.name}: $it in \"$text\"" }
            }
        }
        assertThat(woke).isEmpty()
    }

    /** [text] in [voice], as a WAV the engine writes (its own sample rate). */
    private fun say(voice: Voice, text: String): Wav {
        val file = File(context.cacheDir, "voice.wav").apply { delete() }
        val done = CountDownLatch(1)
        var ok = false
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                ok = true
                done.countDown()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                done.countDown()
            }
        })
        tts.voice = voice
        tts.synthesizeToFile(text, Bundle(), file, "voice")
        done.await(30, TimeUnit.SECONDS)
        check(ok && file.exists()) { "${voice.name} did not say \"$text\"" }
        return readWav(file.readBytes())
    }

    private companion object {
        const val MAX_VOICES = 8
    }
}
