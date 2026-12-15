// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import android.system.Os
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.UnixMode
import com.example.explorerpro.fs.UnixOwner
import com.example.explorerpro.fs.root.RootShell
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Edits the permission bits of one file or folder: owner, group and others, each with read, write and execute.
 * The change is tried as the app first (it works on the app's own files). When the system refuses, the same change is
 * run as root, if the phone has root. Folders can take the change for everything inside as well.
 *
 * With root, a button reads the owner and the SELinux context; the owner can then be changed (`chown`). Root is asked for
 * only when that button is pressed, so changing plain permissions never raises a superuser prompt by itself.
 */
object PermissionsDialog {

    fun show(activity: AppCompatActivity, file: File, onDone: () -> Unit) {
        activity.lifecycleScope.launch {
            val current = withContext(Dispatchers.IO) { readMode(file) }
            if (current == null) {
                Toast.makeText(activity, R.string.perm_unreadable, Toast.LENGTH_LONG).show()
                return@launch
            }
            build(activity, file, current, onDone)
        }
    }

    private fun build(activity: AppCompatActivity, file: File, current: Int, onDone: () -> Unit) {
        val density = activity.resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val start = UnixMode.toChecks(current)
        val boxes = Array(9) { i -> CheckBox(activity).apply { isChecked = start[i] } }
        val octalText = TextView(activity)

        fun newMode(): Int = UnixMode.specialBits(current) or UnixMode.fromChecks(BooleanArray(9) { boxes[it].isChecked })
        fun refreshOctal() {
            octalText.text = activity.getString(R.string.perm_mode_line, UnixMode.octal(newMode()), UnixMode.rwx(newMode()))
        }

        val table = TableLayout(activity)
        val header = TableRow(activity)
        header.addView(TextView(activity))
        for (label in intArrayOf(R.string.perm_read, R.string.perm_write, R.string.perm_exec)) {
            header.addView(TextView(activity).apply { setText(label) })
        }
        table.addView(header)
        val rows = intArrayOf(R.string.perm_owner, R.string.perm_group, R.string.perm_others)
        for (r in 0 until 3) {
            val row = TableRow(activity)
            row.addView(TextView(activity).apply { setText(rows[r]) })
            for (c in 0 until 3) {
                val box = boxes[r * 3 + c]
                box.setOnCheckedChangeListener { _, _ -> refreshOctal() }
                row.addView(box)
            }
            table.addView(row)
        }
        val recursive = CheckBox(activity).apply {
            setText(R.string.perm_recursive)
            visibility = if (file.isDirectory) View.VISIBLE else View.GONE
        }

        // owner and SELinux: hidden until root has been asked
        var originalOwner: String? = null
        val ownerBox = EditText(activity).apply {
            setHint(R.string.perm_owner_hint)
            setSingleLine(true)
            visibility = View.GONE
        }
        val contextText = TextView(activity).apply {
            setTextIsSelectable(true)
            visibility = View.GONE
        }
        val rootButton = Button(activity).apply { setText(R.string.perm_root_read) }
        rootButton.setOnClickListener {
            activity.lifecycleScope.launch {
                val info = withContext(Dispatchers.IO) {
                    runCatching { UnixOwner.parse(RootShell.run(UnixOwner.statCommand(file.path))) }.getOrNull()
                }
                if (info == null) {
                    Toast.makeText(activity, R.string.perm_needs_root, Toast.LENGTH_LONG).show()
                } else {
                    originalOwner = info.owner
                    ownerBox.setText(info.owner)
                    ownerBox.visibility = View.VISIBLE
                    contextText.text = activity.getString(R.string.perm_context, info.context)
                    contextText.visibility = View.VISIBLE
                    rootButton.visibility = View.GONE
                }
            }
        }

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
            addView(table)
            addView(octalText)
            addView(recursive)
            addView(rootButton)
            addView(ownerBox)
            addView(contextText)
        }
        refreshOctal()

        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.perm_title, file.name))
            .setView(content)
            .setPositiveButton(R.string.perm_apply) { _, _ ->
                val mode = newMode()
                val all = recursive.isChecked && file.isDirectory
                val typed = ownerBox.text.toString().trim()
                val owner = if (originalOwner != null && typed.isNotEmpty() && typed != originalOwner) typed else null
                if (owner != null && !UnixOwner.isValidOwner(owner)) {
                    Toast.makeText(activity, R.string.perm_bad_owner, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                activity.lifecycleScope.launch {
                    val message = withContext(Dispatchers.IO) {
                        try {
                            applyMode(activity, file, mode, all, owner)
                            activity.getString(R.string.perm_done)
                        } catch (e: Exception) {
                            activity.getString(R.string.perm_failed, e.message ?: e.javaClass.simpleName)
                        }
                    }
                    Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
                    onDone()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** The mode of [file], as the app when it may look, else as root. Null when neither works. */
    private fun readMode(file: File): Int? {
        try {
            return Os.stat(file.path).st_mode
        } catch (_: Exception) {
            // not allowed as the app: try root below
        }
        return try {
            UnixMode.parseOctal(RootShell.run("stat -c %a " + UnixMode.quote(file.path)).trim())
        } catch (_: Exception) {
            null
        }
    }

    private fun applyMode(activity: Activity, file: File, mode: Int, recursive: Boolean, owner: String?) {
        var needRoot = recursive || owner != null
        if (!recursive) {
            try {
                Os.chmod(file.path, mode)
            } catch (_: Exception) {
                needRoot = true // the system refused for the app: root may still do it
            }
        }
        if (!needRoot) return
        if (!RootShell.available()) throw IOException(activity.getString(R.string.perm_needs_root))
        if (recursive || !chmodDone(file, mode)) {
            RootShell.run(UnixMode.chmodCommand(file.path, UnixMode.octal(mode), recursive))
        }
        if (owner != null) RootShell.run(UnixOwner.chownCommand(file.path, owner, recursive))
    }

    /** True when the file already has [mode], which is the case when the app's own chmod worked and only the owner is left. */
    private fun chmodDone(file: File, mode: Int): Boolean = try {
        (Os.stat(file.path).st_mode and 0xFFF) == (mode and 0xFFF)
    } catch (_: Exception) {
        false
    }
}
