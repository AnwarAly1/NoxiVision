package com.noxideus.visionclaude.feature.session

/**
 * The recognizer hears the mic from a moment before the wake word was detected (Phase 8,
 * [SessionController.WAKE_PREROLL_MS]), so the question may start with the end of the phrase: "Hey
 * Claude, what is this?", "Claude what is this", or a mishearing of "Claude". That lead is removed
 * and the rest starts with a capital, as the recognizer would have written it. Only a leading
 * "Claude"-like word (with an optional "hey" / "hi" before it) goes; any other words stay.
 */
internal fun stripWakePhrase(heard: String): String {
    val rest = heard.replaceFirst(WAKE_PHRASE, "").trim()
    if (rest.length == heard.trim().length) return rest
    return rest.replaceFirstChar { it.titlecase() }
}

/** "Claude" as recognizers write it in English and French, and in Arabic script. */
private val WAKE_PHRASE = Regex(
    """^\s*(?:(?:hey|hi|high|hay|hé|eh|ok|okay|هاي|هلا|يا)[\s,]+)?(?:claude|claud|clod|cloud|clyde|clawed|claw|clog|كلود)(?![\p{L}\p{N}])[\s,.!?;:،-]*""",
    RegexOption.IGNORE_CASE,
)
