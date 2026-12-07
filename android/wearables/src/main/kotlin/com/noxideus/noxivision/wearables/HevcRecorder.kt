package com.noxideus.noxivision.wearables

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.FileDescriptor
import java.nio.ByteBuffer

/**
 * Writes the glasses' HEVC stream into an MP4 as it comes, without decoding it again (the
 * assistant's record_video, ARCHITECTURE.md §6.8). The file starts at the next keyframe, once the
 * three parameter sets were seen; they go into the track's `csd-0`, and the access units without
 * them into the samples. Video only: DAT's in-stream audio would need a new stream.
 *
 * Called on the stream thread ([write]) and from the assistant ([finish]).
 */
internal class HevcRecorder(
    private val file: FileDescriptor,
    /** The decoded size when known, else the one the frames report. */
    private val size: () -> Pair<Int, Int>?,
) {
    private val parameterSets = HevcParameterSets()
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var firstPtsUs = 0L
    private var lastPtsUs = -1L
    private var finished = false

    @Synchronized
    fun write(data: ByteArray, ptsUs: Long, width: Int, height: Int) {
        if (finished) return
        val nals = Hevc.nalUnits(data)
        parameterSets.offer(data, nals)
        if (!Hevc.hasPicture(nals)) return
        val keyFrame = Hevc.isKeyFrame(nals)
        var muxer = muxer
        if (muxer == null) {
            if (!keyFrame) return
            val csd = parameterSets.csd() ?: return
            val (w, h) = size() ?: (width to height)
            muxer = try {
                val started = MediaMuxer(file, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_HEVC, w, h)
                format.setByteBuffer("csd-0", ByteBuffer.wrap(csd))
                track = started.addTrack(format)
                started.start()
                started
            } catch (e: Exception) {
                Log.w(TAG, "recording did not start", e)
                finished = true
                return
            }
            this.muxer = muxer
            firstPtsUs = ptsUs
            Log.d(TAG, "recording: from a keyframe, ${w}x$h")
        }
        // Timestamps only go forward in an MP4 track.
        val pts = (ptsUs - firstPtsUs).coerceAtLeast(lastPtsUs + 1)
        val sample = pictureOnly(data, nals)
        val info = MediaCodec.BufferInfo().apply {
            set(0, sample.size, pts, if (keyFrame) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
        }
        try {
            muxer.writeSampleData(track, ByteBuffer.wrap(sample), info)
            lastPtsUs = pts
        } catch (e: Exception) {
            Log.w(TAG, "recording: a frame was not written", e)
        }
    }

    /** Closes the file; the length written in ms, 0 when not one frame was. */
    @Synchronized
    fun finish(): Long {
        if (finished && muxer == null) return 0
        finished = true
        val muxer = muxer ?: return 0
        this.muxer = null
        return try {
            muxer.stop()
            (lastPtsUs / 1000).coerceAtLeast(1)
        } catch (e: Exception) {
            Log.w(TAG, "recording did not close", e)
            0
        } finally {
            muxer.release()
        }
    }

    /** The access unit without its parameter sets (they are in `csd-0`), with 4-byte start codes. */
    private fun pictureOnly(data: ByteArray, nals: List<Hevc.Nal>): ByteArray {
        val out = ByteArrayOutputStream(data.size)
        for (nal in nals) {
            if (nal.type == Hevc.NAL_VPS || nal.type == Hevc.NAL_SPS || nal.type == Hevc.NAL_PPS) continue
            out.write(START_CODE)
            out.write(data, nal.start, nal.end - nal.start)
        }
        return out.toByteArray()
    }

    private companion object {
        const val TAG = "NoxiVision"
        val START_CODE = byteArrayOf(0, 0, 0, 1)
    }
}
