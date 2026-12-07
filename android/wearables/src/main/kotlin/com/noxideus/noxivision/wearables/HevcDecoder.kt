package com.noxideus.noxivision.wearables

import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import java.nio.ByteBuffer

/**
 * Decodes the glasses' HEVC stream to YUV images (ARCHITECTURE.md §7.3, option B).
 *
 * - Waits for a keyframe and the three parameter sets, then configures the codec with them as
 *   `csd-0`. One access unit (one [submit]) goes into one input buffer.
 * - Prefers a software decoder, as Meta's sample does: some hardware HEVC decoders corrupt
 *   this stream. Output goes to buffers (no surface), read as `YUV_420_888` images.
 * - When input piles up (the codec is slower than the stream), the backlog is dropped and
 *   decoding resumes at the next keyframe.
 *
 * [onImage] runs on the decoder thread; the image is closed when it returns. [onFailure] runs
 * there too, after [MAX_ERRORS] codec errors.
 */
internal class HevcDecoder(
    private val onImage: (Image) -> Unit,
    private val onFailure: () -> Unit,
) {
    private class AccessUnit(val data: ByteArray, val ptsUs: Long, val keyFrame: Boolean)

    private val thread = HandlerThread("vc-glasses-decoder", Process.THREAD_PRIORITY_VIDEO).apply { start() }
    private val handler = Handler(thread.looper)

    // Decoder thread only.
    private var codec: MediaCodec? = null
    private val parameterSets = HevcParameterSets()
    private val pending = ArrayDeque<AccessUnit>()
    private val freeInputs = ArrayDeque<Int>()
    private var waitingForKeyFrame = true
    private var errors = 0

    @Volatile
    private var released = false

    private val callback = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
            if (codec !== this@HevcDecoder.codec) return
            freeInputs.addLast(index)
            feed()
        }

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            if (codec !== this@HevcDecoder.codec) return
            try {
                if (info.size > 0) {
                    codec.getOutputImage(index)?.use { image ->
                        onImage(image)
                        errors = 0
                    }
                }
                codec.releaseOutputBuffer(index, false)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "decoded frame lost", e)
            }
        }

        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
            if (codec !== this@HevcDecoder.codec) return
            Log.w(TAG, "glasses decoder error (${e.diagnosticInfo})", e)
            // Released after the callback returns, not from inside it.
            handler.post {
                if (codec === this@HevcDecoder.codec) resetCodec()
                if (++errors >= MAX_ERRORS) onFailure()
            }
        }

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
            Log.d(TAG, "glasses video: $format")
            if (format.containsKey(MediaFormat.KEY_WIDTH) && format.containsKey(MediaFormat.KEY_HEIGHT)) {
                videoSize = format.getInteger(MediaFormat.KEY_WIDTH) to format.getInteger(MediaFormat.KEY_HEIGHT)
            }
        }
    }

    /**
     * The video's real size, once decoded: with compressed frames DAT reports the size asked for,
     * not the one sent (Meta's stream processing guide). A recording takes it from here.
     */
    @Volatile
    var videoSize: Pair<Int, Int>? = null
        private set

    /** One access unit from the stream; [width] and [height] are only a hint for the codec. */
    fun submit(data: ByteArray, ptsUs: Long, width: Int, height: Int) {
        if (released) return
        handler.post { onAccessUnit(data, ptsUs, width, height) }
    }

    fun release() {
        if (released) return
        released = true
        handler.post {
            resetCodec()
            parameterSets.clear()
        }
        thread.quitSafely()
    }

    private fun onAccessUnit(data: ByteArray, ptsUs: Long, width: Int, height: Int) {
        if (released) return
        val nals = Hevc.nalUnits(data)
        parameterSets.offer(data, nals)
        val keyFrame = Hevc.isKeyFrame(nals)
        if (codec == null) {
            if (!keyFrame) return
            val csd = parameterSets.csd() ?: return
            if (!configure(csd, width.takeIf { it > 0 } ?: DEFAULT_WIDTH, height.takeIf { it > 0 } ?: DEFAULT_HEIGHT)) return
        }
        // Parameter sets alone are already in csd-0; real glasses repeat them with each keyframe.
        if (!Hevc.hasPicture(nals)) return
        if (waitingForKeyFrame && !keyFrame) return
        waitingForKeyFrame = false
        if (pending.size >= MAX_PENDING) {
            Log.w(TAG, "glasses decoder behind: skipping to the next keyframe")
            pending.clear()
            if (!keyFrame) {
                waitingForKeyFrame = true
                return
            }
        }
        pending.addLast(AccessUnit(data, ptsUs, keyFrame))
        feed()
    }

    private fun configure(csd: ByteArray, width: Int, height: Int): Boolean {
        val created = createCodec() ?: run {
            onFailure()
            return false
        }
        return try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, width, height).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(csd))
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            }
            created.setCallback(callback, handler)
            created.configure(format, null, null, 0)
            codec = created
            created.start()
            Log.d(TAG, "glasses decoder ${created.name} started (${width}x$height)")
            true
        } catch (e: RuntimeException) {
            // IllegalArgumentException, IllegalStateException or CodecException.
            Log.w(TAG, "glasses decoder did not start", e)
            codec = null
            created.release()
            if (++errors >= MAX_ERRORS) onFailure()
            false
        }
    }

    private fun feed() {
        val codec = codec ?: return
        while (freeInputs.isNotEmpty() && pending.isNotEmpty()) {
            val index = freeInputs.removeFirst()
            val unit = pending.removeFirst()
            try {
                val buffer = codec.getInputBuffer(index)
                if (buffer == null || unit.data.size > buffer.capacity()) {
                    Log.w(TAG, "glasses frame of ${unit.data.size} bytes does not fit")
                    codec.queueInputBuffer(index, 0, 0, unit.ptsUs, 0)
                    continue
                }
                buffer.clear()
                buffer.put(unit.data)
                codec.queueInputBuffer(index, 0, unit.data.size, unit.ptsUs, if (unit.keyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "glasses frame not queued", e)
                return
            }
        }
    }

    /** Releases the codec; the next keyframe configures a new one. */
    private fun resetCodec() {
        val old = codec ?: return
        codec = null
        pending.clear()
        freeInputs.clear()
        waitingForKeyFrame = true
        try {
            old.stop()
        } catch (_: IllegalStateException) {
        }
        old.release()
    }

    private fun createCodec(): MediaCodec? {
        val mime = MediaFormat.MIMETYPE_VIDEO_HEVC
        val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
            !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
        }
        val software = decoders.firstOrNull { it.isSoftwareOnly && it.name !in BLOCKED_DECODERS }
        return try {
            if (software != null) MediaCodec.createByCodecName(software.name) else MediaCodec.createDecoderByType(mime)
        } catch (e: Exception) {
            // IOException, IllegalArgumentException: no HEVC decoder at all.
            Log.w(TAG, "no HEVC decoder", e)
            null
        }
    }

    private companion object {
        const val TAG = "NoxiVision"

        /** About 1 s at 30 fps. */
        const val MAX_PENDING = 30
        const val MAX_ERRORS = 3

        /** VideoQuality.HIGH on the glasses (portrait). The decoder reports the real size. */
        const val DEFAULT_WIDTH = 720
        const val DEFAULT_HEIGHT = 1280

        /** Hardware HEVC decoders that Meta's sample reports corrupting this stream. */
        val BLOCKED_DECODERS = setOf("OMX.Exynos.hevc.dec", "c2.mtk.hevc.decoder")
    }
}
