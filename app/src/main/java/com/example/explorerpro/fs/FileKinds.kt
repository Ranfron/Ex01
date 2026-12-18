// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.webkit.MimeTypeMap

object FileKinds {
    private val images = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
    private val videos = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "m4v", "flv", "wmv")
    private val audios = setOf("mp3", "wav", "flac", "ogg", "m4a", "aac", "opus", "amr", "wma")
    private val archives = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "tbz2", "tbz", "txz", "lz4", "tlz4", "zst", "tzst")
    private val docs = setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf", "epub")

    /** Files the built-in editor opens. */
    val textExt = setOf(
        "txt", "md", "json", "xml", "html", "htm", "css", "js", "kt", "kts", "java", "py", "c", "cpp", "h",
        "hpp", "sh", "log", "csv", "tsv", "ini", "conf", "cfg", "properties", "yml", "yaml", "gradle",
        "sql", "srt", "toml", "gitignore"
    )

    /** Databases the SQLite viewer opens. */
    val sqliteExt = setOf("db", "sqlite", "sqlite3", "db3")

    /** Fonts the font viewer opens. */
    val fontExt = setOf("ttf", "otf", "ttc")

    fun ext(name: String): String {
        val i = name.lastIndexOf('.')
        return if (i > 0 && i < name.length - 1) name.substring(i + 1).lowercase() else ""
    }

    fun of(name: String, dir: Boolean): Kind {
        if (dir) return Kind.FOLDER
        val e = ext(name)
        return when {
            e in images -> Kind.IMAGE
            e in videos -> Kind.VIDEO
            e in audios -> Kind.AUDIO
            e in archives -> Kind.ARCHIVE
            e == "apk" || e in ApkBundle.EXTENSIONS -> Kind.APK
            e == "pdf" -> Kind.PDF
            e in docs -> Kind.DOC
            e in textExt -> Kind.TEXT
            else -> Kind.OTHER
        }
    }

    fun mime(name: String): String {
        val e = ext(name)
        if (e.isEmpty()) return "*/*"
        // The system's table of types may be missing (null, or an error when the code runs outside Android, in a unit test).
        val known = try {
            MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(e)
        } catch (_: RuntimeException) {
            null
        }
        return known ?: if (e in textExt) "text/plain" else "*/*"
    }
}
