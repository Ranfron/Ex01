// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import com.example.explorerpro.R
import java.io.File

data class Volume(val label: String, val root: File, val removable: Boolean) {
    val total: Long get() = root.totalSpace
    val free: Long get() = root.freeSpace
}

object Volumes {

    @Suppress("DEPRECATION")
    fun primaryRoot(): File = Environment.getExternalStorageDirectory()

    /** Internal storage first, then SD cards and USB drives that are mounted. */
    fun list(context: Context): List<Volume> {
        val out = ArrayList<Volume>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val sm = context.getSystemService(StorageManager::class.java)
            if (sm != null) {
                for (v in sm.storageVolumes) {
                    val dir = v.directory ?: continue
                    val state = v.state
                    if (state != Environment.MEDIA_MOUNTED && state != Environment.MEDIA_MOUNTED_READ_ONLY) continue
                    out.add(Volume(v.getDescription(context), dir, v.isRemovable))
                }
            }
        }
        if (out.isEmpty()) {
            out.add(Volume(context.getString(R.string.volume_internal), primaryRoot(), false))
            val dirs = context.getExternalFilesDirs(null)
            for (i in 1 until dirs.size) {
                val d = dirs[i] ?: continue
                val root = File(d.absolutePath.substringBefore("/Android/data"))
                out.add(Volume(context.getString(R.string.volume_sd, i), root, true))
            }
        }
        return out
    }
}
