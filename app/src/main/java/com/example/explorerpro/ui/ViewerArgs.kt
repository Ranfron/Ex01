// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import java.io.File

/** What a viewer needs: the file that was tapped and its neighbours (so Next / Previous work). */
object ViewerArgs {
    const val EXTRA_PATHS = "paths"
    const val EXTRA_INDEX = "index"
    private const val WINDOW = 1000 // keeps the Intent small even in a folder with 50,000 pictures

    fun intent(context: Context, target: Class<*>, file: File, siblings: List<File>): Intent {
        val all = if (siblings.any { it.path == file.path }) siblings else listOf(file)
        val at = all.indexOfFirst { it.path == file.path }
        val from = maxOf(0, at - WINDOW)
        val to = minOf(all.size, at + WINDOW + 1)
        val paths = ArrayList<String>()
        for (i in from until to) paths.add(all[i].path)
        return Intent(context, target)
            .putStringArrayListExtra(EXTRA_PATHS, paths)
            .putExtra(EXTRA_INDEX, at - from)
    }
}
