package com.noxideus.noxivision.media.audio

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.PhoneVoices
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * The phone's own voice on a real phone, with the app's assets and native libraries (ARCHITECTURE.md
 * §6.4): the model loads, reads the app's tokens and makes speech in each voice. Nothing is played.
 */
@RunWith(AndroidJUnit4::class)
class KokoroVoiceTest {

    private val voice = KokoroVoice(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test
    fun speaksAReplyInEachVoice() = runBlocking {
        val reply = "Good evening, sir. Those are two laptops and George's cameras, at £12.50."
        for (id in PhoneVoices.all.map { it.id }) {
            val start = SystemClock.elapsedRealtime()
            val samples = voice.render(reply, id)
            Log.d("NoxiVision", "Kokoro test: $id in ${SystemClock.elapsedRealtime() - start} ms")
            assertThat(samples).isNotNull()
            val seconds = samples!!.size / 24_000f
            // About a dozen words a second at most, three at least.
            assertThat(seconds).isIn(com.google.common.collect.Range.closed(3f, 9f))
            assertThat(samples.maxOf { abs(it) }).isGreaterThan(0.05f)
        }
    }

    @Test
    fun leavesOtherLanguagesToTheSystemVoice() = runBlocking {
        assertThat(voice.render("Bien sûr, monsieur. C'est une table en bois.", PhoneVoices.DEFAULT_ID)).isNull()
        assertThat(voice.render("نعم سيدي", PhoneVoices.DEFAULT_ID)).isNull()
    }
}
