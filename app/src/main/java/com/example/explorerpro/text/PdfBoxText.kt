// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import kotlin.math.abs

/**
 * Reads the text of a PDF page, with the place of every character, using PDFBox for Android (Apache 2.0). Android's own PDF
 * renderer only draws pages; this is what makes selecting, copying and searching work on every version of Android.
 */
object PdfBoxText {

    private var ready = false

    fun init(context: Context) {
        if (!ready) {
            PDFBoxResourceLoader.init(context.applicationContext)
            ready = true
        }
    }

    /** Opens the file. Pages are parsed from a temporary file, not from memory, so a big PDF does not fill the heap. */
    fun open(file: File): PDDocument = PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())

    /** The text of page [index] (0 is the first). The page size is the size it is shown at, turned if the page is turned. */
    fun extract(doc: PDDocument, index: Int): PageText {
        val page = doc.getPage(index)
        val box = page.cropBox
        val turned = page.rotation % 180 != 0
        val collector = Collector()
        collector.sortByPosition = true
        collector.startPage = index + 1
        collector.endPage = index + 1
        collector.getText(doc)
        return PageText(if (turned) box.height else box.width, if (turned) box.width else box.height, collector.glyphs)
    }

    /** PDFBox calls [writeString] once for every word of the page, in reading order, with the position of each letter. */
    private class Collector : PDFTextStripper() {
        val glyphs = ArrayList<Glyph>()
        private var word = 0
        private var line = 0
        private var lastBaseline = Float.NaN

        override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
            val first = textPositions.firstOrNull() ?: return
            // a new line when the letters are clearly lower (or higher) than those of the word before
            if (!lastBaseline.isNaN() && abs(first.yDirAdj - lastBaseline) > 0.5f * first.heightDir) line++
            lastBaseline = first.yDirAdj
            for (p in textPositions) {
                val letters = p.unicode ?: continue
                glyphs.add(Glyph(letters, p.xDirAdj, p.yDirAdj - p.heightDir, p.widthDirAdj, p.heightDir, word, line))
            }
            word++
        }
    }
}
