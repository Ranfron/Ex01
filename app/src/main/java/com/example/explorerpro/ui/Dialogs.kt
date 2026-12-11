// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.system.Os
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.BulkRename
import com.example.explorerpro.fs.FileInfo
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.UnixMode
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

object Dialogs {

    /** One-line text dialog (new folder, rename...). The name without its extension is pre-selected. */
    fun input(activity: Activity, titleRes: Int, initial: String, onOk: (String) -> Unit) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_input, null)
        val field = view.findViewById<EditText>(R.id.etInput)
        field.setText(initial)
        val dot = initial.lastIndexOf('.')
        field.setSelection(0, if (dot > 0) dot else initial.length)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(titleRes)
            .setView(view)
            .setPositiveButton(R.string.ok) { _, _ -> onOk(field.text.toString()) }
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            field.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }
        dialog.show()
    }

    /** Asks for a name pattern and hands (file, new name) pairs to [onApply]. The first three results are previewed. */
    fun bulkRename(activity: Activity, files: List<File>, onApply: (List<Pair<File, String>>) -> Unit) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_bulk_rename, null)
        val pattern = view.findViewById<EditText>(R.id.etPattern)
        val find = view.findViewById<EditText>(R.id.etFind)
        val replace = view.findViewById<EditText>(R.id.etReplace)
        val start = view.findViewById<EditText>(R.id.etStart)
        val preview = view.findViewById<TextView>(R.id.tvPreview)

        fun names(): List<String> = BulkRename.newNames(
            files,
            pattern.text.toString(),
            find.text.toString(),
            replace.text.toString(),
            start.text.toString().toIntOrNull() ?: 1
        )

        fun refresh() {
            val list = names()
            val sb = StringBuilder()
            for (i in 0 until minOf(3, files.size)) {
                sb.append(files[i].name).append("  →  ").append(list[i]).append('\n')
            }
            preview.text = sb.toString().trimEnd()
        }

        pattern.setText("{name}")
        start.setText("1")
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            }

            override fun afterTextChanged(s: Editable?) {
                refresh()
            }
        }
        pattern.addTextChangedListener(watcher)
        find.addTextChangedListener(watcher)
        replace.addTextChangedListener(watcher)
        start.addTextChangedListener(watcher)
        refresh()

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.bulk_title)
            .setView(view)
            .setPositiveButton(R.string.bulk_apply) { _, _ ->
                val list = names()
                onApply(files.indices.map { files[it] to list[it] })
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Size, dates and permissions; checksums on demand. Big folders are measured in the background. */
    fun properties(activity: AppCompatActivity, files: List<File>) {
        if (files.isEmpty()) return
        val single = files.size == 1
        val first = files[0]
        val withChecksums = single && first.isFile
        val title = if (single) first.name else activity.getString(R.string.prop_multi, files.size)

        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(R.string.prop_calculating)
            .setPositiveButton(R.string.close, null)
        if (withChecksums) builder.setNeutralButton(R.string.prop_checksums, null)
        if (single) builder.setNegativeButton(R.string.prop_edit_perms, null)
        val dialog = builder.show()
        dialog.findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)

        var base = ""
        fun load() {
            activity.lifecycleScope.launch {
                base = withContext(Dispatchers.IO) { describe(activity, files) }
                dialog.setMessage(base)
            }
        }
        load()
        if (single) {
            // the permissions editor opens on top, and the facts are read again when it is done
            dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setOnClickListener {
                PermissionsDialog.show(activity, first) { load() }
            }
        }
        if (withChecksums) {
            dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener { button ->
                button.isEnabled = false
                activity.lifecycleScope.launch {
                    dialog.setMessage(base + "\n\n" + activity.getString(R.string.prop_calculating))
                    val sums = withContext(Dispatchers.IO) {
                        try {
                            listOf("MD5", "SHA-1", "SHA-256").joinToString("\n") { "$it: ${FileOps.hash(first, it)}" }
                        } catch (e: Exception) {
                            e.message ?: "?"
                        }
                    }
                    dialog.setMessage(base + "\n\n" + sums)
                }
            }
        }
    }

    /** The real Unix mode and owner, as `ls -l` shows them, for example "drwxr-xr-x (0755) 1000:1000". "?" when the system does not say. */
    private fun unixMode(f: File): String = try {
        val st = Os.stat(f.path)
        UnixMode.typeChar(st.st_mode).toString() + UnixMode.rwx(st.st_mode) + " (" + UnixMode.octal(st.st_mode) + ") " + st.st_uid + ":" + st.st_gid
    } catch (e: Exception) {
        "?"
    }

    private fun describe(context: Context, files: List<File>): String {
        val sb = StringBuilder()
        if (files.size == 1) {
            val f = files[0]
            sb.append(context.getString(R.string.prop_location)).append(": ").append(f.parent ?: "/").append('\n')
            sb.append(context.getString(R.string.prop_type)).append(": ")
                .append(if (f.isDirectory) context.getString(R.string.folder_label) else FileKinds.mime(f.name))
                .append('\n')
            sb.append(context.getString(R.string.prop_size)).append(": ")
                .append(Formatters.size(FileOps.size(f))).append('\n')
            if (f.isDirectory) {
                val count = f.listFiles()?.size ?: 0
                sb.append(context.getString(R.string.prop_items)).append(": ").append(count).append('\n')
            }
            sb.append(context.getString(R.string.prop_modified)).append(": ")
                .append(Formatters.date(f.lastModified())).append('\n')
            sb.append(context.getString(R.string.prop_perms)).append(": ").append(Formatters.perms(f))
            sb.append('\n').append(context.getString(R.string.prop_mode)).append(": ").append(unixMode(f))
            for ((label, value) in FileInfo.extra(context, f)) {
                sb.append('\n').append(label).append(": ").append(value)
            }
        } else {
            var total = 0L
            for (f in files) total += FileOps.size(f)
            sb.append(context.getString(R.string.prop_size)).append(": ").append(Formatters.size(total))
        }
        return sb.toString()
    }
}
