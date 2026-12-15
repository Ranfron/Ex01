package com.example.explorerpro.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class TextDiffTest {

    /** The length of the longest common subsequence, by the slow textbook method. The fewest changes is n + m - 2 * LCS. */
    private fun lcs(a: List<String>, b: List<String>): Int {
        val t = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in 1..a.size) for (j in 1..b.size) {
            t[i][j] = if (a[i - 1] == b[j - 1]) t[i - 1][j - 1] + 1 else maxOf(t[i - 1][j], t[i][j - 1])
        }
        return t[a.size][b.size]
    }

    @Test
    fun randomTextsGiveTheFewestPossibleChangesAndRebuildBothSides() {
        val rnd = Random(11)
        repeat(400) { case ->
            val alphabet = 2 + rnd.nextInt(6)
            val a = List(rnd.nextInt(45)) { "l" + rnd.nextInt(alphabet) }
            val b = if (rnd.nextBoolean()) {
                val m = a.toMutableList()
                repeat(rnd.nextInt(6)) {
                    if (m.isNotEmpty() && rnd.nextBoolean()) m.removeAt(rnd.nextInt(m.size)) else m.add(rnd.nextInt(m.size + 1), "n" + rnd.nextInt(9))
                }
                m
            } else {
                List(rnd.nextInt(45)) { "l" + rnd.nextInt(alphabet) }
            }
            val r = TextDiff.diff(a, b)
            assertEquals("case $case: the old text", a, r.lines.filter { it.kind != TextDiff.Kind.ADDED }.map { it.text })
            assertEquals("case $case: the new text", b, r.lines.filter { it.kind != TextDiff.Kind.REMOVED }.map { it.text })
            val common = lcs(a, b)
            assertEquals("case $case: removed", a.size - common, r.removed)
            assertEquals("case $case: added", b.size - common, r.added)
            // line numbers: every old / new line has its own number, counting up from 1, and the text agrees with its source
            var oldNo = 0
            var newNo = 0
            for (l in r.lines) {
                if (l.oldNo != 0) {
                    assertEquals(++oldNo, l.oldNo)
                    assertEquals(a[l.oldNo - 1], l.text)
                }
                if (l.newNo != 0) {
                    assertEquals(++newNo, l.newNo)
                    assertEquals(b[l.newNo - 1], l.text)
                }
            }
        }
    }

    @Test
    fun aBigFileWithAFewEditsIsFast() {
        val big = List(200_000) { "line number $it" }
        val edited = big.toMutableList()
        edited.removeAt(50_000)
        edited.add(120_000, "NEW")
        edited[190_000] = "CHANGED"
        val started = System.currentTimeMillis()
        val r = TextDiff.diff(big, edited)
        assertEquals(2, r.removed)
        assertEquals(2, r.added)
        assertFalse(r.tooDifferent)
        assertTrue("took ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 5000)
    }

    @Test
    fun twoTextsWithNothingInCommonAreReportedAsTooDifferentButStayComplete() {
        val a = List(5000) { "a$it" }
        val b = List(5000) { "b$it" }
        val r = TextDiff.diff(a, b)
        assertTrue(r.tooDifferent)
        assertEquals(5000, r.removed)
        assertEquals(5000, r.added)
    }

    @Test
    fun identicalTextsAreIdentical() {
        assertTrue(TextDiff.diff(listOf("a", "b"), listOf("a", "b")).identical)
        assertTrue(TextDiff.diff(emptyList(), emptyList()).identical)
        assertFalse(TextDiff.diff(listOf("a"), emptyList()).identical)
    }

    @Test
    fun linesAreSplitTheSameWayWhateverTheLineEnding() {
        assertEquals(listOf("a", "b"), TextDiff.lines("a\r\nb\n"))
        assertEquals(listOf("a", "b"), TextDiff.lines("a\rb"))
        assertEquals(listOf("a", "", "b"), TextDiff.lines("a\n\nb"))
        assertEquals(listOf("x"), TextDiff.lines("x"))
        assertTrue(TextDiff.lines("").isEmpty())
    }

    @Test
    fun theCompactViewKeepsOnlyTheContextAroundChanges() {
        val a = List(20) { "s$it" }
        val b = a.toMutableList().also { it[10] = "X" }
        val rows = TextDiff.compact(TextDiff.diff(a, b).lines, 2)
        // 2 lines before, the removed and the added line, 2 after: 6 lines; the other 8 + 7 are folded into two "N unchanged lines"
        assertEquals(2, rows.count { it.line == null })
        assertEquals(6, rows.count { it.line != null })
        assertEquals(8 + 7, rows.filter { it.line == null }.sumOf { it.skipped })
    }
}
