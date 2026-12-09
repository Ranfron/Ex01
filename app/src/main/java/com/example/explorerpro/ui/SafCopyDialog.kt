// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.BatchCopy
import com.example.explorerpro.fs.CopyMath
import com.example.explorerpro.fs.DocumentsStore
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.ItemResult
import com.example.explorerpro.fs.SafWriter
import com.example.explorerpro.fs.TrashBin
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.util.Prefs
import com.example.explorerpro.util.SafGrants
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Copies or moves the selected files into one of the folders chosen in "Folder access", with a progress dialog.
 * One item failing does not stop the others. The result says how many were copied, how many could not be checked,
 * and how many failed; the failed ones can be tried again. A move removes an original only when its copy is complete
 * and checked; everything else stays where it was.
 */
object SafCopyDialog {

    private const val MAX_LISTED = 20

    fun pickFolder(activity: AppCompatActivity, files: List<File>, onDone: () -> Unit) =
        choose(activity, files, move = false, onDone = onDone)

    fun moveToFolder(activity: AppCompatActivity, files: List<File>, onDone: () -> Unit) =
        choose(activity, files, move = true, onDone = onDone)

    private fun choose(activity: AppCompatActivity, files: List<File>, move: Boolean, onDone: () -> Unit) {
        if (files.isEmpty()) return
        val grants = SafGrants.list(activity)
        if (grants.isEmpty()) {
            Toast.makeText(activity, R.string.saf_none_yet, Toast.LENGTH_LONG).show()
            FolderAccessActivity.start(activity)
            return
        }
        activity.lifecycleScope.launch {
            val names = withContext(Dispatchers.IO) {
                grants.map { SafGrants.displayName(activity, it) ?: it.lastPathSegment ?: it.toString() }
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.saf_pick_title)
                .setItems(names.toTypedArray()) { _, which ->
                    if (move) confirmMove(activity, files, grants[which], onDone)
                    else startCopy(activity, files, grants[which], move = false, onDone = onDone)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun confirmMove(activity: AppCompatActivity, files: List<File>, tree: Uri, onDone: () -> Unit) {
        val message = if (Prefs.useTrash(activity)) R.string.saf_move_confirm_trash else R.string.saf_move_confirm_delete
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.saf_move_title)
            .setMessage(message)
            .setPositiveButton(R.string.saf_move_action) { _, _ ->
                startCopy(activity, files, tree, move = true, onDone = onDone)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun startCopy(activity: AppCompatActivity, files: List<File>, tree: Uri, move: Boolean, onDone: () -> Unit) {
        val status = TextView(activity).apply { text = activity.getString(R.string.saf_preparing) }
        val bar = LinearProgressIndicator(activity).apply { isIndeterminate = true }
        val pad = (24 * activity.resources.displayMetrics.density).toInt()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
            addView(status)
            addView(bar)
        }
        var job: Job? = null
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(if (move) R.string.saf_move_title else R.string.saf_copy_title)
            .setView(box)
            .setCancelable(false)
            .setNegativeButton(R.string.cancel) { _, _ -> job?.cancel() }
            .show()

        val total = files.sumOf { FileOps.size(it) }
        val doneBytes = AtomicLong(0L)
        val lastPercent = AtomicInteger(-1)

        job = activity.lifecycleScope.launch {
            val live = this
            val (batch, notRemoved) = withContext(Dispatchers.IO) {
                val writer = SafWriter(DocumentsStore(activity.contentResolver, tree))
                val parent = DocumentsContract.getTreeDocumentId(tree)
                val ticker = object : FileOps.Ticker {
                    override fun label(name: String) {
                        activity.runOnUiThread { status.text = activity.getString(R.string.saf_copying_name, name) }
                    }

                    override fun tick(bytes: Long) {
                        val percent = CopyMath.percent(doneBytes.addAndGet(bytes), total)
                        if (percent != lastPercent.getAndSet(percent)) {
                            activity.runOnUiThread {
                                bar.isIndeterminate = false
                                bar.progress = percent
                            }
                        }
                    }
                }
                runCatching { writer.sweepOrphans(parent, System.currentTimeMillis()) }
                val report = BatchCopy.run(files, { !live.isActive }) { file ->
                    try {
                        val stats = writer.copyInto(parent, file, ticker) { !live.isActive }
                        if (stats.unverified == 0) ItemResult.Verified(file) else ItemResult.Unverified(file)
                    } catch (e: Exception) {
                        ItemResult.Failed(file, e.message ?: e.javaClass.simpleName)
                    }
                }
                // Only items that are complete and checked lose their original.
                val removalFailures = if (move) removeOriginals(activity, report.verified) else 0
                report to removalFailures
            }
            dialog.dismiss()
            showResult(activity, tree, move, batch, notRemoved, onDone)
        }
    }

    private fun showResult(
        activity: AppCompatActivity,
        tree: Uri,
        move: Boolean,
        batch: BatchCopy.Report<File>,
        notRemoved: Int,
        onDone: () -> Unit
    ) {
        val lines = ArrayList<String>()
        lines += activity.getString(if (move) R.string.saf_moved else R.string.saf_done, batch.verified.size)
        if (batch.unverified.isNotEmpty()) lines += activity.getString(R.string.saf_unverified, batch.unverified.size)
        if (move && notRemoved > 0) lines += activity.getString(R.string.saf_move_partial, notRemoved)
        val kept = batch.unverified.size + batch.failed.size + batch.notStarted.size
        if (move && kept > 0) lines += activity.getString(R.string.saf_move_kept, kept)
        if (batch.cancelled) lines += activity.getString(R.string.saf_cancelled, batch.notStarted.size)
        if (batch.failed.isNotEmpty()) {
            lines += activity.getString(R.string.saf_failed_count, batch.failed.size)
            batch.failed.take(MAX_LISTED).forEach { lines += "  ${it.item.name}: ${it.reason}" }
        }
        onDone()
        val failedFiles = batch.failed.map { it.item }
        val clean = failedFiles.isEmpty() && batch.unverified.isEmpty() && !batch.cancelled && notRemoved == 0
        if (clean) {
            Toast.makeText(activity, lines.joinToString("\n"), Toast.LENGTH_LONG).show()
            return
        }
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.saf_result_title)
            .setMessage(lines.joinToString("\n"))
        if (failedFiles.isNotEmpty()) {
            builder.setPositiveButton(R.string.saf_retry) { _, _ -> startCopy(activity, failedFiles, tree, move, onDone) }
            builder.setNegativeButton(R.string.close, null)
        } else {
            builder.setPositiveButton(R.string.net_ok, null)
        }
        builder.show()
    }

    /** Returns how many originals could not be removed. Links are left alone. */
    private fun removeOriginals(context: Context, files: List<File>): Int {
        val volumes = Volumes.list(context)
        val useTrash = Prefs.useTrash(context)
        var failed = 0
        for (file in files) {
            if (FileOps.isSymlink(file)) continue
            val removed = if (useTrash) TrashBin.moveToTrash(volumes, file) else FileOps.delete(file, FileOps.NoTicker)
            if (!removed) failed++
        }
        return failed
    }
}
