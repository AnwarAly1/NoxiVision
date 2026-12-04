package com.noxideus.visionclaude.media.camera

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FrameThrottleTest {

    @Test
    fun `first frame passes, then one per interval`() {
        val throttle = FrameThrottle()
        assertThat(throttle.shouldCapture(nowMs = 10_000, intervalMs = 1_000)).isTrue()
        assertThat(throttle.shouldCapture(nowMs = 10_999, intervalMs = 1_000)).isFalse()
        assertThat(throttle.shouldCapture(nowMs = 11_000, intervalMs = 1_000)).isTrue()
        assertThat(throttle.shouldCapture(nowMs = 11_400, intervalMs = 1_000)).isFalse()
    }

    @Test
    fun `a shorter interval applies from the next frame`() {
        val throttle = FrameThrottle()
        throttle.shouldCapture(nowMs = 0, intervalMs = 5_000)
        assertThat(throttle.shouldCapture(nowMs = 600, intervalMs = 5_000)).isFalse()
        assertThat(throttle.shouldCapture(nowMs = 600, intervalMs = 500)).isTrue()
    }

    @Test
    fun `reset lets the next frame through at once`() {
        val throttle = FrameThrottle()
        throttle.shouldCapture(nowMs = 0, intervalMs = 1_000)
        throttle.reset()
        assertThat(throttle.shouldCapture(nowMs = 1, intervalMs = 1_000)).isTrue()
    }
}
