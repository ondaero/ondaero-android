// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

/**
 * Changes just made that can still be taken back, newest last. Each may be undone for [HOLD_MS] after it was made;
 * the snackbar shows the newest, and when it goes (undone or timed out) the one before it shows for what is left of
 * its own time. Immutable: every change gives a new queue.
 */
data class UndoQueue<T>(val entries: List<Entry<T>> = emptyList(), private val nextId: Long = 1) {
    data class Entry<T>(val id: Long, val item: T, val untilMs: Long)

    /** What the snackbar shows now. */
    val current: Entry<T>? get() = entries.lastOrNull()

    /** When the next entry runs out, or null with none. */
    val nextDeadline: Long? get() = entries.minOfOrNull { it.untilMs }

    fun push(item: T, nowMs: Long, holdMs: Long = HOLD_MS): UndoQueue<T> =
        copy(entries = (expire(nowMs).entries + Entry(nextId, item, nowMs + holdMs)).takeLast(MAX), nextId = nextId + 1)

    /** Without the entries whose time is up. */
    fun expire(nowMs: Long): UndoQueue<T> = copy(entries = entries.filter { it.untilMs > nowMs })

    /** The entry taken back (null when it is gone already), and the queue without it. */
    fun undo(id: Long): Pair<T?, UndoQueue<T>> {
        val entry = entries.firstOrNull { it.id == id } ?: return null to this
        return entry.item to copy(entries = entries - entry)
    }

    /** Without an entry, as when the person dismisses it. */
    fun dismiss(id: Long): UndoQueue<T> = copy(entries = entries.filter { it.id != id })

    companion object {
        const val HOLD_MS = 5_000L
        /** No more are kept: an older change than these is final. */
        const val MAX = 5
    }
}
