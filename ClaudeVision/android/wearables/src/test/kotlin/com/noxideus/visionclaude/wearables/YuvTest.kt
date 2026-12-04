package com.noxideus.visionclaude.wearables

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class YuvTest {

    private fun channels(argb: Int) = Triple((argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF)

    /** NV21 for a [width]×[height] frame of one colour. */
    private fun solid(width: Int, height: Int, y: Int, u: Int, v: Int): ByteArray {
        val data = ByteArray(Yuv.nv21Size(width, height))
        for (i in 0 until width * height) data[i] = y.toByte()
        var i = width * height
        while (i < data.size) {
            data[i++] = v.toByte()
            data[i++] = u.toByte()
        }
        return data
    }

    @Test
    fun `nv21 holds a full luma plane and half-resolution chroma`() {
        assertThat(Yuv.nv21Size(540, 960)).isEqualTo(540 * 960 * 3 / 2)
    }

    @Test
    fun `video-range black and white become opaque black and white`() {
        val out = IntArray(4)
        Yuv.nv21ToArgb(solid(2, 2, y = 16, u = 128, v = 128), 2, 2, out)
        assertThat(out.toList()).containsExactly(0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt(), 0xFF000000.toInt())

        Yuv.nv21ToArgb(solid(2, 2, y = 235, u = 128, v = 128), 2, 2, out)
        out.forEach { pixel ->
            assertThat(pixel ushr 24).isEqualTo(0xFF)
            val (r, g, b) = channels(pixel)
            assertThat(listOf(r, g, b).all { it >= 250 }).isTrue()
        }
    }

    @Test
    fun `chroma is read as V then U and shared by each 2x2 block`() {
        // Left block red (BT.601: Y 81, U 90, V 240), right block blue (Y 41, U 240, V 110).
        val width = 4
        val height = 2
        val data = ByteArray(Yuv.nv21Size(width, height))
        for (row in 0 until height) {
            data[row * width] = 81.toByte(); data[row * width + 1] = 81.toByte()
            data[row * width + 2] = 41.toByte(); data[row * width + 3] = 41.toByte()
        }
        val uv = width * height
        data[uv] = 240.toByte(); data[uv + 1] = 90.toByte()
        data[uv + 2] = 110.toByte(); data[uv + 3] = 240.toByte()

        val out = IntArray(width * height)
        Yuv.nv21ToArgb(data, width, height, out)

        for (pixel in listOf(out[0], out[1], out[4], out[5])) {
            val (r, g, b) = channels(pixel)
            assertThat(r).isAtLeast(240)
            assertThat(g).isAtMost(15)
            assertThat(b).isAtMost(15)
        }
        for (pixel in listOf(out[2], out[3], out[6], out[7])) {
            val (r, g, b) = channels(pixel)
            assertThat(r).isAtMost(15)
            assertThat(g).isAtMost(15)
            assertThat(b).isAtLeast(240)
        }
    }
}
