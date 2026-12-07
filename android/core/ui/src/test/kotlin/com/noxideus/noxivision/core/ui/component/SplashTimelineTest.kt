package com.noxideus.noxivision.core.ui.component

import com.google.common.collect.Range
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SplashTimelineTest {

    @Test
    fun `nothing but the ground shows before the animation begins`() {
        val f = splashFrame(-1)
        assertThat(f).isEqualTo(SplashFrame.Before)
        assertThat(f.glowAlpha).isEqualTo(0f)
        assertThat(f.traceEnd).isEqualTo(0f)
        assertThat(f.statusAlpha).isEqualTo(0f)
        assertThat(f.fullAlpha).isEqualTo(0f)
    }

    @Test
    fun `the glow is lit from the start and grows, as a browser plays the design`() {
        val start = splashFrame(0)
        assertThat(start.glowAlpha).isEqualTo(1f)
        assertThat(start.glowScale).isWithin(1e-4f).of(0.55f)
        assertThat(splashFrame(1_400).glowScale).isWithin(1e-4f).of(1f)
        // Then it breathes between 1 and 0.7 every 3.6 s.
        assertThat(splashFrame(1_400 + 1_800).glowAlpha).isWithin(1e-3f).of(0.7f)
        assertThat(splashFrame(1_400 + 3_600).glowAlpha).isWithin(1e-3f).of(1f)
    }

    @Test
    fun `the stroke traces the whole ∞, then fades`() {
        assertThat(splashFrame(150).traceEnd).isEqualTo(0f)
        assertThat(splashFrame(700).traceEnd).isIn(Range.open(0f, 1f))
        assertThat(splashFrame(1_250).traceEnd).isWithin(1e-4f).of(1f)
        assertThat(splashFrame(1_299).traceAlpha).isEqualTo(1f)
        assertThat(splashFrame(1_700).traceAlpha).isWithin(1e-4f).of(0f)
    }

    @Test
    fun `the comet is a short stretch at the trace's head`() {
        val before = splashFrame(150)
        assertThat(before.cometEnd - before.cometStart).isEqualTo(0f)
        val mid = splashFrame(700)
        assertThat(mid.cometEnd - mid.cometStart).isWithin(1e-4f).of(0.05f)
        assertThat(mid.cometEnd).isWithin(0.02f).of(mid.traceEnd)
        assertThat(splashFrame(1_500).cometAlpha).isWithin(1e-4f).of(0f)
    }

    @Test
    fun `the ∞ springs past full size and settles, sharp and at its own brightness`() {
        val scales = (1_100L..1_750L step 10).map { splashFrame(it).infScale }
        assertThat(scales.max()).isGreaterThan(1f)
        val settled = splashFrame(1_750)
        assertThat(settled.infScale).isWithin(1e-4f).of(1f)
        assertThat(settled.infBlur).isEqualTo(0f)
        assertThat(settled.infBrightness).isWithin(1e-4f).of(1f)
        (1_100L..1_750L step 10).forEach {
            val f = splashFrame(it)
            assertThat(f.infAlpha).isAtMost(1f)
            assertThat(f.infBlur).isAtLeast(0f)
        }
    }

    @Test
    fun `the mascot drops in from above and lands in place`() {
        assertThat(splashFrame(1_499).mascotAlpha).isEqualTo(0f)
        assertThat(splashFrame(1_500).mascotShift).isWithin(1e-4f).of(-0.45f)
        val landed = splashFrame(2_200)
        assertThat(landed.mascotAlpha).isEqualTo(1f)
        assertThat(landed.mascotShift).isWithin(1e-4f).of(0f)
        assertThat(landed.mascotScaleX).isWithin(1e-4f).of(1f)
        assertThat(landed.mascotScaleY).isWithin(1e-4f).of(1f)
    }

    @Test
    fun `the whole logo is in place before the sheen first crosses it`() {
        assertThat(splashFrame(2_549).fullAlpha).isEqualTo(0f)
        assertThat(splashFrame(2_560).fullAlpha).isWithin(1e-4f).of(1f)
        assertThat(splashFrame(2_500).sheenX).isWithin(1e-4f).of(-1.5f)
        assertThat(splashFrame(2_500 + 1_064).sheenX).isWithin(1e-3f).of(2.5f)
        assertThat(splashFrame(2_500 + 3_000).sheenX).isWithin(1e-4f).of(2.5f)
        // It comes round again.
        assertThat(splashFrame(2_500 + 3_800).sheenX).isWithin(1e-4f).of(-1.5f)
    }

    @Test
    fun `the bar is full and the status says Ready at the end`() {
        assertThat(splashFrame(700).barScale).isEqualTo(0f)
        assertThat(splashFrame(SPLASH_READY_MS).barScale).isWithin(1e-4f).of(1f)
        assertThat(splashFrame(SPLASH_READY_MS).statusAlpha).isWithin(1e-4f).of(1f)
        assertThat(splashStep(SPLASH_READY_MS)).isEqualTo(3)
    }

    @Test
    fun `the status walks through its four lines`() {
        assertThat(splashStep(-5)).isEqualTo(0)
        assertThat(splashStep(0)).isEqualTo(0)
        assertThat(splashStep(1_699)).isEqualTo(0)
        assertThat(splashStep(1_700)).isEqualTo(1)
        assertThat(splashStep(2_999)).isEqualTo(1)
        assertThat(splashStep(3_000)).isEqualTo(2)
        assertThat(splashStep(4_299)).isEqualTo(2)
        assertThat(splashStep(4_300)).isEqualTo(3)
        assertThat(splashStep(60_000)).isEqualTo(3)
    }

    @Test
    fun `the splash hands over after Ready has shown a moment`() {
        assertThat(SPLASH_END_MS).isEqualTo(SPLASH_START_MS + SPLASH_READY_MS + SPLASH_HOLD_MS)
        assertThat(SPLASH_END_MS).isLessThan(5_000L)
    }

    @Test
    fun `keyframes interpolate linearly and run on past either end`() {
        val offsets = floatArrayOf(0f, 0.5f, 1f)
        val values = floatArrayOf(0f, 10f, 0f)
        assertThat(keyframes(0.25f, offsets, values)).isWithin(1e-4f).of(5f)
        assertThat(keyframes(0.75f, offsets, values)).isWithin(1e-4f).of(5f)
        assertThat(keyframes(1.1f, offsets, values)).isWithin(1e-4f).of(-2f)
        assertThat(keyframes(-0.1f, offsets, values)).isWithin(1e-4f).of(-2f)
    }

    @Test
    fun `an effect without backwards fill has no say before it starts`() {
        val effect = Effect(delay = 100, duration = 100, backwards = false, forwards = false)
        assertThat(effect.value(50, 0f, 1f)).isNull()
        assertThat(effect.value(150, 0f, 1f)).isNotNull()
        assertThat(effect.value(250, 0f, 1f)).isNull()
    }
}
