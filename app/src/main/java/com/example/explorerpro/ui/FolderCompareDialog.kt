// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.FolderDiff
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Compares two selected folders and lists what is only on one side, what changed, and how many files match. */
object FolderCompareDialog {

    private const val MAX_LINES = 40

    fun compare(activity: AppCompatActivity, selected: List<File>) {
        val folders = selected.filter { it.isDirectory }
        if (selected.size != 2 || folders.size != 2) {
            Toast.makeText(activity, R.string.fdiff_pick, Toast.LENGTH_LONG).show()
            return
        }
        val (left, right) = folders
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                FolderDiff.compare(FolderDiff.scan(left), FolderDiff.scan(right))
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.fdiff_title)
                .setMessage(describe(activity, left.name, right.name, result))
                .setPositiveButton(R.string.net_ok, null)
                .show()
        }
    }

    private fun describe(context: Context, leftName: String, rightName: String, result: FolderDiff.Result): String {
        val sb = StringBuilder()
        fun section(title: String, items: List<String>) {
            if (items.isEmpty()) return
            sb.append(title).append('\n')
            items.take(MAX_LINES).forEach { sb.append("  ").append(it).append('\n') }
            if (items.size > MAX_LINES) sb.append(context.getString(R.string.fdiff_more, items.size - MAX_LINES)).append('\n')
            sb.append('\n')
        }
        section(context.getString(R.string.fdiff_only_left, leftName, result.onlyLeft.size), result.onlyLeft)
        section(context.getString(R.string.fdiff_only_right, rightName, result.onlyRight.size), result.onlyRight)
        section(context.getString(R.string.fdiff_changed, result.changed.size), result.changed)
        sb.append(context.getString(R.string.fdiff_same, result.same))
        if (result.onlyLeft.isEmpty() && result.onlyRight.isEmpty() && result.changed.isEmpty()) {
            sb.insert(0, context.getString(R.string.fdiff_none) + "\n\n")
        }
        return sb.toString().trimEnd()
    }
}
