// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun headingsAndParagraphsAreSplitAndWrapped() {
        val blocks = MarkdownParser.parse("# Title\n\nHello\nworld")
        assertEquals(listOf(MdBlock.Heading(1, "Title"), MdBlock.Paragraph("Hello world")), blocks)
    }

    @Test
    fun headingLevelIsTheNumberOfHashes() {
        assertEquals(listOf(MdBlock.Heading(3, "Deep")), MarkdownParser.parse("### Deep"))
    }

    @Test
    fun listsKeepTheirNestingAndNumbers() {
        val blocks = MarkdownParser.parse("- one\n  - two\n1. first\n2) second")
        assertEquals(
            listOf(
                MdBlock.Bullet("one", 0),
                MdBlock.Bullet("two", 1),
                MdBlock.Numbered(1, "first"),
                MdBlock.Numbered(2, "second")
            ),
            blocks
        )
    }

    @Test
    fun fencedCodeIsKeptLineByLine() {
        val blocks = MarkdownParser.parse("```\nval x = 1\n```\nafter")
        assertEquals(listOf(MdBlock.Code(listOf("val x = 1")), MdBlock.Paragraph("after")), blocks)
    }

    @Test
    fun rulesAndQuotesAreRecognised() {
        assertEquals(listOf(MdBlock.Rule, MdBlock.Quote("hi there")), MarkdownParser.parse("---\n> hi there"))
    }

    @Test
    fun windowsLineEndingsGiveTheSameResult() {
        assertEquals(listOf(MdBlock.Paragraph("a b")), MarkdownParser.parse("a\r\nb"))
    }
}
