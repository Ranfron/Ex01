package com.example.explorerpro.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class EditHistoryTest {

    /** A text and its history, used the way the editor uses them. */
    private class Buf(var text: String = "") {
        val history = EditHistory()

        fun edit(start: Int, removeLen: Int, insert: String) {
            val removed = text.substring(start, start + removeLen)
            text = text.substring(0, start) + insert + text.substring(start + removeLen)
            history.record(start, removed, insert)
        }

        fun type(s: String) {
            for (ch in s) edit(text.length, 0, ch.toString())
        }

        fun undo() {
            val e = history.undo() ?: return
            text = text.substring(0, e.start) + e.removed + text.substring(e.start + e.added.length)
        }

        fun redo() {
            val e = history.redo() ?: return
            text = text.substring(0, e.start) + e.added + text.substring(e.start + e.removed.length)
        }
    }

    @Test
    fun aWordTypedLetterByLetterIsOneStep() {
        val b = Buf()
        b.type("hello")
        b.undo()
        assertEquals("", b.text)
        assertFalse(b.history.canUndo)
        assertTrue(b.history.canRedo)
        b.redo()
        assertEquals("hello", b.text)
    }

    @Test
    fun aNewLineStartsANewStep() {
        val b = Buf()
        b.type("hello world")
        b.edit(0, 0, "\n")
        b.undo()
        assertEquals("hello world", b.text)
    }

    @Test
    fun backspaceAndDeleteKeyRunsAreOneStepEach() {
        val back = Buf("abcdef")
        back.edit(5, 1, ""); back.edit(4, 1, ""); back.edit(3, 1, "")
        assertEquals("abc", back.text)
        back.undo()
        assertEquals("abcdef", back.text)
        val forward = Buf("abcdef")
        forward.edit(1, 1, ""); forward.edit(1, 1, ""); forward.edit(1, 1, "")
        assertEquals("aef", forward.text)
        forward.undo()
        assertEquals("abcdef", forward.text)
    }

    @Test
    fun aReplacementIsOneStepWithBothParts() {
        val b = Buf("one two three")
        b.edit(4, 3, "2")
        b.undo()
        assertEquals("one two three", b.text)
        b.redo()
        assertEquals("one 2 three", b.text)
    }

    @Test
    fun aNewChangeEndsTheRedoBranch() {
        val b = Buf("x")
        b.edit(1, 0, "y")
        b.undo()
        assertTrue(b.history.canRedo)
        b.edit(1, 0, "z")
        assertFalse(b.history.canRedo)
        assertEquals("xz", b.text)
    }

    @Test
    fun aVeryLongRunIsSeveralStepsAndUndoReachesTheStart() {
        val b = Buf()
        b.type("a".repeat(100))
        var steps = 0
        while (b.history.canUndo) {
            b.undo()
            steps++
        }
        assertTrue(steps >= 2)
        assertEquals("", b.text)
    }

    @Test
    fun theHistoryDropsTheOldestStepsWhenItGetsTooBig() {
        val history = EditHistory(maxChars = 100)
        repeat(50) { history.record(it * 1000, "", "0123456789") }
        var n = 0
        while (history.undo() != null) n++
        assertTrue(n in 1..49)
    }

    @Test
    fun manyRandomEditsAreUndoneAndRedoneExactly() {
        val rnd = Random(42)
        val original = "The quick brown fox jumps over the lazy dog."
        val b = Buf(original)
        repeat(300) {
            val len = b.text.length
            val start = rnd.nextInt(len + 1)
            val rem = if (len - start == 0) 0 else rnd.nextInt(minOf(5, len - start) + 1)
            val ins = if (rnd.nextBoolean()) "" else "xyz".substring(0, rnd.nextInt(4))
            if (rem != 0 || ins.isNotEmpty()) b.edit(start, rem, ins)
        }
        val last = b.text
        var undone = 0
        while (b.history.canUndo) { b.undo(); undone++ }
        assertEquals(original, b.text)
        var redone = 0
        while (b.history.canRedo) { b.redo(); redone++ }
        assertEquals(last, b.text)
        assertEquals(undone, redone)
    }
}
