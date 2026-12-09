// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.QuoteSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import com.example.explorerpro.text.MarkdownInline
import com.example.explorerpro.text.MdBlock
import com.example.explorerpro.text.MdInline

/**
 * Turns parsed Markdown into styled text for a TextView. Only the look changes: links are shown
 * but never opened, images are not loaded, and nothing is run.
 */
object MarkdownRenderer {

    private const val FLAGS = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE

    fun render(blocks: List<MdBlock>, linkColor: Int): CharSequence {
        val sb = SpannableStringBuilder()
        for (block in blocks) {
            val start = sb.length
            when (block) {
                is MdBlock.Heading -> {
                    appendInline(sb, block.text, linkColor)
                    sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, FLAGS)
                    sb.setSpan(RelativeSizeSpan(headingScale(block.level)), start, sb.length, FLAGS)
                    sb.append("\n\n")
                }
                is MdBlock.Paragraph -> {
                    appendInline(sb, block.text, linkColor)
                    sb.append("\n\n")
                }
                is MdBlock.Bullet -> {
                    sb.append("    ".repeat(block.depth)).append("•  ")
                    appendInline(sb, block.text, linkColor)
                    sb.append("\n")
                }
                is MdBlock.Numbered -> {
                    sb.append("${block.number}.  ")
                    appendInline(sb, block.text, linkColor)
                    sb.append("\n")
                }
                is MdBlock.Quote -> {
                    appendInline(sb, block.text, linkColor)
                    sb.setSpan(QuoteSpan(linkColor), start, sb.length, FLAGS)
                    sb.append("\n\n")
                }
                is MdBlock.Code -> {
                    sb.append(block.lines.joinToString("\n"))
                    sb.setSpan(TypefaceSpan("monospace"), start, sb.length, FLAGS)
                    sb.setSpan(RelativeSizeSpan(0.9f), start, sb.length, FLAGS)
                    sb.append("\n\n")
                }
                MdBlock.Rule -> sb.append("──────────\n\n")
            }
        }
        return sb
    }

    private fun headingScale(level: Int): Float = when (level) {
        1 -> 1.6f
        2 -> 1.4f
        3 -> 1.2f
        else -> 1.05f
    }

    private fun appendInline(sb: SpannableStringBuilder, text: String, linkColor: Int) {
        for (part in MarkdownInline.parse(text)) {
            val start = sb.length
            when (part) {
                is MdInline.Text -> sb.append(part.text)
                is MdInline.Bold -> {
                    sb.append(part.text)
                    sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, FLAGS)
                }
                is MdInline.Italic -> {
                    sb.append(part.text)
                    sb.setSpan(StyleSpan(Typeface.ITALIC), start, sb.length, FLAGS)
                }
                is MdInline.Code -> {
                    sb.append(part.text)
                    sb.setSpan(TypefaceSpan("monospace"), start, sb.length, FLAGS)
                }
                is MdInline.Link -> {
                    sb.append(part.label)
                    sb.setSpan(UnderlineSpan(), start, sb.length, FLAGS)
                    sb.setSpan(ForegroundColorSpan(linkColor), start, sb.length, FLAGS)
                }
            }
        }
    }
}
