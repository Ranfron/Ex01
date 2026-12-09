// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** The result of counting the main storage. It is saved between launches, so the drawer can show it at once. */
class StorageSnapshot(
    val scannedAt: Long,
    /** Bytes in use on the volume, and its total size. */
    val used: Long,
    val total: Long,
    val bytesByKind: LongArray,
    val countByKind: IntArray
)

object StorageSnapshots {

    private const val PREFS = "storage_snapshot"
    private const val KEY = "primary"

    fun fromScan(root: File, scan: StorageScan.Result): StorageSnapshot {
        val total = root.totalSpace
        val used = (total - root.freeSpace).coerceAtLeast(0L)
        return StorageSnapshot(
            System.currentTimeMillis(), used, total,
            scan.bytesByKind.copyOf(), scan.countByKind.copyOf()
        )
    }

    fun save(context: Context, snapshot: StorageSnapshot) {
        val json = JSONObject()
            .put("at", snapshot.scannedAt)
            .put("used", snapshot.used)
            .put("total", snapshot.total)
            .put("bytes", JSONArray(snapshot.bytesByKind.toList()))
            .put("count", JSONArray(snapshot.countByKind.toList()))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, json.toString()).apply()
    }

    /** Null when nothing was saved yet, or when the saved data no longer matches the file kinds. */
    fun load(context: Context): StorageSnapshot? {
        val text = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return null
        return runCatching {
            val o = JSONObject(text)
            val bytes = o.getJSONArray("bytes")
            val counts = o.getJSONArray("count")
            if (bytes.length() != Kind.entries.size || counts.length() != Kind.entries.size) return null
            StorageSnapshot(
                scannedAt = o.getLong("at"),
                used = o.getLong("used"),
                total = o.getLong("total"),
                bytesByKind = LongArray(bytes.length()) { bytes.getLong(it) },
                countByKind = IntArray(counts.length()) { counts.getInt(it) }
            )
        }.getOrNull()
    }
}
