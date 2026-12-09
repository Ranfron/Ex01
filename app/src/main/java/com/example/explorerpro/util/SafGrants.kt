// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract

/**
 * Folders the user chose with the system folder picker (an SD card, or Android/data). The system keeps read and
 * write access to them after a restart, and this object remembers which ones were chosen.
 */
object SafGrants {

    private const val PREFS = "saf_grants"
    private const val KEY = "trees"
    private const val FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun current(context: Context): Set<String> =
        prefs(context).getStringSet(KEY, emptySet()).orEmpty()

    fun list(context: Context): List<Uri> = current(context).sorted().map { Uri.parse(it) }

    /** Keeps the permission for good and remembers the folder. False when the system refused the permission. */
    fun add(context: Context, uri: Uri): Boolean = try {
        context.contentResolver.takePersistableUriPermission(uri, FLAGS)
        val updated = current(context).toMutableSet().apply { add(uri.toString()) }
        prefs(context).edit().putStringSet(KEY, updated).apply()
        true
    } catch (e: SecurityException) {
        false
    }

    fun remove(context: Context, uri: Uri) {
        runCatching { context.contentResolver.releasePersistableUriPermission(uri, FLAGS) }
        val updated = current(context).toMutableSet().apply { remove(uri.toString()) }
        prefs(context).edit().putStringSet(KEY, updated).apply()
    }

    /** The name of a chosen folder, or null when the system no longer gives access to it. */
    fun displayName(context: Context, uri: Uri): String? = try {
        val folder = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        context.contentResolver.query(folder, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) {
        null
    }
}
