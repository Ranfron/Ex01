// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * Reads the ways an FTP server describes a folder: the exact "MLSD" lines, and the older "ls -l" (Unix) and
 * "dir" (Windows) lines. The parsers return a [FileItem] whose [FileItem.path] is only the name: the caller
 * puts the real path in.
 */
object FtpListing {

    private val unix = Regex("^([\\-dlbcps])[rwxsStT\\-]{9}[+@.]?\\s+\\d+\\s+\\S+\\s+\\S+\\s+(\\d+)\\s+(\\w{3}\\s+\\d{1,2}\\s+(?:\\d{4}|\\d{1,2}:\\d{2}))\\s(.+)$")
    private val unixNoGroup = Regex("^([\\-dlbcps])[rwxsStT\\-]{9}[+@.]?\\s+\\d+\\s+\\S+\\s+(\\d+)\\s+(\\w{3}\\s+\\d{1,2}\\s+(?:\\d{4}|\\d{1,2}:\\d{2}))\\s(.+)$")
    private val dos = Regex("^(\\d{2}-\\d{2}-\\d{2,4})\\s+(\\d{1,2}:\\d{2}\\s?(?:AM|PM|am|pm)?)\\s+(<DIR>|\\d+)\\s+(.+)$")
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")

    /** "type=file;size=12;modify=20240102030405; my file.txt". Null for ".", ".." and special entries. */
    fun parseMlsd(line: String): FileItem? {
        val space = line.indexOf(' ')
        if (space < 0) return null
        val name = line.substring(space + 1)
        val facts = HashMap<String, String>()
        for (part in line.substring(0, space).split(';')) {
            val eq = part.indexOf('=')
            if (eq > 0) facts[part.substring(0, eq).lowercase()] = part.substring(eq + 1)
        }
        val dir = when (facts["type"]?.lowercase()) {
            "file" -> false
            "dir" -> true
            else -> return null
        }
        val modified = facts["modify"]?.let { parseMlsdTime(it) } ?: 0L
        return FileItem(name, name, dir, if (dir) 0L else facts["size"]?.toLongOrNull() ?: 0L, modified)
    }

    private fun parseMlsdTime(text: String): Long = try {
        LocalDateTime.parse(text.substringBefore('.'), DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
            .toInstant(ZoneOffset.UTC).toEpochMilli()
    } catch (_: Exception) {
        0L
    }

    /** A line of "ls -l" style (Unix) or "dir" style (Windows) output. Null for anything else ("total 48", links to devices...). */
    fun parseList(line: String, now: Long = System.currentTimeMillis()): FileItem? {
        val u = unix.find(line) ?: unixNoGroup.find(line)
        if (u != null) {
            val type = u.groupValues[1]
            if (type != "-" && type != "d" && type != "l") return null
            var name = u.groupValues[4]
            if (type == "l") name = name.substringBefore(" -> ")
            val dir = type == "d"
            return FileItem(name, name, dir, if (dir) 0L else u.groupValues[2].toLongOrNull() ?: 0L, parseUnixTime(u.groupValues[3], now))
        }
        val d = dos.find(line) ?: return null
        val dir = d.groupValues[3] == "<DIR>"
        return FileItem(
            d.groupValues[4], d.groupValues[4], dir,
            if (dir) 0L else d.groupValues[3].toLongOrNull() ?: 0L,
            parseDosTime(d.groupValues[1], d.groupValues[2])
        )
    }

    /** "Jan  5 12:30" (this year, or last year if that would be in the future) or "Jan  5  2023". */
    private fun parseUnixTime(text: String, now: Long): Long {
        try {
            val p = text.trim().split(Regex("\\s+"))
            val month = months.indexOf(p[0].lowercase()) + 1
            val day = p[1].toInt()
            if (month == 0) return 0L
            return if (p[2].contains(':')) {
                val year = ZonedDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneOffset.UTC).year
                val hm = p[2].split(':')
                var t = LocalDateTime.of(year, month, day, hm[0].toInt(), hm[1].toInt()).toInstant(ZoneOffset.UTC).toEpochMilli()
                if (t > now + 24L * 3600_000L) {
                    t = LocalDateTime.of(year - 1, month, day, hm[0].toInt(), hm[1].toInt()).toInstant(ZoneOffset.UTC).toEpochMilli()
                }
                t
            } else {
                LocalDate.of(p[2].toInt(), month, day).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
            }
        } catch (_: Exception) {
            return 0L
        }
    }

    private fun parseDosTime(date: String, time: String): Long {
        try {
            val d = date.split('-')
            var year = d[2].toInt()
            if (year < 100) year += if (year < 70) 2000 else 1900
            val t = time.trim().uppercase()
            val pm = t.endsWith("PM")
            val am = t.endsWith("AM")
            val hm = t.removeSuffix("PM").removeSuffix("AM").trim().split(':')
            var hour = hm[0].toInt()
            if (pm && hour < 12) hour += 12
            if (am && hour == 12) hour = 0
            return LocalDateTime.of(year, d[0].toInt(), d[1].toInt(), hour, hm[1].toInt()).toInstant(ZoneOffset.UTC).toEpochMilli()
        } catch (_: Exception) {
            return 0L
        }
    }
}
