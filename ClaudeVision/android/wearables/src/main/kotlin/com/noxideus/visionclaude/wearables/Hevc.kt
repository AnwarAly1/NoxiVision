package com.noxideus.visionclaude.wearables

/**
 * HEVC Annex B parsing for the glasses' compressed stream (ARCHITECTURE.md §7.3). Meta's
 * CameraAccess sample shows the shapes to expect: parameter sets (VPS, SPS, PPS) come once at
 * the start from the mock and with every keyframe from real glasses, the SDK's
 * `isCodecConfig` flag is not reliable, and the VPS can follow a doubled start code.
 */
internal object Hevc {
    const val NAL_VPS = 32
    const val NAL_SPS = 33
    const val NAL_PPS = 34

    /** Intra random access points (BLA, IDR, CRA): a decoder can start at any of them. */
    private val IRAP = 16..21

    /** Types 0–31 carry picture data. */
    private const val FIRST_NON_VCL = 32

    /** One NAL unit: its payload is `data[start, end)`, after the start code. */
    data class Nal(val type: Int, val start: Int, val end: Int)

    fun nalUnits(data: ByteArray): List<Nal> {
        val payloadStarts = ArrayList<Int>()
        val codeStarts = ArrayList<Int>()
        var i = 0
        while (i + 2 < data.size) {
            if (data[i] == ZERO && data[i + 1] == ZERO && data[i + 2] == ONE) {
                codeStarts += if (i > 0 && data[i - 1] == ZERO) i - 1 else i
                payloadStarts += i + 3
                i += 3
            } else {
                i++
            }
        }
        val nals = ArrayList<Nal>(payloadStarts.size)
        for (k in payloadStarts.indices) {
            val start = payloadStarts[k]
            val end = if (k + 1 < codeStarts.size) codeStarts[k + 1] else data.size
            // A start code right after another one (the doubled VPS start code) is no NAL unit.
            if (start >= end) continue
            nals += Nal(type = (data[start].toInt() shr 1) and 0x3F, start = start, end = end)
        }
        return nals
    }

    fun isKeyFrame(nals: List<Nal>): Boolean = nals.any { it.type in IRAP }

    /** No picture data: parameter sets, SEI or delimiters only. */
    fun hasPicture(nals: List<Nal>): Boolean = nals.any { it.type < FIRST_NON_VCL }

    private const val ZERO: Byte = 0
    private const val ONE: Byte = 1
}

/** The latest VPS, SPS and PPS seen, for the decoder's `csd-0`. Decoder thread only. */
internal class HevcParameterSets {
    private val sets = HashMap<Int, ByteArray>()

    fun offer(data: ByteArray, nals: List<Hevc.Nal>) {
        for (nal in nals) {
            if (nal.type == Hevc.NAL_VPS || nal.type == Hevc.NAL_SPS || nal.type == Hevc.NAL_PPS) {
                sets[nal.type] = START_CODE + data.copyOfRange(nal.start, nal.end)
            }
        }
    }

    /** VPS + SPS + PPS with start codes, or null until all three were seen. */
    fun csd(): ByteArray? {
        val vps = sets[Hevc.NAL_VPS] ?: return null
        val sps = sets[Hevc.NAL_SPS] ?: return null
        val pps = sets[Hevc.NAL_PPS] ?: return null
        return vps + sps + pps
    }

    fun clear() = sets.clear()

    private companion object {
        val START_CODE = byteArrayOf(0, 0, 0, 1)
    }
}
