package com.noxideus.visionclaude.media.camera

import com.google.common.truth.Truth.assertThat
import com.google.mlkit.vision.barcode.common.Barcode
import com.noxideus.visionclaude.core.model.CodeType
import org.junit.Test

class BarcodeReaderTest {

    @Test
    fun `each scanned format has its type, and every type is scanned`() {
        val formats = mapOf(
            Barcode.FORMAT_QR_CODE to CodeType.QR,
            Barcode.FORMAT_EAN_13 to CodeType.EAN_13,
            Barcode.FORMAT_EAN_8 to CodeType.EAN_8,
            Barcode.FORMAT_UPC_A to CodeType.UPC_A,
            Barcode.FORMAT_UPC_E to CodeType.UPC_E,
            Barcode.FORMAT_CODE_128 to CodeType.CODE_128,
            Barcode.FORMAT_CODE_39 to CodeType.CODE_39,
            Barcode.FORMAT_PDF417 to CodeType.PDF417,
            Barcode.FORMAT_AZTEC to CodeType.AZTEC,
            Barcode.FORMAT_DATA_MATRIX to CodeType.DATA_MATRIX,
        )
        formats.forEach { (format, type) -> assertThat(BarcodeReader.codeType(format)).isEqualTo(type) }
        assertThat(formats.values.toSet()).isEqualTo(CodeType.entries.toSet())
    }

    @Test
    fun `formats iOS does not read have no type`() {
        listOf(Barcode.FORMAT_CODE_93, Barcode.FORMAT_CODABAR, Barcode.FORMAT_ITF, Barcode.FORMAT_UNKNOWN).forEach {
            assertThat(BarcodeReader.codeType(it)).isNull()
        }
    }
}
