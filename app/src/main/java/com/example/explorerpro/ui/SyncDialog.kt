// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.DialogInterface
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.remote.ProfileStore
import com.example.explorerpro.fs.remote.RemotePaths
import com.example.explorerpro.fs.remote.RemoteProfile
import com.example.explorerpro.sync.ConflictRule
import com.example.explorerpro.sync.SyncAction
import com.example.explorerpro.sync.SyncPair
import com.example.explorerpro.sync.SyncRunner
import com.example.explorerpro.sync.SyncStore
import com.example.explorerpro.transfer.TransferQueue
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The list of two-way syncs, a form to add one, and a preview that shows what would happen before anything moves. */
object SyncDialog {

    private const val MAX_LINES = 15

    fun show(activity: AppCompatActivity) {
        val pairs = SyncStore.pairs(activity.applicationContext)
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.sy_title)
            .setPositiveButton(R.string.sy_new) { _, _ -> form(activity) { show(activity) } }
            .setNegativeButton(R.string.sy_close, null)
        if (pairs.isEmpty()) {
            builder.setMessage(R.string.sy_empty)
        } else {
            builder.setItems(pairs.map { label(activity, it) }.toTypedArray()) { _, which ->
                actions(activity, pairs[which])
            }
        }
        builder.show()
    }

    private fun label(activity: AppCompatActivity, pair: SyncPair): String {
        val status = pair.lastResult.ifEmpty { activity.getString(R.string.sy_never) }
        return "${pair.name}: $status"
    }

    private fun actions(activity: AppCompatActivity, pair: SyncPair) {
        val items = arrayOf(
            activity.getString(R.string.sy_preview),
            activity.getString(R.string.sy_run),
            activity.getString(R.string.sy_delete)
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(pair.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> preview(activity, pair)
                    1 -> start(activity, pair)
                    2 -> confirmDelete(activity, pair)
                }
            }
            .show()
    }

    private fun confirmDelete(activity: AppCompatActivity, pair: SyncPair) {
        MaterialAlertDialogBuilder(activity)
            .setMessage(activity.getString(R.string.sy_confirm_delete, pair.name))
            .setPositiveButton(R.string.sy_delete) { _, _ -> SyncStore.deletePair(activity.applicationContext, pair.id) }
            .setNegativeButton(R.string.sy_cancel, null)
            .show()
    }

    private fun profileOf(activity: AppCompatActivity, pair: SyncPair): RemoteProfile? {
        val profile = ProfileStore.all(activity.applicationContext).firstOrNull { it.id == pair.profileId }
        if (profile == null) Toast.makeText(activity, R.string.sy_err_no_profile, Toast.LENGTH_LONG).show()
        return profile
    }

    private fun start(activity: AppCompatActivity, pair: SyncPair) {
        val profile = profileOf(activity, pair) ?: return
        TransferQueue.sync(activity.applicationContext, pair, profile)
        Toast.makeText(activity, R.string.sy_started, Toast.LENGTH_SHORT).show()
    }

    /** Looks at both sides in the background and shows the plan. Nothing is copied until "Run now". */
    private fun preview(activity: AppCompatActivity, pair: SyncPair) {
        val profile = profileOf(activity, pair) ?: return
        Toast.makeText(activity, R.string.sy_checking, Toast.LENGTH_SHORT).show()
        val app = activity.applicationContext
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { SyncRunner.preview(app, pair, profile) } }
            result.onSuccess { showPlan(activity, pair, it) }.onFailure {
                val text = activity.getString(R.string.net_err_generic, it.message ?: it.javaClass.simpleName)
                Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showPlan(activity: AppCompatActivity, pair: SyncPair, plan: List<SyncAction>) {
        val title = activity.getString(R.string.sy_preview_title, pair.name)
        if (plan.isEmpty()) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setMessage(R.string.sy_preview_none)
                .setPositiveButton(R.string.sy_close, null)
                .show()
            return
        }
        val lines = plan.take(MAX_LINES).map { describe(activity, it) }.toMutableList()
        if (plan.size > MAX_LINES) lines += activity.getString(R.string.sy_more, plan.size - MAX_LINES)
        val counts = activity.getString(
            R.string.sy_counts,
            plan.count { it is SyncAction.Upload },
            plan.count { it is SyncAction.Download },
            plan.count { it is SyncAction.KeepLocal || it is SyncAction.KeepRemote },
            plan.count { it is SyncAction.DeleteLocal || it is SyncAction.DeleteRemote }
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(counts + "\n\n" + lines.joinToString("\n"))
            .setPositiveButton(R.string.sy_run) { _, _ -> start(activity, pair) }
            .setNegativeButton(R.string.sy_cancel, null)
            .show()
    }

    private fun describe(activity: AppCompatActivity, action: SyncAction): String = when (action) {
        is SyncAction.Upload -> activity.getString(R.string.sy_send, action.rel)
        is SyncAction.Download -> activity.getString(R.string.sy_receive, action.rel)
        is SyncAction.KeepLocal, is SyncAction.KeepRemote -> activity.getString(R.string.sy_conflict, action.rel)
        is SyncAction.DeleteLocal, is SyncAction.DeleteRemote -> activity.getString(R.string.sy_delete_item, action.rel)
        is SyncAction.Skip -> activity.getString(R.string.sy_skip, action.rel, action.reason)
    }

    private fun form(activity: AppCompatActivity, onSaved: () -> Unit) {
        val app = activity.applicationContext
        val profiles = ProfileStore.all(app)
        if (profiles.isEmpty()) {
            Toast.makeText(activity, R.string.sy_err_no_profile, Toast.LENGTH_LONG).show()
            return
        }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
        }
        val name = field(activity, box, R.string.sy_name, "")
        val local = field(activity, box, R.string.sy_local, File(Volumes.primaryRoot(), "Documents").path)
        val spProfile = spinner(activity, box, profiles.map { it.name })
        val remote = field(activity, box, R.string.sy_remote, "/Sync/Phone")
        val spRule = spinner(
            activity, box,
            listOf(activity.getString(R.string.sy_rule_newer), activity.getString(R.string.sy_rule_skip))
        )
        val propagate = CheckBox(activity).apply {
            setText(R.string.sy_propagate)
            isChecked = false
        }
        box.addView(propagate)
        box.addView(TextView(activity).apply { setText(R.string.sy_propagate_hint) })

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.sy_new)
            .setView(box)
            .setPositiveButton(R.string.sy_save, null)
            .setNegativeButton(R.string.sy_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val localPath = local.text.toString().trim()
                if (!File(localPath).isDirectory) {
                    local.error = activity.getString(R.string.sy_err_folder)
                    return@setOnClickListener
                }
                val pair = SyncPair(
                    name = name.text.toString().trim().ifEmpty { File(localPath).name },
                    localPath = localPath,
                    profileId = profiles[spProfile.selectedItemPosition].id,
                    remoteDir = RemotePaths.normalize(remote.text.toString()),
                    propagateDeletes = propagate.isChecked,
                    conflictRule = if (spRule.selectedItemPosition == 0) ConflictRule.NEWER_WINS else ConflictRule.SKIP
                )
                SyncStore.savePair(app, pair)
                dialog.dismiss()
                onSaved()
            }
        }
        dialog.show()
    }

    private fun field(activity: AppCompatActivity, box: LinearLayout, hint: Int, initial: String): EditText {
        val edit = EditText(activity).apply {
            setHint(hint)
            setText(initial)
        }
        box.addView(edit)
        return edit
    }

    private fun spinner(activity: AppCompatActivity, box: LinearLayout, items: List<String>): Spinner {
        val spinner = Spinner(activity)
        spinner.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, items)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        box.addView(spinner)
        return spinner
    }
}
