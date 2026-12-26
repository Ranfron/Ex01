// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.personal

/**
 * The file formats of the contacts, call log and SMS backups, and the keys that tell a restore which entries are already
 * on the phone. Pure logic (no Android classes), so it is unit tested on the computer.
 */
object PersonalData {

    data class Phone(val number: String, val type: Int)
    data class Mail(val address: String, val type: Int)

    data class Person(
        val given: String,
        val family: String,
        val display: String,
        val phones: List<Phone>,
        val emails: List<Mail>,
        val company: String,
        val note: String,
    ) {
        /** Keys that identify this person: the phone numbers when there are any, else the name. */
        fun keys(): List<String> {
            val byPhone = phones.mapNotNull { phoneKey(it.number) }
            if (byPhone.isNotEmpty()) return byPhone
            return listOfNotNull(nameKey(display.ifBlank { "$given $family".trim() }))
        }
    }

    fun phoneKey(number: String): String? {
        val digits = number.filter { it.isDigit() }
        return if (digits.length >= 6) "p:$digits" else null
    }

    fun nameKey(name: String): String? = name.trim().lowercase().takeIf { it.isNotEmpty() }?.let { "n:$it" }

    fun callKey(number: String, date: Long, type: Int): String = "c:$number|$date|$type"

    fun smsKey(address: String, date: Long, type: Int, body: String): String =
        "s:$address|$date|$type|${body.length}|${body.hashCode()}"

    // ───────────────────────────── vCard 3.0 (contacts) ─────────────────────────────

    fun vCard(p: Person): String = buildString {
        append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
        append("N:").append(esc(p.family)).append(';').append(esc(p.given)).append(";;;\r\n")
        append("FN:").append(esc(p.display.ifBlank { "${p.given} ${p.family}".trim() })).append("\r\n")
        for (ph in p.phones) append("TEL;TYPE=").append(phoneLabel(ph.type)).append(':').append(esc(ph.number)).append("\r\n")
        for (m in p.emails) append("EMAIL;TYPE=").append(mailLabel(m.type)).append(':').append(esc(m.address)).append("\r\n")
        if (p.company.isNotBlank()) append("ORG:").append(esc(p.company)).append("\r\n")
        if (p.note.isNotBlank()) append("NOTE:").append(esc(p.note)).append("\r\n")
        append("END:VCARD\r\n")
    }

    /** Every card in [text]. Folded lines (a line starting with a space) are joined first. */
    fun parseVCards(text: String): List<Person> {
        val lines = ArrayList<String>()
        for (raw in text.replace("\r\n", "\n").split('\n')) {
            if ((raw.startsWith(" ") || raw.startsWith("\t")) && lines.isNotEmpty()) {
                lines[lines.size - 1] = lines.last() + raw.substring(1)
            } else if (raw.isNotEmpty()) {
                lines.add(raw)
            }
        }
        val out = ArrayList<Person>()
        var card: Acc? = null
        for (line in lines) {
            val colon = line.indexOf(':')
            if (colon < 0) continue
            val head = line.substring(0, colon)
            val value = line.substring(colon + 1)
            val name = head.substringBefore(';').uppercase()
            val params = head.substringAfter(';', "").uppercase()
            when (name) {
                "BEGIN" -> card = Acc()
                "END" -> {
                    card?.let { out.add(it.build()) }
                    card = null
                }
                else -> {
                    val acc = card ?: continue
                    when (name) {
                        "N" -> {
                            val parts = splitUnescaped(value, ';').map(::unesc)
                            acc.family = parts.getOrElse(0) { "" }
                            acc.given = parts.getOrElse(1) { "" }
                        }
                        "FN" -> acc.display = unesc(value)
                        "TEL" -> acc.phones.add(Phone(unesc(value), phoneType(params)))
                        "EMAIL" -> acc.emails.add(Mail(unesc(value), mailType(params)))
                        "ORG" -> acc.company = splitUnescaped(value, ';').firstOrNull()?.let(::unesc).orEmpty()
                        "NOTE" -> acc.note = unesc(value)
                    }
                }
            }
        }
        return out
    }

    private class Acc {
        var family = ""
        var given = ""
        var display = ""
        var company = ""
        var note = ""
        val phones = ArrayList<Phone>()
        val emails = ArrayList<Mail>()

        fun build() = Person(given, family, display, phones.toList(), emails.toList(), company, note)
    }

    private fun esc(value: String): String =
        value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n").replace("\n", "\\n")

    private fun unesc(value: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    'n', 'N' -> out.append('\n')
                    else -> out.append(next)
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    /** Splits at [sep] unless it is escaped; the parts stay escaped. */
    private fun splitUnescaped(value: String, sep: Char): List<String> {
        val parts = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                cur.append(c).append(value[i + 1])
                i += 2
                continue
            }
            if (c == sep) {
                parts.add(cur.toString())
                cur.clear()
            } else {
                cur.append(c)
            }
            i++
        }
        parts.add(cur.toString())
        return parts
    }

    private fun phoneLabel(type: Int): String = when (type) {
        1 -> "HOME"
        2 -> "CELL"
        3 -> "WORK"
        else -> "OTHER"
    }

    private fun mailLabel(type: Int): String = when (type) {
        1 -> "HOME"
        2 -> "WORK"
        else -> "OTHER"
    }

    private fun phoneType(params: String): Int = when {
        "HOME" in params -> 1
        "CELL" in params || "MOBILE" in params -> 2
        "WORK" in params -> 3
        else -> 7
    }

    private fun mailType(params: String): Int = when {
        "HOME" in params -> 1
        "WORK" in params -> 2
        else -> 3
    }

    // ───────────────────────────── CSV (call log and SMS) ─────────────────────────────

    fun csvLine(fields: List<String>): String =
        fields.joinToString(",") { f ->
            if (f.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + f.replace("\"", "\"\"") + "\"" else f
        }

    /** Rows of a CSV text. Quoted fields may hold commas, quotes and line breaks; empty lines are skipped. */
    fun parseCsv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        quoted = false
                    }
                } else {
                    field.append(c)
                }
            } else {
                when (c) {
                    '"' -> quoted = true
                    ',' -> {
                        row.add(field.toString())
                        field.clear()
                    }
                    '\r' -> Unit
                    '\n' -> {
                        row.add(field.toString())
                        field.clear()
                        rows.add(row)
                        row = ArrayList()
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            rows.add(row)
        }
        return rows.filter { !(it.size == 1 && it[0].isEmpty()) }
    }
}
