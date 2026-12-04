package com.noxideus.visionclaude.media.camera

import android.graphics.Bitmap
import android.graphics.Matrix
import java.io.ByteArrayOutputStream

/** Camera frame → upright JPEG (PARITY C4, C5 Δ: iOS sends frames in sensor orientation). */
internal object JpegEncoder {
    private const val INITIAL_BUFFER_BYTES = 256 * 1024

    /** Encodes [bitmap] rotated by [rotationDegrees] at [quality] percent. Recycles [bitmap]. */
    fun encode(bitmap: Bitmap, rotationDegrees: Int, quality: Int): ByteArray {
        val upright = if (rotationDegrees % 360 == 0) {
            bitmap
        } else {
            val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
        return try {
            ByteArrayOutputStream(INITIAL_BUFFER_BYTES).use { out ->
                upright.compress(Bitmap.CompressFormat.JPEG, quality, out)
                out.toByteArray()
            }
        } finally {
            if (upright !== bitmap) upright.recycle()
            bitmap.recycle()
        }
    }
}
