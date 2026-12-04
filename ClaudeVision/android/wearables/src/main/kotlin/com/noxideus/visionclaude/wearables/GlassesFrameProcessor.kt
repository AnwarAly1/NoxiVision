package com.noxideus.visionclaude.wearables

import android.graphics.Bitmap
import android.media.Image
import android.os.SystemClock
import android.util.Log
import androidx.core.graphics.createBitmap
import com.noxideus.visionclaude.core.model.FrameConfig
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** A preview picture; a new [seq] means new pixels (the bitmaps are reused). */
class GlassesPreviewFrame internal constructor(val bitmap: Bitmap, val seq: Long)

/**
 * Decoded frames → the latest JPEG every `frameIntervalMs` at the JPEG quality, and preview
 * pictures at up to the stream's rate while a preview is shown (PARITY H7).
 *
 * The decoder thread only copies each image to NV21 and hands it over; a worker thread does the
 * rest and always takes the newest frame, so a slow phone drops frames instead of falling behind.
 */
internal class GlassesFrameProcessor(
    private val config: () -> FrameConfig,
    private val previewWanted: () -> Boolean,
    private val onJpeg: (ByteArray) -> Unit,
    private val onPreview: (GlassesPreviewFrame) -> Unit,
) {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "vc-glasses-frames") }
    private val next = AtomicReference<Nv21Frame?>(null)
    private val draining = AtomicBoolean(false)

    @Volatile
    private var closed = false

    // NV21 buffers: at most BUFFERS exist, so a busy worker makes the decoder drop frames.
    private val freeBuffers = ArrayBlockingQueue<ByteArray>(BUFFERS)
    private val buffers = AtomicInteger(0)

    // Decoder thread only.
    private var rowU = ByteArray(0)
    private var rowV = ByteArray(0)

    // Worker thread only.
    private var lastJpegAtMs: Long? = null
    private val bitmaps = arrayOfNulls<Bitmap>(PREVIEW_BITMAPS)
    private var nextBitmap = 0
    private var pixels = IntArray(0)
    private var seq = 0L

    /** Decoder thread: [image] is only valid during the call. */
    fun onImage(image: Image) {
        if (closed) return
        val (width, height) = Yuv.frameSize(image)
        if (width <= 0 || height <= 0) return
        val buffer = takeBuffer(Yuv.nv21Size(width, height)) ?: return
        val rowBytes = Yuv.chromaRowBytes(image)
        if (rowU.size < rowBytes) {
            rowU = ByteArray(rowBytes)
            rowV = ByteArray(rowBytes)
        }
        try {
            Yuv.copyToNv21(image, buffer, rowU, rowV)
        } catch (e: RuntimeException) {
            // IllegalStateException (image closed) or IndexOutOfBounds (unexpected layout).
            Log.w(TAG, "glasses frame not copied", e)
            freeBuffers.offer(buffer)
            return
        }
        next.getAndSet(Nv21Frame(width, height, buffer))?.let { freeBuffers.offer(it.data) }
        if (draining.compareAndSet(false, true)) worker.execute(::drain)
    }

    fun shutdown() {
        closed = true
        next.set(null)
        worker.shutdown()
    }

    private fun takeBuffer(size: Int): ByteArray? {
        while (true) {
            val free = freeBuffers.poll() ?: break
            if (free.size == size) return free
            // The frame size changed: this buffer is dropped.
            buffers.decrementAndGet()
        }
        if (buffers.incrementAndGet() > BUFFERS) {
            buffers.decrementAndGet()
            return null
        }
        return ByteArray(size)
    }

    private fun drain() {
        while (true) {
            val frame = next.getAndSet(null)
            if (frame == null) {
                draining.set(false)
                // A frame that came in after the check above would otherwise wait for the next one.
                if (next.get() != null && draining.compareAndSet(false, true)) continue
                return
            }
            try {
                if (!closed) process(frame)
            } catch (e: RuntimeException) {
                Log.w(TAG, "glasses frame not processed", e)
            } finally {
                freeBuffers.offer(frame.data)
            }
        }
    }

    private fun process(frame: Nv21Frame) {
        val now = SystemClock.elapsedRealtime()
        val current = config()
        val last = lastJpegAtMs
        if (last == null || now - last >= current.frameIntervalMs) {
            lastJpegAtMs = now
            onJpeg(Yuv.jpeg(frame, current.jpegQuality))
        }
        if (previewWanted()) onPreview(preview(frame))
    }

    private fun preview(frame: Nv21Frame): GlassesPreviewFrame {
        val count = frame.width * frame.height
        if (pixels.size != count) pixels = IntArray(count)
        Yuv.nv21ToArgb(frame.data, frame.width, frame.height, pixels)
        // Several bitmaps in turn, so the one on screen is not overwritten while it is drawn.
        val reusable = bitmaps[nextBitmap]?.takeIf { it.width == frame.width && it.height == frame.height }
        val bitmap = reusable ?: createBitmap(frame.width, frame.height).also { bitmaps[nextBitmap] = it }
        nextBitmap = (nextBitmap + 1) % PREVIEW_BITMAPS
        bitmap.setPixels(pixels, 0, frame.width, 0, 0, frame.width, frame.height)
        return GlassesPreviewFrame(bitmap, ++seq)
    }

    private companion object {
        const val TAG = "VisionClaude"
        const val BUFFERS = 3
        const val PREVIEW_BITMAPS = 3
    }
}
