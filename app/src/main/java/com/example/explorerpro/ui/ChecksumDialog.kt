// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.Checksums
import com.example.explorerpro.fs.FileOps
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Checks files against the checksum files next to them, and writes a checksum file for a selection. */
object ChecksumDialog {

    private const val MAX_SUM_BYTES = 1_000_000L

    private class Found(val sourceName: String, val hash: String)

    fun verify(activity: AppCompatActivity, files: List<File>) {
        val targets = files.filter { it.isFile }
        if (targets.isEmpty()) {
            Toast.makeText(activity, R.string.sum_pick_file, Toast.LENGTH_LONG).show()
            return
        }
        activity.lifecycleScope.launch {
            val lines = withContext(Dispatchers.IO) { targets.map { verifyOne(activity, it) } }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.sum_verify_title)
                .setMessage(lines.joinToString("\n"))
                .setPositiveButton(R.string.net_ok, null)
                .show()
        }
    }

    /** Writes "name.sha256" for one file, or "SHA256SUMS" for several files from the same folder. */
    fun create(activity: AppCompatActivity, files: List<File>, onDone: () -> Unit) {
        val targets = files.filter { it.isFile && !FileOps.isSymlink(it) }
        val folder = targets.firstOrNull()?.parentFile
        if (targets.isEmpty() || folder == null) {
            Toast.makeText(activity, R.string.sum_pick_file, Toast.LENGTH_LONG).show()
            return
        }
        if (targets.any { it.parentFile != folder }) {
            Toast.makeText(activity, R.string.sum_one_folder, Toast.LENGTH_LONG).show()
            return
        }
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { writeSums(folder, targets) } }
            result.onSuccess { name ->
                Toast.makeText(activity, activity.getString(R.string.sum_written, name), Toast.LENGTH_LONG).show()
                onDone()
            }.onFailure { e ->
                Toast.makeText(activity, activity.getString(R.string.sum_failed, e.message ?: ""), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun verifyOne(context: Context, file: File): String {
        val found = file.parentFile?.let { findExpected(it, file.name) }
            ?: return context.getString(R.string.sum_none_found, file.name)
        val algorithm = Checksums.algorithmFor(found.hash)
            ?: return context.getString(R.string.sum_none_found, file.name)
        val actual = FileOps.hash(file, algorithm)
        return if (Checksums.matches(found.hash, actual)) {
            context.getString(R.string.sum_ok, file.name, algorithm)
        } else {
            context.getString(R.string.sum_bad, file.name, found.sourceName)
        }
    }

    private fun findExpected(folder: File, name: String): Found? {
        for (candidate in Checksums.candidatesFor(name)) {
            val sum = File(folder, candidate)
            if (!sum.isFile || sum.length() > MAX_SUM_BYTES) continue
            val expected = Checksums.expectedFor(name, sum.readText()) ?: continue
            return Found(candidate, expected)
        }
        return null
    }

    private fun writeSums(folder: File, files: List<File>): String {
        val sumName = if (files.size == 1) "${files[0].name}.sha256" else "SHA256SUMS"
        val target = FileOps.uniqueTarget(folder, sumName)
        val body = files.joinToString("\n") { Checksums.line(FileOps.hash(it, "SHA-256"), it.name) } + "\n"
        target.writeText(body)
        return target.name
    }
}
