// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.tags

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TagRulesTest {

    @Test
    fun onlyTheWritableFormatsAreEditable() {
        assertTrue(TagEditRules.isEditableFormat("MP3"))
        assertTrue(TagEditRules.isEditableFormat("flac"))
        assertFalse(TagEditRules.isEditableFormat("wav"))
        assertFalse(TagEditRules.isEditableFormat("ogg2"))
    }

    @Test
    fun onlyChangedFieldsAreWritten() {
        val original = mapOf(TagField.TITLE to "Song", TagField.ARTIST to "Band", TagField.YEAR to "")
        val edited = mapOf(TagField.TITLE to "Song", TagField.ARTIST to " New Band ", TagField.YEAR to "2020")
        assertEquals(mapOf(TagField.ARTIST to "New Band", TagField.YEAR to "2020"), SongTagIo.changes(original, edited).fields)
    }

    @Test
    fun badYearsAndNumbersAreReported() {
        val problems = SongTagIo.validate(mapOf(TagField.YEAR to "20x5", TagField.DISC to "0"))
        assertEquals(TagProblem.YEAR, problems[TagField.YEAR])
        assertEquals(TagProblem.NUMBER, problems[TagField.DISC])
    }

    @Test
    fun aTrackAboveTheTotalIsReported() {
        val problems = SongTagIo.validate(mapOf(TagField.TRACK to "5", TagField.TRACK_TOTAL to "3"))
        assertEquals(TagProblem.TRACK_ABOVE_TOTAL, problems[TagField.TRACK])
    }

    @Test
    fun aValidSetHasNoProblems() {
        assertTrue(SongTagIo.validate(mapOf(TagField.YEAR to "1999", TagField.TRACK to "2", TagField.TRACK_TOTAL to "10")).isEmpty())
    }
}

class CoverChangeTest {

    @Test
    fun aCoverChangeAloneIsAChange() {
        val none = SongTagIo.changes(emptyMap(), emptyMap(), CoverChange.Remove)
        assertFalse(none.isEmpty)
        assertTrue(SongTagIo.changes(emptyMap(), emptyMap()).isEmpty)
    }

    @Test
    fun pictureTypesAreRecognised() {
        assertEquals("image/jpeg", SongTagIo.imageMime(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertEquals("image/png", SongTagIo.imageMime(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
        assertEquals(null, SongTagIo.imageMime(byteArrayOf(1, 2, 3)))
    }
}

class MergeTagsTest {

    @Test
    fun aCommonValueStaysAndADifferentOneIsEmptied() {
        val a = SongTags(mapOf(TagField.ARTIST to "Band", TagField.ALBUM to "One"))
        val b = SongTags(mapOf(TagField.ARTIST to "Band", TagField.ALBUM to "Two"))
        val merged = SongTagIo.merge(listOf(a, b))
        assertEquals("Band", merged[TagField.ARTIST])
        assertEquals("", merged[TagField.ALBUM])
        assertTrue(SongTagIo.differs(listOf(a, b), TagField.ALBUM))
        assertFalse(SongTagIo.differs(listOf(a, b), TagField.ARTIST))
    }

    @Test
    fun onlyChangedFieldsGoToEveryFile() {
        val merged = SongTagIo.merge(listOf(SongTags(mapOf(TagField.YEAR to "1999")), SongTags(mapOf(TagField.YEAR to "2001"))))
        val changes = SongTagIo.changes(merged.fields, merged.fields + (TagField.YEAR to "2020"))
        assertEquals(mapOf(TagField.YEAR to "2020"), changes.fields)
    }
}
