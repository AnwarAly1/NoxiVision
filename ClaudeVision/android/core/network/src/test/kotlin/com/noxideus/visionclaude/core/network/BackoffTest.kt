package com.noxideus.visionclaude.core.network

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.random.Random

class BackoffTest {

    @Test
    fun `without jitter the delays double up to the 30 s cap`() {
        val backoff = Backoff(jitter = 0.0)
        val delays = (1..8).map { backoff.delayFor(it) }
        assertThat(delays).containsExactly(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L).inOrder()
    }

    @Test
    fun `very large attempt numbers do not overflow`() {
        val backoff = Backoff(jitter = 0.0)
        assertThat(backoff.delayFor(1_000)).isEqualTo(30_000L)
        assertThat(backoff.delayFor(Int.MAX_VALUE)).isEqualTo(30_000L)
    }

    @Test
    fun `jitter stays within plus or minus 20 percent and under the cap`() {
        val backoff = Backoff(random = Random(42))
        repeat(2_000) {
            val first = backoff.delayFor(1)
            assertThat(first).isAtLeast(800L)
            assertThat(first).isAtMost(1_200L)
            val fourth = backoff.delayFor(4)
            assertThat(fourth).isAtLeast(6_400L)
            assertThat(fourth).isAtMost(9_600L)
            val capped = backoff.delayFor(10)
            assertThat(capped).isAtLeast(24_000L)
            assertThat(capped).isAtMost(30_000L)
        }
    }

    @Test
    fun `jitter actually varies the delay`() {
        val backoff = Backoff(random = Random(7))
        val samples = (1..50).map { backoff.delayFor(3) }.toSet()
        assertThat(samples.size).isGreaterThan(10)
    }

    @Test
    fun `attempt numbers start at 1`() {
        assertThrows(IllegalArgumentException::class.java) { Backoff().delayFor(0) }
    }
}
