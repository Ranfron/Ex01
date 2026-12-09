// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.text

/** One block of a Markdown document, as the renderer shows it. */
sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Bullet(val text: String, val depth: Int) : MdBlock
    data class Numbered(val number: Int, val text: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Code(val lines: List<String>) : MdBlock
    data object Rule : MdBlock
}

/** The pieces of one line of text: plain, bold, italic, code, and links. */
sealed interface MdInline {
    data class Text(val text: String) : MdInline
    data class Bold(val text: String) : MdInline
    data class Italic(val text: String) : MdInline
    data class Code(val text: String) : MdInline
    data class Link(val label: String, val url: String) : MdInline
}

/**
 * Turns Markdown source into blocks. It covers the subset people use in notes and READMEs: headings,
 * paragraphs, bullet and numbered lists (nested by two spaces), quotes, fenced code blocks, and rules.
 * Plain Kotlin with no Android code, so the unit tests run on the JVM.
 */
object MarkdownParser {

    private val headingRe = Regex("^(#{1,6})\\s+(.*)$")
    private val ruleRe = Regex("^(-{3,}|\\*{3,}|_{3,})$")
    private val bulletRe = Regex("^(\\s*)[-*+]\\s+(.*)$")
    private val numberedRe = Regex("^\\s*(\\d+)[.)]\\s+(.*)$")

    fun parse(source: String): List<MdBlock> {
        val lines = source.replace("\r\n", "\n").split("\n")
        val blocks = mutableListOf<MdBlock>()
        val paragraph = StringBuilder()

        fun flush() {
            if (paragraph.isNotEmpty()) {
                blocks.add(MdBlock.Paragraph(paragraph.toString().trim()))
                paragraph.clear()
            }
        }

        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            when {
                trimmed.startsWith("```") -> {
                    flush()
                    val code = mutableListOf<String>()
                    i++
                    while (i < lines.size && !lines[i].trim().startsWith("```")) {
                        code.add(lines[i])
                        i++
                    }
                    blocks.add(MdBlock.Code(code))
                }
                trimmed.isEmpty() -> flush()
                ruleRe.matches(trimmed) -> {
                    flush()
                    blocks.add(MdBlock.Rule)
                }
                else -> {
                    val heading = headingRe.find(trimmed)
                    val bullet = bulletRe.find(line)
                    val numbered = numberedRe.find(line)
                    when {
                        heading != null -> {
                            flush()
                            blocks.add(MdBlock.Heading(heading.groupValues[1].length, heading.groupValues[2].trim()))
                        }
                        trimmed.startsWith(">") -> {
                            flush()
                            blocks.add(MdBlock.Quote(trimmed.removePrefix(">").trim()))
                        }
                        bullet != null -> {
                            flush()
                            blocks.add(MdBlock.Bullet(bullet.groupValues[2].trim(), bullet.groupValues[1].length / 2))
                        }
                        numbered != null -> {
                            flush()
                            val number = numbered.groupValues[1].toIntOrNull() ?: 1
                            blocks.add(MdBlock.Numbered(number, numbered.groupValues[2].trim()))
                        }
                        else -> {
                            if (paragraph.isNotEmpty()) paragraph.append(' ')
                            paragraph.append(trimmed)
                        }
                    }
                }
            }
            i++
        }
        flush()
        return blocks
    }
}

/** Splits one line of text into inline pieces. Unclosed markers stay as plain text. */
object MarkdownInline {

    private val tokenRe = Regex(
        "`([^`]+)`" +
            "|\\*\\*(.+?)\\*\\*" +
            "|__(.+?)__" +
            "|(?<![\\w*])\\*([^*\\s](?:[^*]*[^*\\s])?)\\*(?![\\w*])" +
            "|(?<!\\w)_([^_\\s](?:[^_]*[^_\\s])?)_(?!\\w)" +
            "|\\[([^\\]]+)\\]\\(([^)\\s]+)\\)"
    )

    fun parse(text: String): List<MdInline> {
        val out = mutableListOf<MdInline>()
        var last = 0
        for (m in tokenRe.findAll(text)) {
            if (m.range.first > last) out.add(MdInline.Text(text.substring(last, m.range.first)))
            val g = m.groupValues
            when {
                m.groups[1] != null -> out.add(MdInline.Code(g[1]))
                m.groups[2] != null -> out.add(MdInline.Bold(g[2]))
                m.groups[3] != null -> out.add(MdInline.Bold(g[3]))
                m.groups[4] != null -> out.add(MdInline.Italic(g[4]))
                m.groups[5] != null -> out.add(MdInline.Italic(g[5]))
                else -> out.add(MdInline.Link(g[6], g[7]))
            }
            last = m.range.last + 1
        }
        if (last < text.length) out.add(MdInline.Text(text.substring(last)))
        return out
    }
}
