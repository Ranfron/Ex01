// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** Subtitles in the SRT format, the plain text files that sit next to a video with the same name. */
object SrtParser {

    class Cue(val startMs: Long, val endMs: Long, val text: String)

    private const val MAX_BYTES = 2L * 1024 * 1024
    private val time = Regex("""(?:(\d+):)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")
    private val arrow = Regex("""(\S+)\s*-->\s*(\S+)""")
    private val htmlTag = Regex("""<[^>]*>""")
    private val styleTag = Regex("""\{[^}]*\}""")

    /** The SRT next to [video] (same name, any capitals), or null. */
    fun findFor(video: File): File? {
        val base = video.nameWithoutExtension
        return video.parentFile?.listFiles()?.firstOrNull {
            it.isFile && it.extension.equals("srt", ignoreCase = true) && it.nameWithoutExtension.equals(base, ignoreCase = true)
        }
    }

    /** The text of an SRT file: UTF-8 when it is valid UTF-8 (with or without a BOM), otherwise Windows-1252. */
    fun read(file: File): String {
        if (file.length() > MAX_BYTES) return ""
        return decode(file.readBytes())
    }

    fun decode(bytes: ByteArray): String {
        val strict = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            strict.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            String(bytes, Charset.forName("windows-1252"))
        }
    }

    /** Milliseconds for "00:01:02,500", "01:02.5" and similar; null when it is not a time. */
    fun parseTime(text: String): Long? {
        val m = time.matchEntire(text.trim()) ?: return null
        val h = m.groupValues[1].ifEmpty { "0" }.toLong()
        val min = m.groupValues[2].toLong()
        val sec = m.groupValues[3].toLong()
        val ms = m.groupValues[4].padEnd(3, '0').toLong() // the digits are a fraction: ",5" is half a second
        return ((h * 60 + min) * 60 + sec) * 1000 + ms
    }

    /** The cues of an SRT text, in order of start time. Blocks that cannot be read are skipped. */
    fun parse(text: String): List<Cue> {
        val clean = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val cues = ArrayList<Cue>()
        for (block in clean.split(Regex("\n{2,}"))) {
            val lines = block.split('\n')
            val at = lines.indexOfFirst { "-->" in it }
            if (at < 0) continue
            val m = arrow.find(lines[at]) ?: continue
            val start = parseTime(m.groupValues[1]) ?: continue
            val end = parseTime(m.groupValues[2]) ?: continue
            val body = lines.drop(at + 1).joinToString("\n") { it.trim() }
                .replace(htmlTag, "")
                .replace(styleTag, "")
                .trim()
            if (body.isEmpty() || end < start) continue
            cues.add(Cue(start, end, body))
        }
        return cues.sortedBy { it.startMs }
    }

    /** The cue shown at [positionMs], or null. Cues may overlap; the latest one that has started wins. */
    fun cueAt(cues: List<Cue>, positionMs: Long): Cue? {
        var lo = 0
        var hi = cues.size - 1
        var last = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= positionMs) {
                last = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        var i = last
        var looked = 0
        while (i >= 0 && looked < 4) {
            if (cues[i].endMs > positionMs) return cues[i]
            i--
            looked++
        }
        return null
    }
}
