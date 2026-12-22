// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

/** The order of the file list: natural numbers, folders first, stable ties, and a comparator that never contradicts itself. */
class SortingTest {

    private fun sign(x: Int): Int = if (x < 0) -1 else if (x > 0) 1 else 0

    private fun file(name: String, size: Long = 0L, modified: Long = 0L) =
        Entry(File("/t/$name"), false, size, modified, FileKinds.of(name, false))

    private fun dir(name: String, modified: Long = 0L) = Entry(File("/t/$name"), true, 0L, modified, Kind.FOLDER)

    private fun names(list: List<Entry>): List<String> = list.map { it.name }

    @Test
    fun numbersSortByValueNotByLetter() {
        val sorted = listOf("file10.txt", "file2.txt", "file1.txt").sortedWith { a, b -> naturalCompare(a, b) }
        assertEquals(listOf("file1.txt", "file2.txt", "file10.txt"), sorted)
    }

    @Test
    fun leadingZerosDoNotCount() {
        assertEquals(0, naturalCompare("a007", "a7"))
        assertTrue(naturalCompare("a01b", "a1c") < 0) // the numbers tie, the next letter decides
        assertTrue(naturalCompare("a09", "a10") < 0)
    }

    @Test
    fun letterCaseDoesNotCount() {
        assertEquals(0, naturalCompare("Photo", "photo"))
        assertTrue(naturalCompare("B", "a") > 0)
    }

    @Test
    fun aNameThatIsThePrefixOfAnotherComesFirst() {
        assertTrue(naturalCompare("img", "img1") < 0)
        assertTrue(naturalCompare("img1", "img") > 0)
        assertEquals(0, naturalCompare("", ""))
        assertTrue(naturalCompare("", "a") < 0)
    }

    @Test
    fun hindiDigitsCountByTheirValue() {
        assertEquals(0, naturalCompare("a१", "a1"))
        assertTrue(naturalCompare("फोटो २", "फोटो १०") < 0)
        assertTrue(naturalCompare("फोटो १०", "फोटो ११") < 0)
    }

    @Test
    fun digitsOfEveryScriptSortAmongTheDigits() {
        // "1" and "१" are the same number, so neither may sort differently from the other against a third name
        assertEquals(sign(naturalCompare("z", "1")), sign(naturalCompare("z", "१")))
        assertEquals(sign(naturalCompare("a", "०")), sign(naturalCompare("a", "0०")))
        assertTrue(naturalCompare("१", "a") < 0)
    }

    @Test
    fun theOrderNeverContradictsItselfWhenScriptsAreMixed() {
        val alphabet = "aAz_. 0129०१٠١".toCharArray()
        val rnd = Random(20261220L)
        val names = List(400) {
            val len = rnd.nextInt(7)
            String(CharArray(len) { alphabet[rnd.nextInt(alphabet.size)] })
        }
        // a contradicting comparator makes the sort throw ("Comparison method violates its general contract")
        val sorted = names.sortedWith { a, b -> naturalCompare(a, b) }
        for (i in 0 until sorted.size - 1) assertTrue(naturalCompare(sorted[i], sorted[i + 1]) <= 0)
        // transitivity on a sample
        val sample = names.take(40)
        for (x in sample) for (y in sample) for (z in sample) {
            if (naturalCompare(x, y) <= 0 && naturalCompare(y, z) <= 0) assertTrue(naturalCompare(x, z) <= 0)
        }
    }

    @Test
    fun foldersComeFirstWhateverTheOrder() {
        val list = listOf(file("b.txt"), dir("zeta"), file("a.txt"), dir("alpha"))
        assertEquals(listOf("alpha", "zeta", "a.txt", "b.txt"), names(sortEntries(list, SortBy.NAME, false)))
        assertEquals(listOf("zeta", "alpha", "b.txt", "a.txt"), names(sortEntries(list, SortBy.NAME, true)))
    }

    @Test
    fun sortBySizeAndDate() {
        val list = listOf(file("big", size = 30L, modified = 1L), file("small", size = 10L, modified = 3L), file("mid", size = 20L, modified = 2L))
        assertEquals(listOf("small", "mid", "big"), names(sortEntries(list, SortBy.SIZE, false)))
        assertEquals(listOf("big", "mid", "small"), names(sortEntries(list, SortBy.SIZE, true)))
        assertEquals(listOf("big", "mid", "small"), names(sortEntries(list, SortBy.DATE, false)))
        assertEquals(listOf("small", "mid", "big"), names(sortEntries(list, SortBy.DATE, true)))
    }

    @Test
    fun sortByTypePutsNoExtensionFirstThenByExtensionThenByName() {
        val list = listOf(file("b.zip"), file("c.txt"), file("noext"), file("a.TXT"))
        assertEquals(listOf("noext", "a.TXT", "c.txt", "b.zip"), names(sortEntries(list, SortBy.TYPE, false)))
    }

    @Test
    fun entriesThatCompareEqualKeepTheirOrder() {
        val list = listOf(file("b.txt"), file("A.txt"), file("a.txt"))
        assertEquals(listOf("A.txt", "a.txt", "b.txt"), names(sortEntries(list, SortBy.NAME, false)))
    }

    @Test
    fun equalSizesAndDatesGoByNameWhateverTheDirection() {
        val same = listOf(file("z", size = 5L, modified = 9L), file("y", size = 5L, modified = 9L), file("x", size = 5L, modified = 9L))
        for (desc in listOf(false, true)) {
            assertEquals(listOf("x", "y", "z"), names(sortEntries(same, SortBy.SIZE, desc)))
            assertEquals(listOf("x", "y", "z"), names(sortEntries(same, SortBy.DATE, desc)))
        }
        // a folder has no size until it is measured: folders must not come in the order the disk gave them
        val dirs = listOf(dir("c"), dir("a"), dir("b"))
        assertEquals(listOf("a", "b", "c"), names(sortEntries(dirs, SortBy.SIZE, false)))
    }

    @Test
    fun foldersFirstCanBeSwitchedOff() {
        val list = listOf(file("b.txt"), dir("zeta"), file("a.txt"), dir("alpha"))
        assertEquals(listOf("a.txt", "alpha", "b.txt", "zeta"), names(sortEntries(list, SortBy.NAME, false, foldersFirst = false)))
        assertEquals(listOf("zeta", "b.txt", "alpha", "a.txt"), names(sortEntries(list, SortBy.NAME, true, foldersFirst = false)))
    }

    @Test
    fun emptyAndSingleListsComeBackAsNewLists() {
        val empty = emptyList<Entry>()
        assertEquals(empty, sortEntries(empty, SortBy.NAME, false))
        val one = arrayListOf(file("only"))
        val back = sortEntries(one, SortBy.NAME, false)
        assertEquals(names(one), names(back))
        one.clear() // the result must not be the caller's own list
        assertEquals(1, back.size)
    }
}
