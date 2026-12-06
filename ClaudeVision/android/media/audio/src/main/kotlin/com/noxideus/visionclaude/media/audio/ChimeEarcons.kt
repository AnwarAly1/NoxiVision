package com.noxideus.visionclaude.media.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.noxideus.visionclaude.core.model.Earcon
import com.noxideus.visionclaude.core.model.Earcons
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The "Hey Claude" chimes (ARCHITECTURE.md §6.6), made here as small bell tones: rising when the
 * mic opens, one soft note when the question is heard, falling when the mic closes without one.
 *
 * They play on the media stream, as replies do, so they follow the media volume and play in the
 * glasses when the glasses are the media output. Each starts with a moment of silence: a
 * Bluetooth output that was idle needs it to wake, and would otherwise clip the start of a sound
 * this short. Main thread.
 */
@Singleton
class ChimeEarcons @Inject constructor() : Earcons {
    private val main = Handler(Looper.getMainLooper())
    private val sounds = mutableMapOf<Earcon, ShortArray>()
    private var playing: AudioTrack? = null

    override fun play(earcon: Earcon) {
        val pcm = sounds.getOrPut(earcon) { render(notes(earcon)) }
        // A newer sound replaces one still playing.
        playing?.let(::finish)
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
        } catch (e: RuntimeException) {
            Log.w(TAG, "no $earcon chime", e)
            return
        }
        if (track.write(pcm, 0, pcm.size) != pcm.size) {
            Log.w(TAG, "no $earcon chime: the sound did not load")
            track.release()
            return
        }
        track.play()
        playing = track
        main.postDelayed({ finish(track) }, track, pcm.size * 1_000L / RATE + RELEASE_MARGIN_MS)
    }

    private fun finish(track: AudioTrack) {
        main.removeCallbacksAndMessages(track)
        if (playing === track) playing = null
        track.release()
    }

    /** One bell tone: [hz], starting [atMs] after the lead-in, ringing for [ms], at [level] of full scale. */
    private class Note(val hz: Double, val atMs: Int, val ms: Int, val level: Double)

    private fun notes(earcon: Earcon): List<Note> = when (earcon) {
        // C6 then G6: "I'm listening".
        Earcon.LISTENING -> listOf(Note(C6, 0, 180, 0.30), Note(G6, 100, 320, 0.30))
        // One soft E6: "got it".
        Earcon.HEARD -> listOf(Note(E6, 0, 200, 0.22))
        // G6 then C6: "I stopped listening".
        Earcon.CLOSED -> listOf(Note(G6, 0, 180, 0.24), Note(C6, 100, 320, 0.24))
    }

    private fun render(notes: List<Note>): ShortArray {
        val lead = RATE * LEAD_IN_MS / 1_000
        val length = lead + notes.maxOf { (it.atMs + it.ms) * RATE / 1_000 } + RATE * TAIL_MS / 1_000
        val mix = DoubleArray(length)
        for (note in notes) {
            val start = lead + note.atMs * RATE / 1_000
            val count = note.ms * RATE / 1_000
            val attack = RATE * ATTACK_MS / 1_000
            for (i in 0 until count) {
                val t = i.toDouble() / RATE
                // A quick rise, then a ring that fades to silence by the end of the note.
                val rise = if (i < attack) i.toDouble() / attack else 1.0
                val ring = exp(-4.0 * i / count) * (1.0 - i.toDouble() / count)
                val wave = sin(2 * PI * note.hz * t) + 0.25 * sin(4 * PI * note.hz * t) + 0.08 * sin(6 * PI * note.hz * t)
                mix[start + i] += note.level * rise * ring * wave / 1.33
            }
        }
        return ShortArray(length) { (mix[it].coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort() }
    }

    private companion object {
        const val TAG = "VisionClaude"
        const val RATE = 48_000
        const val LEAD_IN_MS = 180
        const val TAIL_MS = 40
        const val ATTACK_MS = 4
        const val RELEASE_MARGIN_MS = 300L
        const val C6 = 1_046.50
        const val E6 = 1_318.51
        const val G6 = 1_567.98
    }
}
