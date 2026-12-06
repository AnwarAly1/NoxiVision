package com.noxideus.visionclaude.core.model

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

// ---------------------------------------------------------------------------------------------
// "Hey Claude" (Phase 8, ARCHITECTURE.md §6.6). No iOS counterpart.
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
