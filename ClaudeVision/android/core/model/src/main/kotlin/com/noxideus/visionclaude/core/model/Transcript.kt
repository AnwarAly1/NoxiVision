package com.noxideus.visionclaude.core.model

/** Wall-clock time, injectable for tests. */
fun interface Clock {
    fun nowMs(): Long
}

enum class Role { USER, ASSISTANT }

/** One bubble in the transcript (PARITY B7). */
data class TranscriptEntry(
    /**
     * User entries: the client message id (`android-…`). Assistant entries: the
     * server reply id (`vc…`). The two roles never match each other's ids.
     */
    val id: String,
    val role: Role,
    val text: String,
    val timestampMs: Long,
    /** A user message the transport could not send. */
    val notSent: Boolean = false,
    /** A user message sent with a camera frame. */
    val withImage: Boolean = false,
    /** Gateway replies: the tools Claude called for this answer, shown as badges (PARITY B8). */
    val toolNames: List<String> = emptyList(),
)

data class ReplyUpsert(val entries: List<TranscriptEntry>, val isEdit: Boolean)

/**
 * Applies a server reply (PARITY B4, PROTOCOL.md §1.2 rule 2): a known assistant
 * id replaces that entry's text in place, keeping its position and time; any
 * other id appends a new assistant entry. User entries are never edited, even
 * if Claude passes a user message id to `edit_message`.
 */
fun List<TranscriptEntry>.upsertReply(
    id: String,
    text: String,
    nowMs: Long,
    toolNames: List<String> = emptyList(),
): ReplyUpsert {
    val index = indexOfFirst { it.role == Role.ASSISTANT && it.id == id }
    if (index < 0) return ReplyUpsert(this + TranscriptEntry(id, Role.ASSISTANT, text, nowMs, toolNames = toolNames), isEdit = false)
    val updated = toMutableList().apply { this[index] = this[index].copy(text = text) }
    return ReplyUpsert(updated, isEdit = true)
}
