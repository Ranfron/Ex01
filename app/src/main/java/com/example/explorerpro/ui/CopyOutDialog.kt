// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import androidx.appcompat.app.AppCompatActivity
import com.example.explorerpro.R
import com.example.explorerpro.fs.Volumes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/** Asks where the copied-out items should go on the phone. */
object CopyOutDialog {

    fun pick(activity: AppCompatActivity, onPick: (File) -> Unit) {
        val root = Volumes.primaryRoot()
        val download = File(root, "Download")
        val labels = arrayOf(activity.getString(R.string.saf_out_downloads), activity.getString(R.string.saf_out_phone))
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.saf_out_title)
            .setItems(labels) { _, which -> onPick(if (which == 0) download else root) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
