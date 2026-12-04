package com.noxideus.visionclaude.wearables

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import java.io.ByteArrayOutputStream

/** A decoded glasses frame in NV21 (Y plane, then interleaved V and U at half resolution). */
internal class Nv21Frame(val width: Int, val height: Int, val data: ByteArray)

/** Decoded frames → NV21 → JPEG or ARGB pixels (ARCHITECTURE.md §7.3). */
internal object Yuv {

    fun nv21Size(width: Int, height: Int): Int = width * height * 3 / 2

    /** The frame size an [image] gives: its crop, rounded down to even sizes for 4:2:0. */
    fun frameSize(image: Image): Pair<Int, Int> = image.cropRect.let { (it.width() and 1.inv()) to (it.height() and 1.inv()) }

    /**
     * Copies a `YUV_420_888` [image] (its crop rectangle) into [out] as NV21. [out] holds at least
     * [nv21Size] bytes; [rowU] and [rowV] hold one chroma row of the image's planes.
     */
    fun copyToNv21(image: Image, out: ByteArray, rowU: ByteArray, rowV: ByteArray) {
        val (width, height) = frameSize(image)
        val crop = image.cropRect
        val (yPlane, uPlane, vPlane) = image.planes
        var pos = 0

        val yBuffer = yPlane.buffer
        for (row in 0 until height) {
            val base = (crop.top + row) * yPlane.rowStride + crop.left * yPlane.pixelStride
            if (yPlane.pixelStride == 1) {
                yBuffer.position(base)
                yBuffer.get(out, pos, width)
                pos += width
            } else {
                for (col in 0 until width) out[pos++] = yBuffer.get(base + col * yPlane.pixelStride)
            }
        }

        val chromaWidth = width / 2
        val uBuffer = uPlane.buffer
        val vBuffer = vPlane.buffer
        val uLength = (chromaWidth - 1) * uPlane.pixelStride + 1
        val vLength = (chromaWidth - 1) * vPlane.pixelStride + 1
        for (row in 0 until height / 2) {
            val chromaRow = crop.top / 2 + row
            uBuffer.position(chromaRow * uPlane.rowStride + crop.left / 2 * uPlane.pixelStride)
            uBuffer.get(rowU, 0, uLength)
            vBuffer.position(chromaRow * vPlane.rowStride + crop.left / 2 * vPlane.pixelStride)
            vBuffer.get(rowV, 0, vLength)
            for (col in 0 until chromaWidth) {
                out[pos++] = rowV[col * vPlane.pixelStride]
                out[pos++] = rowU[col * uPlane.pixelStride]
            }
        }
    }

    /** Bytes one chroma row of [image] can span, for [copyToNv21]'s row buffers. */
    fun chromaRowBytes(image: Image): Int = image.planes.drop(1).maxOf { it.rowStride }

    fun jpeg(frame: Nv21Frame, quality: Int): ByteArray = ByteArrayOutputStream(INITIAL_JPEG_BYTES).use { out ->
        YuvImage(frame.data, ImageFormat.NV21, frame.width, frame.height, null)
            .compressToJpeg(Rect(0, 0, frame.width, frame.height), quality, out)
        out.toByteArray()
    }

    /** NV21 (BT.601 video range) → opaque ARGB pixels, for the preview. */
    fun nv21ToArgb(nv21: ByteArray, width: Int, height: Int, out: IntArray) {
        val frameSize = width * height
        for (j in 0 until height) {
            var uv = frameSize + (j shr 1) * width
            var u = 0
            var v = 0
            var p = j * width
            for (i in 0 until width) {
                val y = ((nv21[p].toInt() and 0xFF) - 16).coerceAtLeast(0) * 1192
                if (i and 1 == 0) {
                    v = (nv21[uv++].toInt() and 0xFF) - 128
                    u = (nv21[uv++].toInt() and 0xFF) - 128
                }
                val r = (y + 1634 * v).coerceIn(0, MAX)
                val g = (y - 833 * v - 400 * u).coerceIn(0, MAX)
                val b = (y + 2066 * u).coerceIn(0, MAX)
                out[p++] = OPAQUE or ((r shl 6) and 0xFF0000) or ((g shr 2) and 0xFF00) or ((b shr 10) and 0xFF)
            }
        }
    }

    private const val MAX = 262_143
    private const val OPAQUE = -0x1000000
    private const val INITIAL_JPEG_BYTES = 128 * 1024
}
