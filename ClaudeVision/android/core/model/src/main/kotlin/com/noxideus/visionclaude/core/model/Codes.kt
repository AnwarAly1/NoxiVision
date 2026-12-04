package com.noxideus.visionclaude.core.model

import kotlinx.coroutines.flow.Flow

/**
 * Barcode formats the phone camera reads: the 9 iOS types (CameraManager.swift:45-55,
 * PARITY D1), plus UPC-A, which iOS reports as EAN-13. [label] is the readable name used
 * in the message to Claude and on the code banner, instead of Apple's type strings
 * ("org.iso.QRCode") **Δ**.
 */
enum class CodeType(val label: String) {
    QR("QR"),
    EAN_13("EAN-13"),
    EAN_8("EAN-8"),
    UPC_A("UPC-A"),
    UPC_E("UPC-E"),
    CODE_128("Code 128"),
    CODE_39("Code 39"),
    PDF417("PDF417"),
    AZTEC("Aztec"),
    DATA_MATRIX("Data Matrix"),
}

/** A code the camera read (iOS `DetectedCode`). */
data class DetectedCode(val type: CodeType, val value: String)

/** iOS `"I scanned a \(code.type) code: \(code.value). What is this?"` (SessionViewModel.swift:155, PARITY D3). */
fun DetectedCode.scanMessage(): String = "I scanned a ${type.label} code: $value. What is this?"

/**
 * iOS ignores the same value for 3 s (PARITY D2). Here those 3 s count from the last time
 * the value was seen, so a code held in front of the camera is reported once rather than
 * every 3 s, which in QR Scanner mode would send it again after every reply **Δ**.
 */
class CodeDebouncer(private val windowMs: Long = WINDOW_MS) {
    private var lastValue: String? = null
    private var lastSeenMs = 0L

    /** True when [value], seen at [nowMs], should be reported. */
    fun accept(value: String, nowMs: Long): Boolean {
        val repeated = value == lastValue && nowMs - lastSeenMs < windowMs
        lastValue = value
        lastSeenMs = nowMs
        return !repeated
    }

    fun reset() {
        lastValue = null
    }

    companion object {
        const val WINDOW_MS = 3_000L
    }
}

/** Codes read by a frame source, already debounced (the phone camera, PARITY D1, D2). */
interface CodeReader {
    val codes: Flow<DetectedCode>
}
