// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/** Rules for what other apps hand to us. Their names and paths are never trusted. Pure logic, unit tested. */
object Incoming {

    private val volumeId = Regex("[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}|[0-9A-Fa-f]{16}")
    private const val MAX_BYTES = 240 // file systems allow 255; " (1)" still has to fit

    /**
     * A plain file name from a name another app supplied: no path (a sender must not choose where the file lands),
     * no characters shared storage refuses, not too long.
     */
    fun safeName(raw: String?, fallback: String): String {
        val leaf = raw.orEmpty().substringAfterLast('/').substringAfterLast('\\')
        val name = leaf.map { if (it.code < 32 || it.code == 127 || it in ":*?\"<>|") '_' else it }
            .joinToString("").trim()
        if (name.isEmpty() || name == "." || name == "..") return fallback
        if (name.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) return name
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0 && name.length - dot <= 16) name.substring(dot) else ""
        var base = name.substring(0, name.length - ext.length)
        while ((base + ext).toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            base = base.dropLast(1)
            if (base.isNotEmpty() && base.last().isHighSurrogate()) base = base.dropLast(1)
        }
        return base + ext
    }

    /** Only shared storage is opened or read for another app, never an app's private data. [path] must be canonical. */
    fun onStorage(path: String): Boolean = path.startsWith("/storage/")

    /** "primary:Download/a.zip" or "1A2B-3C4D:DCIM", as the system's storage provider names files; else null. */
    fun documentPath(id: String, primaryRoot: String): String? {
        val colon = id.indexOf(':')
        if (colon <= 0) return null
        val volume = id.substring(0, colon)
        val rest = id.substring(colon + 1)
        val base = when {
            volume.equals("primary", ignoreCase = true) -> primaryRoot
            volume.equals("home", ignoreCase = true) -> "$primaryRoot/Documents"
            volumeId.matches(volume) -> "/storage/$volume"
            else -> return null
        }
        return if (rest.isEmpty()) base else "$base/$rest"
    }

    /** Whether a file of type [mime] is one the asking app accepts ("image/∗" style patterns included). */
    fun accepts(wanted: List<String>, mime: String): Boolean =
        wanted.isEmpty() || wanted.any {
            it == "*/*" || it.equals(mime, ignoreCase = true) ||
                (it.endsWith("/*") && mime.startsWith(it.dropLast(1), ignoreCase = true))
        }
}
