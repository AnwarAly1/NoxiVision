package com.noxideus.noxivision.core.model

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------------------------
// "Hey Claude" (Phase 8) and "Hey Meta" (ARCHITECTURE.md §6.6). "Hey Claude" has no iOS counterpart.
// ---------------------------------------------------------------------------------------------

/** The wake phrase was heard at [heardAtMs] (`SystemClock.elapsedRealtime`). */
data class WakeWord(val heardAtMs: Long)

enum class WakeWordState {
    /** Not listening. */
    OFF,

    /** The mic is open and every chunk goes through the keyword spotter. */
    LISTENING,

    /** The model did not load (for good), or the mic did not open ([WakeWordListener.start] tries it again). */
    FAILED,
}

/**
 * Listens for "Hey Claude" on the phone's mic, on the phone: no audio leaves it until the phrase
 * is heard. It shares one recording with speech recognition, so what is said right after the
 * phrase reaches the recognizer ([SpeechToText.start]'s `audioSinceMs`).
 */
interface WakeWordListener {
    val state: StateFlow<WakeWordState>

    /** Each time the phrase is heard while [state] is [WakeWordState.LISTENING]. */
    val wakes: Flow<WakeWord>

    /** Opens the mic if needed and listens. Needs the microphone permission. */
    fun start()

    /** Stops listening; the mic closes unless speech recognition is using it. */
    fun stop()
}

/**
 * The short sounds of a "Hey Claude" conversation, as Meta's glasses give for "Hey Meta": they play
 * where replies play, so in the glasses when they are the media output.
 */
enum class Earcon {
    /** The mic just opened: say the question. */
    LISTENING,

    /** The question was heard and goes to Claude. */
    HEARD,

    /** The mic closed without a question (nothing said, or only the phrase). */
    CLOSED,
}

fun interface Earcons {
    fun play(earcon: Earcon)
}

/**
 * "Hey Meta, start Noxi Vision", said to the glasses (Meta's voice invocations, ARCHITECTURE.md §6.6).
 * Meta AI hears it, not the phone: the phone's mic stays closed until the call, then listens for
 * the question.
 */
interface HeyMeta {
    /** The glasses can call the app now: Meta AI's line to it is open. */
    val ready: StateFlow<Boolean>

    /** Each call, once. Meta AI was answered already. */
    val calls: Flow<Unit>

    /** Settings: keep the line open while the glasses are registered and connected, or close it. */
    fun setEnabled(on: Boolean)

    /** No glasses SDK (tests, previews). */
    object None : HeyMeta {
        override val ready: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
        override val calls: Flow<Unit> = emptyFlow()
        override fun setEnabled(on: Boolean) = Unit
    }
}

/**
 * One "Hey Meta" reaches the app twice: Meta AI opens it ([onIntent]), and the line delivers the
 * call ([onInvocation]), whichever comes first. They make one [call]: the invocation at once (it was
 * answered), or the intent after [INTENT_WAIT_MS] when no invocation followed (the line was not open).
 * [nowMs] is a monotonic clock.
 */
class HeyMetaCalls(
    private val scope: CoroutineScope,
    private val nowMs: () -> Long,
    private val call: () -> Unit,
) {
    private var lastCallMs: Long? = null
    private var intentWait: Job? = null

    fun onIntent() {
        if (recent() || intentWait?.isActive == true) return
        intentWait = scope.launch {
            delay(INTENT_WAIT_MS)
            if (!recent()) fire()
        }
    }

    fun onInvocation() {
        intentWait?.cancel()
        if (!recent()) fire()
    }

    private fun fire() {
        lastCallMs = nowMs()
        call()
    }

    private fun recent(): Boolean = lastCallMs?.let { nowMs() - it < SAME_CALL_MS } == true

    companion object {
        /** An intent waits this long for its invocation (it follows at once when the line is open). */
        const val INTENT_WAIT_MS = 2_000L

        /** An intent or invocation this soon after a call belongs to it. */
        const val SAME_CALL_MS = 6_000L
    }
}
