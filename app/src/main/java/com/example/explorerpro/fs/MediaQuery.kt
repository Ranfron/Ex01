// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.content.Context
import android.provider.MediaStore
import java.io.File

/** Category lists (Images, Videos, Recent...) read from the system's MediaStore index. */
object MediaQuery {

    private const val MAX_ROWS = 3000

    @Suppress("DEPRECATION")
    fun query(context: Context, category: Category, showHidden: Boolean): List<Entry> {
        val uri = MediaStore.Files.getContentUri("external")
        val data = MediaStore.Files.FileColumns.DATA
        val size = MediaStore.Files.FileColumns.SIZE
        val date = MediaStore.Files.FileColumns.DATE_MODIFIED
        val type = MediaStore.Files.FileColumns.MEDIA_TYPE

        var args: Array<String>? = null
        var order = "$date DESC"
        val selection: String = when (category) {
            Category.IMAGES -> "$type = ${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}"
            Category.VIDEOS -> "$type = ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO}"
            Category.AUDIO -> "$type = ${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}"
            Category.DOCS -> {
                val a = likeArgs("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "odt", "rtf", "epub", "csv")
                args = a
                likeClause(data, a.size)
            }
            Category.ARCHIVES -> {
                val a = likeArgs("zip", "rar", "7z", "tar", "gz")
                args = a
                likeClause(data, a.size)
            }
            Category.APKS -> {
                val a = likeArgs("apk")
                args = a
                likeClause(data, a.size)
            }
            Category.RECENT -> "$size > 0"
            Category.LARGE -> {
                order = "$size DESC"
                "$size > 52428800"
            }
        }

        val out = ArrayList<Entry>()
        val limit = if (category == Category.RECENT) 200 else MAX_ROWS
        context.contentResolver.query(uri, arrayOf(data, size, date), selection, args, order)?.use { c ->
            val iData = c.getColumnIndexOrThrow(data)
            val iSize = c.getColumnIndexOrThrow(size)
            val iDate = c.getColumnIndexOrThrow(date)
            while (c.moveToNext() && out.size < limit) {
                val path = c.getString(iData) ?: continue
                if (!showHidden && path.contains("/.")) continue
                if (category == Category.RECENT && path.contains("/Android/")) continue
                val f = File(path)
                if (!f.isFile) continue
                out.add(Entry(f, false, c.getLong(iSize), c.getLong(iDate) * 1000L, FileKinds.of(f.name, false)))
            }
        }
        return out
    }

    private fun likeArgs(vararg extensions: String): Array<String> =
        Array(extensions.size) { "%." + extensions[it] }

    private fun likeClause(column: String, count: Int): String =
        (0 until count).joinToString(" OR ", "(", ")") { "$column LIKE ?" }
}
