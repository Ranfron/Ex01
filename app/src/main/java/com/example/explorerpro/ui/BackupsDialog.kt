// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import android.content.DialogInterface
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Toast
import com.example.explorerpro.R
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.remote.ProfileStore
import com.example.explorerpro.fs.remote.RemotePaths
import com.example.explorerpro.transfer.BackupPlan
import com.example.explorerpro.transfer.BackupScheduler
import com.example.explorerpro.transfer.BackupStore
import com.example.explorerpro.transfer.TransferQueue
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/** The list of scheduled backups, with run now / pause / delete, and a form to add a backup. */
object BackupsDialog {

    fun show(activity: Activity) {
        val app = activity.applicationContext
        val plans = BackupStore.all(app)
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.bk_title)
            .setPositiveButton(R.string.bk_new) { _, _ -> form(activity) { show(activity) } }
            .setNegativeButton(R.string.bk_close, null)
        if (plans.isEmpty()) {
            builder.setMessage(R.string.bk_empty)
        } else {
            builder.setItems(plans.map { label(activity, it) }.toTypedArray()) { _, which ->
                actions(activity, plans[which])
            }
        }
        builder.show()
    }

    private fun label(activity: Activity, plan: BackupPlan): String {
        val status = when {
            !plan.enabled -> activity.getString(R.string.bk_paused)
            plan.lastResult.isEmpty() -> activity.getString(R.string.bk_never)
            else -> plan.lastResult
        }
        return "${plan.name} · $status"
    }

    private fun actions(activity: Activity, plan: BackupPlan) {
        val app = activity.applicationContext
        val items = arrayOf(
            activity.getString(R.string.bk_run_now),
            activity.getString(if (plan.enabled) R.string.bk_pause else R.string.bk_resume),
            activity.getString(R.string.bk_delete)
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(plan.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val profile = ProfileStore.all(app).firstOrNull { it.id == plan.profileId }
                        if (profile == null) {
                            toast(activity, R.string.bk_err_no_profile)
                        } else {
                            TransferQueue.backup(app, plan, profile)
                            toast(activity, R.string.bk_started)
                        }
                    }
                    1 -> {
                        BackupStore.save(app, plan.copy(enabled = !plan.enabled))
                        BackupScheduler.refresh(app)
                    }
                    2 -> MaterialAlertDialogBuilder(activity)
                        .setMessage(activity.getString(R.string.bk_confirm_delete, plan.name))
                        .setPositiveButton(R.string.bk_delete) { _, _ ->
                            BackupStore.delete(app, plan.id)
                            BackupScheduler.refresh(app)
                        }
                        .setNegativeButton(R.string.bk_cancel, null)
                        .show()
                }
            }
            .show()
    }

    private fun form(activity: Activity, onSaved: () -> Unit) {
        val app = activity.applicationContext
        val profiles = ProfileStore.all(app)
        if (profiles.isEmpty()) {
            toast(activity, R.string.bk_err_no_profile)
            return
        }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
        }
        val name = field(activity, box, R.string.bk_name, "")
        val local = field(activity, box, R.string.bk_local, File(Volumes.primaryRoot(), "DCIM").path)
        val spProfile = spinner(activity, box, profiles.map { it.name })
        val remote = field(activity, box, R.string.bk_remote, "/Backups/Phone")
        val spInterval = spinner(
            activity, box,
            listOf(activity.getString(R.string.bk_daily), activity.getString(R.string.bk_weekly))
        )
        val wifi = CheckBox(activity).apply {
            setText(R.string.bk_wifi_only)
            isChecked = true
        }
        box.addView(wifi)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.bk_new)
            .setView(box)
            .setPositiveButton(R.string.bk_save, null)
            .setNegativeButton(R.string.bk_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val localPath = local.text.toString().trim()
                if (!File(localPath).isDirectory) {
                    local.error = activity.getString(R.string.bk_err_folder)
                    return@setOnClickListener
                }
                val plan = BackupPlan(
                    name = name.text.toString().trim().ifEmpty { File(localPath).name },
                    localPath = localPath,
                    profileId = profiles[spProfile.selectedItemPosition].id,
                    remoteDir = RemotePaths.normalize(remote.text.toString()),
                    intervalHours = if (spInterval.selectedItemPosition == 0) 24 else 168,
                    wifiOnly = wifi.isChecked
                )
                BackupStore.save(app, plan)
                BackupScheduler.refresh(app)
                dialog.dismiss()
                onSaved()
            }
        }
        dialog.show()
    }

    private fun field(activity: Activity, box: LinearLayout, hint: Int, initial: String): EditText {
        val edit = EditText(activity).apply {
            setHint(hint)
            setText(initial)
        }
        box.addView(edit)
        return edit
    }

    private fun spinner(activity: Activity, box: LinearLayout, items: List<String>): Spinner {
        val spinner = Spinner(activity)
        spinner.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, items)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        box.addView(spinner)
        return spinner
    }

    private fun toast(activity: Activity, message: Int) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }
}
