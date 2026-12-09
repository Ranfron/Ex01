// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.explorerpro.R
import com.example.explorerpro.fs.NameCleaner
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/** Shows what the names would become, and renames only after the person confirms. */
object CleanNamesDialog {

    private const val MAX_PREVIEW = 30

    fun confirm(activity: AppCompatActivity, files: List<File>, onApply: (List<Pair<File, String>>) -> Unit) {
        val plans = NameCleaner.plan(files)
        if (plans.isEmpty()) {
            Toast.makeText(activity, R.string.clean_none, Toast.LENGTH_LONG).show()
            return
        }
        val preview = plans.take(MAX_PREVIEW).joinToString("\n") { (file, name) -> "${file.name}  →  $name" }
        val more = if (plans.size > MAX_PREVIEW) "\n" + activity.getString(R.string.fdiff_more, plans.size - MAX_PREVIEW) else ""
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.clean_title)
            .setMessage(preview + more)
            .setPositiveButton(R.string.clean_apply) { _, _ -> onApply(plans) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
