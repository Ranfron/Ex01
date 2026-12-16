// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SrtParserTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val sample = "\uFEFF1\r\n00:00:01,000 --> 00:00:03,500\r\nHello <i>there</i>\r\n\r\n" +
        "2\r\n00:00:04,000 --> 00:00:06,000\r\n{\\an8}Two\r\nlines\r\n\r\n" +
        "3\r\n00:01:00,5 --> 00:01:02,000\r\nLate\r\n\r\n" +
        "nonsense block\r\n\r\n" +
        "4\r\n00:00:10,000 --> 00:00:09,000\r\nEnds before it starts\r\n"

    @Test
    fun timesAreRead() {
        assertEquals(1_000L, SrtParser.parseTime("00:00:01,000"))
        assertEquals(3_723_004L, SrtParser.parseTime("01:02:03.004"))
        assertEquals(62_500L, SrtParser.parseTime("01:02,5"))
        assertNull(SrtParser.parseTime("soon"))
    }

    @Test
    fun cuesAreReadAndTagsRemoved() {
        val cues = SrtParser.parse(sample)
        assertEquals(3, cues.size) // the nonsense block and the backwards one are skipped
        assertEquals("Hello there", cues[0].text)
        assertEquals(1_000L, cues[0].startMs)
        assertEquals(3_500L, cues[0].endMs)
        assertEquals("Two\nlines", cues[1].text)
        assertEquals(60_500L, cues[2].startMs)
    }

    @Test
    fun theRightCueIsFoundForAPosition() {
        val cues = SrtParser.parse(sample)
        assertNull(SrtParser.cueAt(cues, 500))
        assertEquals("Hello there", SrtParser.cueAt(cues, 1_000)!!.text)
        assertEquals("Hello there", SrtParser.cueAt(cues, 3_499)!!.text)
        assertNull(SrtParser.cueAt(cues, 3_500))
        assertEquals("Two\nlines", SrtParser.cueAt(cues, 5_000)!!.text)
        assertEquals("Late", SrtParser.cueAt(cues, 61_000)!!.text)
        assertNull(SrtParser.cueAt(cues, 999_999))
        assertNull(SrtParser.cueAt(emptyList(), 1_000))
    }

    @Test
    fun overlappingCuesShowTheLatestOneThatHasStarted() {
        val cues = SrtParser.parse("1\n00:00:01,000 --> 00:00:10,000\nLong\n\n2\n00:00:02,000 --> 00:00:03,000\nShort\n")
        assertEquals("Short", SrtParser.cueAt(cues, 2_500)!!.text)
        assertEquals("Long", SrtParser.cueAt(cues, 5_000)!!.text) // the short one is over: back to the long one
    }

    @Test
    fun anOldEightBitFileIsDecodedAsWindows1252() {
        val bytes = "1\n00:00:01,000 --> 00:00:02,000\ncaf\u00e9\n".toByteArray(charset("windows-1252"))
        assertEquals("caf\u00e9", SrtParser.parse(SrtParser.decode(bytes))[0].text)
    }

    @Test
    fun utf8IsKept() {
        val bytes = "1\n00:00:01,000 --> 00:00:02,000\n\u0928\u092e\u0938\u094d\u0924\u0947\n".toByteArray(Charsets.UTF_8)
        assertEquals("\u0928\u092e\u0938\u094d\u0924\u0947", SrtParser.parse(SrtParser.decode(bytes))[0].text)
    }

    @Test
    fun theSubtitleFileNextToAVideoIsFound() {
        val video = folder.newFile("Movie.MP4")
        assertNull(SrtParser.findFor(video))
        folder.newFile("other.srt")
        assertNull(SrtParser.findFor(video))
        val srt = folder.newFile("movie.SRT")
        assertEquals(srt.name, SrtParser.findFor(video)!!.name)
        assertNotNull(File(folder.root, "movie.SRT"))
    }
}
