package com.noxideus.visionclaude.wearables

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HevcTest {

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    /** A NAL unit of [type] with a two-byte header and [payload]. */
    private fun nal(type: Int, vararg payload: Int) = bytes(type shl 1, 0x01, *payload)

    private val startCode4 = bytes(0, 0, 0, 1)
    private val startCode3 = bytes(0, 0, 1)

    private val vps = nal(Hevc.NAL_VPS, 0x0C)
    private val sps = nal(Hevc.NAL_SPS, 0x01, 0x60)
    private val pps = nal(Hevc.NAL_PPS, 0xC1)
    private val idr = nal(19, 0xAF, 0x80)
    private val trail = nal(1, 0xD0)

    @Test
    fun `splits an access unit at 4- and 3-byte start codes`() {
        val au = startCode4 + vps + startCode4 + sps + startCode3 + pps + startCode4 + idr
        val nals = Hevc.nalUnits(au)
        assertThat(nals.map { it.type }).containsExactly(32, 33, 34, 19).inOrder()
        assertThat(au.copyOfRange(nals[1].start, nals[1].end)).isEqualTo(sps)
        assertThat(au.copyOfRange(nals[3].start, nals[3].end)).isEqualTo(idr)
    }

    @Test
    fun `a doubled start code yields no empty NAL unit`() {
        val au = startCode4 + startCode4 + vps + startCode4 + trail
        assertThat(Hevc.nalUnits(au).map { it.type }).containsExactly(32, 1).inOrder()
    }

    @Test
    fun `keyframes and picture data are recognized`() {
        val config = Hevc.nalUnits(startCode4 + vps + startCode4 + sps + startCode4 + pps)
        assertThat(Hevc.hasPicture(config)).isFalse()
        assertThat(Hevc.isKeyFrame(config)).isFalse()

        val key = Hevc.nalUnits(startCode4 + vps + startCode4 + idr)
        assertThat(Hevc.hasPicture(key)).isTrue()
        assertThat(Hevc.isKeyFrame(key)).isTrue()

        val delta = Hevc.nalUnits(startCode4 + trail)
        assertThat(Hevc.hasPicture(delta)).isTrue()
        assertThat(Hevc.isKeyFrame(delta)).isFalse()
    }

    @Test
    fun `csd-0 is VPS, SPS and PPS with start codes once all three were seen`() {
        val sets = HevcParameterSets()
        val first = startCode4 + vps + startCode4 + sps
        sets.offer(first, Hevc.nalUnits(first))
        assertThat(sets.csd()).isNull()

        val second = startCode4 + pps + startCode4 + idr
        sets.offer(second, Hevc.nalUnits(second))
        assertThat(sets.csd()).isEqualTo(startCode4 + vps + startCode4 + sps + startCode4 + pps)

        val newSps = nal(Hevc.NAL_SPS, 0x02)
        val third = startCode4 + newSps
        sets.offer(third, Hevc.nalUnits(third))
        assertThat(sets.csd()).isEqualTo(startCode4 + vps + startCode4 + newSps + startCode4 + pps)

        sets.clear()
        assertThat(sets.csd()).isNull()
    }
}
