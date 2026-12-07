package com.noxideus.noxivision.core.model

import com.google.common.truth.Truth.assertThat
import com.noxideus.noxivision.core.model.HeyMetaCalls.Companion.INTENT_WAIT_MS
import com.noxideus.noxivision.core.model.HeyMetaCalls.Companion.SAME_CALL_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test

/** One "Hey Meta" reaches the app as Meta AI's intent and as the line's invocation: one call. */
@OptIn(ExperimentalCoroutinesApi::class)
class HeyMetaCallsTest {

    private var calls = 0

    private fun TestScope.merger() = HeyMetaCalls(backgroundScope, { testScheduler.currentTime }) { calls++ }

    @Test
    fun `an invocation calls at once, and its intent after it is the same call`() = runTest {
        val merger = merger()
        merger.onInvocation()
        assertThat(calls).isEqualTo(1)
        merger.onIntent()
        advanceTimeBy(INTENT_WAIT_MS + 1)
        assertThat(calls).isEqualTo(1)
    }

    @Test
    fun `an intent waits for its invocation, which calls`() = runTest {
        val merger = merger()
        merger.onIntent()
        advanceTimeBy(INTENT_WAIT_MS / 2)
        assertThat(calls).isEqualTo(0)
        merger.onInvocation()
        assertThat(calls).isEqualTo(1)
        advanceTimeBy(INTENT_WAIT_MS)
        assertThat(calls).isEqualTo(1)
    }

    @Test
    fun `an intent without an invocation calls after the wait`() = runTest {
        val merger = merger()
        merger.onIntent()
        merger.onIntent()
        advanceTimeBy(INTENT_WAIT_MS + 1)
        assertThat(calls).isEqualTo(1)
        // Its invocation, late (the line was opening), is the same call.
        merger.onInvocation()
        assertThat(calls).isEqualTo(1)
    }

    @Test
    fun `a later Hey Meta is a new call`() = runTest {
        val merger = merger()
        merger.onInvocation()
        advanceTimeBy(SAME_CALL_MS + 1)
        merger.onInvocation()
        assertThat(calls).isEqualTo(2)
    }
}
