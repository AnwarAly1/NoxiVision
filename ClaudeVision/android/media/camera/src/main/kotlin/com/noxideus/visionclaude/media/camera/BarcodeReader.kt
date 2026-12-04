package com.noxideus.visionclaude.media.camera

import android.graphics.Bitmap
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.noxideus.visionclaude.core.model.CodeType
import com.noxideus.visionclaude.core.model.DetectedCode
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * ML Kit barcode scanning with the bundled model, so it works offline (PARITY D1): the
 * iOS formats, plus UPC-A, which iOS reads as EAN-13. Blocks; runs on the frame thread.
 */
internal class BarcodeReader {

    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                Barcode.FORMAT_QR_CODE,
                Barcode.FORMAT_EAN_13,
                Barcode.FORMAT_EAN_8,
                Barcode.FORMAT_UPC_A,
                Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128,
                Barcode.FORMAT_CODE_39,
                Barcode.FORMAT_PDF417,
                Barcode.FORMAT_AZTEC,
                Barcode.FORMAT_DATA_MATRIX,
            )
            .build(),
    )

    /** The first readable code in [bitmap], as iOS takes the first one; null if none. */
    fun read(bitmap: Bitmap, rotationDegrees: Int): DetectedCode? {
        val barcodes = try {
            Tasks.await(scanner.process(InputImage.fromBitmap(bitmap, rotationDegrees)), TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: ExecutionException) {
            Log.w(TAG, "barcode scan failed", e)
            return null
        } catch (_: TimeoutException) {
            return null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return null
        }
        return barcodes.firstNotNullOfOrNull { barcode ->
            val type = codeType(barcode.format) ?: return@firstNotNullOfOrNull null
            // Binary payloads have no text value: nothing to show or send.
            barcode.rawValue?.takeIf(String::isNotEmpty)?.let { DetectedCode(type, it) }
        }
    }

    companion object {
        private const val TAG = "VisionClaude"
        private const val TIMEOUT_MS = 2_000L

        fun codeType(format: Int): CodeType? = when (format) {
            Barcode.FORMAT_QR_CODE -> CodeType.QR
            Barcode.FORMAT_EAN_13 -> CodeType.EAN_13
            Barcode.FORMAT_EAN_8 -> CodeType.EAN_8
            Barcode.FORMAT_UPC_A -> CodeType.UPC_A
            Barcode.FORMAT_UPC_E -> CodeType.UPC_E
            Barcode.FORMAT_CODE_128 -> CodeType.CODE_128
            Barcode.FORMAT_CODE_39 -> CodeType.CODE_39
            Barcode.FORMAT_PDF417 -> CodeType.PDF417
            Barcode.FORMAT_AZTEC -> CodeType.AZTEC
            Barcode.FORMAT_DATA_MATRIX -> CodeType.DATA_MATRIX
            else -> null
        }
    }
}
