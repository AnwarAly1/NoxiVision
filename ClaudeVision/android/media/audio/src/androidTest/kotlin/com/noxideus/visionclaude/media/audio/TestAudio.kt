package com.noxideus.visionclaude.media.audio

import com.k2fsa.sherpa.onnx.KeywordSpotter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Mono 16-bit PCM from a WAV file, at its own sample rate. */
internal class Wav(val rate: Int, val samples: FloatArray)

internal fun readWav(bytes: ByteArray): Wav {
    val wav = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    var rate = 0
    // RIFF chunks after the 12-byte header; the samples are in "data".
    var at = 12
    while (at + 8 <= bytes.size) {
        val id = String(bytes, at, 4, Charsets.US_ASCII)
        val size = wav.getInt(at + 4)
        if (id == "fmt ") {
            check(wav.getShort(at + 8 + 2).toInt() == 1) { "not mono" }
            rate = wav.getInt(at + 8 + 4)
        }
        if (id == "data") {
            // A writer that streams the file may leave the size open; read what is there.
            val count = minOf(size, bytes.size - at - 8) / 2
            return Wav(rate, FloatArray(count) { wav.getShort(at + 8 + it * 2) / 32_768f })
        }
        at += 8 + size + (size and 1)
    }
    error("no data chunk")
}

/** What the spotter hears, and how many decodes it took. */
internal class Spotted(val heard: List<String>, val decodes: Int)

/**
 * Feeds [samples] then 2 s of silence in 100 ms batches, as the app does. sherpa-onnx resamples
 * audio that is not at 16 kHz.
 */
internal fun KeywordSpotter.spot(samples: FloatArray, rate: Int = MicFeed.SAMPLE_RATE, keywords: String = ""): Spotted {
    val stream = createStream(keywords)
    val heard = mutableListOf<String>()
    var decodes = 0
    val all = samples + FloatArray(2 * rate)
    var start = 0
    while (start < all.size) {
        val end = minOf(start + rate / 10, all.size)
        stream.acceptWaveform(all.copyOfRange(start, end), rate)
        start = end
        while (isReady(stream)) {
            decode(stream)
            decodes++
            val keyword = getResult(stream).keyword
            if (keyword.isNotEmpty()) {
                heard += keyword
                reset(stream)
            }
        }
    }
    stream.release()
    return Spotted(heard, decodes)
}
