// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/** Checksum files in the usual "sha256sum" style: one line per file, "hash  name". Pure logic, unit tested. */
object Checksums {

    /** The JCA name of the digest for a hex string of this length, or null when no known digest has that length. */
    fun algorithmFor(hex: String): String? = when (hex.length) {
        32 -> "MD5"
        40 -> "SHA-1"
        64 -> "SHA-256"
        128 -> "SHA-512"
        else -> null
    }

    fun isHex(text: String): Boolean =
        text.isNotEmpty() && text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    /** One line in the sha256sum style. */
    fun line(hex: String, name: String): String = "$hex  $name"

    /** The sums in a checksum file, as name to hash. Blank lines, comments (#) and lines that are not sums are skipped. */
    fun parse(text: String): Map<String, String> {
        val sums = LinkedHashMap<String, String>()
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val space = line.indexOf(' ')
            val hash = if (space < 0) line else line.substring(0, space)
            if (!isHex(hash) || algorithmFor(hash) == null) continue
            val name = if (space < 0) "" else line.substring(space + 1).trimStart().removePrefix("*")
            sums[name] = hash.lowercase()
        }
        return sums
    }

    /** The hash that a checksum file gives for [name]: its own line, or the one bare hash of a single-file checksum. */
    fun expectedFor(name: String, text: String): String? {
        val sums = parse(text)
        return sums[name] ?: sums[""]
    }

    /** Checksum files that may sit next to [name], in the order they are looked for. */
    fun candidatesFor(name: String): List<String> = listOf(
        "$name.sha256", "$name.sha512", "$name.sha1", "$name.md5",
        "SHA256SUMS", "SHA512SUMS", "SHA1SUMS", "MD5SUMS", "checksums.txt"
    )

    fun matches(expected: String, actual: String): Boolean = expected.equals(actual, ignoreCase = true)
}
