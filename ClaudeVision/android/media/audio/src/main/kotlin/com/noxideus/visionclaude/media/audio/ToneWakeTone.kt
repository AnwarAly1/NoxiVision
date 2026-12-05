package com.noxideus.visionclaude.media.audio

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.noxideus.visionclaude.core.model.WakeTone
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A short double beep on the media stream after "Hey Claude", so it plays where replies play:
 * in the glasses when they are the media output.
 */
@Singleton
class ToneWakeTone @Inject constructor() : WakeTone {
    private val main = Handler(Looper.getMainLooper())

    override fun play() {
        val tone = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, VOLUME)
        } catch (e: RuntimeException) {
            Log.w(TAG, "no wake tone", e)
            return
        }
        tone.startTone(ToneGenerator.TONE_PROP_ACK, DURATION_MS)
        main.postDelayed(tone::release, DURATION_MS + RELEASE_MARGIN_MS)
    }

    private companion object {
        const val TAG = "VisionClaude"
        const val VOLUME = 70
        const val DURATION_MS = 200
        const val RELEASE_MARGIN_MS = 300L
    }
}
