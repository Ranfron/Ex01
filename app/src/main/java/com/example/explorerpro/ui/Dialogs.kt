package com.example.explorerpro.ui

import android.app.Activity
import android.content.Context
import android.content.DialogInterface
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.Formatters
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
        val dialog = builder.show()
        dialog.findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)

        var base = ""
        activity.lifecycleScope.launch {
            base = withContext(Dispatchers.IO) { describe(activity, files) }
            dialog.setMessage(base)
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
        } else {
            var total = 0L
            for (f in files) total += FileOps.size(f)
            sb.append(context.getString(R.string.prop_size)).append(": ").append(Formatters.size(total))
        }
        return sb.toString()
    }
}
