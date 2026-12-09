// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

/**
 * Undo and redo for the text editor. Every change is stored as "at [Edit.start], [Edit.removed] was replaced by
 * [Edit.added]". Typing a word, or pressing backspace a few times, is kept as ONE step, the way people expect.
 * The history is limited in size: the oldest steps are dropped first.
 */
class EditHistory(private val maxChars: Long = 2_000_000L) {

    class Edit(var start: Int, var removed: String, var added: String) {
        val chars: Int get() = removed.length + added.length
    }

    private val undoStack = ArrayDeque<Edit>()
    private val redoStack = ArrayDeque<Edit>()
    private var undoChars = 0L

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        undoChars = 0L
    }

    /** A change that was just made by the user (not by [undo] or [redo]). */
    fun record(start: Int, removed: String, added: String) {
        if (removed.isEmpty() && added.isEmpty()) return
        redoStack.clear() // a new change ends the "redo" branch

        val last = undoStack.lastOrNull()
        if (last != null) {
            val before = last.chars
            if (merge(last, start, removed, added)) {
                undoChars += last.chars - before
                trim()
                return
            }
        }
        val edit = Edit(start, removed, added)
        undoStack.addLast(edit)
        undoChars += edit.chars
        trim()
    }

    private fun merge(last: Edit, start: Int, removed: String, added: String): Boolean {
        val typing = last.removed.isEmpty() && removed.isEmpty()
        if (typing && start == last.start + last.added.length &&
            last.added.length < RUN && !added.contains('\n') && !last.added.contains('\n')
        ) {
            last.added += added // typing goes on right after the previous letters
            return true
        }
        val deleting = last.added.isEmpty() && added.isEmpty()
        if (deleting && last.removed.length < RUN) {
            if (start + removed.length == last.start) { // backspace: one more character before the previous ones
                last.start = start
                last.removed = removed + last.removed
                return true
            }
            if (start == last.start) { // "delete" key: one more character after
                last.removed += removed
                return true
            }
        }
        return false
    }

    private fun trim() {
        while (undoChars > maxChars && undoStack.size > 1) {
            undoChars -= undoStack.removeFirst().chars
        }
    }

    /** The step to take back: put [Edit.removed] where [Edit.added] is now. Null when there is nothing to undo. */
    fun undo(): Edit? {
        val e = undoStack.removeLastOrNull() ?: return null
        undoChars -= e.chars
        redoStack.addLast(e)
        return e
    }

    /** The step to do again: put [Edit.added] where [Edit.removed] is now. Null when there is nothing to redo. */
    fun redo(): Edit? {
        val e = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(e)
        undoChars += e.chars
        return e
    }

    private companion object {
        const val RUN = 40 // a typing or deleting run longer than this starts a new step
    }
}
