package com.noxideus.visionclaude.core.network

import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Exponential reconnect delay: 1, 2, 4, 8, 16, then 30 s, each with ±[jitter]
 * (PARITY A4). Jitter is applied before the cap, so no delay exceeds [maxMs].
 */
class Backoff(
    private val baseMs: Long = 1_000,
    private val maxMs: Long = 30_000,
    private val jitter: Double = 0.2,
    private val random: Random = Random.Default,
) {
    init {
        require(baseMs > 0 && maxMs >= baseMs) { "invalid backoff bounds" }
        require(jitter in 0.0..1.0) { "jitter must be within 0..1" }
    }

    /** Delay before retry number [attempt] (1 = first retry). */
    fun delayFor(attempt: Int): Long {
        require(attempt >= 1) { "attempt starts at 1" }
        val shift = (attempt - 1).coerceAtMost(MAX_SHIFT)
        val exponential = (baseMs shl shift).coerceAtMost(maxMs)
        val factor = 1.0 + jitter * (random.nextDouble() * 2.0 - 1.0)
        return (exponential * factor).roundToLong().coerceIn(1, maxMs)
    }

    private companion object {
        /** 2^20 × base already exceeds any sane cap; avoids Long overflow. */
        const val MAX_SHIFT = 20
    }
}
