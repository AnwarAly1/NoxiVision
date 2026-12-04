package com.noxideus.visionclaude.media.camera

/**
 * Lets one frame through per interval (iOS CameraManager: `now - lastCaptureTime >=
 * frameInterval`). The first frame after [reset] always passes.
 */
internal class FrameThrottle {
    private var lastMs: Long? = null

    fun shouldCapture(nowMs: Long, intervalMs: Long): Boolean {
        val last = lastMs
        if (last != null && nowMs - last < intervalMs) return false
        lastMs = nowMs
        return true
    }

    fun reset() {
        lastMs = null
    }
}
