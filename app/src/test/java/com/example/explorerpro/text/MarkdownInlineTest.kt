// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

import org.junit.Assert.assertEquals
import org.junit.Test

class MarkdownInlineTest {

    @Test
    fun boldItalicCodeAndLinksAreSeparated() {
        val parts = MarkdownInline.parse("a **b** *c* `d` [e](http://x)")
        assertEquals(
            listOf(
                MdInline.Text("a "), MdInline.Bold("b"), MdInline.Text(" "), MdInline.Italic("c"),
                MdInline.Text(" "), MdInline.Code("d"), MdInline.Text(" "), MdInline.Link("e", "http://x")
            ),
            parts
        )
    }

    @Test
    fun underscoresInsideWordsAreNotItalic() {
        assertEquals(listOf(MdInline.Text("snake_case_name")), MarkdownInline.parse("snake_case_name"))
    }

    @Test
    fun unclosedMarkersStayAsText() {
        assertEquals(listOf(MdInline.Text("a *b")), MarkdownInline.parse("a *b"))
    }
}
