// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityFolderAccessBinding
import com.example.explorerpro.util.SafGrants
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The folders the user chose with the system picker: add a folder, look inside it, or remove it. */
class FolderAccessActivity : AppCompatActivity() {

    companion object {
        private const val MAX_ITEMS = 200

        fun start(context: Context) {
            context.startActivity(Intent(context, FolderAccessActivity::class.java))
        }
    }

    private lateinit var b: ActivityFolderAccessBinding

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && !SafGrants.add(this, uri)) {
            Toast.makeText(this, R.string.saf_failed, Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityFolderAccessBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        b.btnAdd.setOnClickListener { picker.launch(null) }
        refresh()
    }

    private fun refresh() {
        val grants = SafGrants.list(this)
        b.rows.removeAllViews()
        b.tvEmpty.visibility = if (grants.isEmpty()) View.VISIBLE else View.GONE
        grants.forEach { addRow(it) }
    }

    private fun addRow(uri: Uri) {
        val name = TextView(this).apply {
            text = uri.lastPathSegment ?: uri.toString()
            textSize = 16f
        }
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(name)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        row.addView(info, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(MaterialButton(this).apply {
            text = getString(R.string.saf_open)
            setOnClickListener {
                startActivity(Intent(this@FolderAccessActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_GRANT, uri.toString()))
                finish()
            }
        })
        row.addView(MaterialButton(this).apply {
            text = getString(R.string.saf_remove)
            setOnClickListener {
                SafGrants.remove(this@FolderAccessActivity, uri)
                refresh()
            }
        })
        row.setOnClickListener { showContents(uri, name.text.toString()) }
        b.rows.addView(row)

        lifecycleScope.launch {
            val title = withContext(Dispatchers.IO) { displayName(uri) }
            name.text = title ?: getString(R.string.saf_unavailable)
        }
    }

    private fun showContents(uri: Uri, title: String) {
        lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) { children(uri) }
            val message = when {
                items == null -> getString(R.string.saf_unavailable)
                items.isEmpty() -> getString(R.string.saf_empty_folder)
                else -> items.joinToString("\n")
            }
            MaterialAlertDialogBuilder(this@FolderAccessActivity)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(R.string.net_ok, null)
                .show()
        }
    }

    /** The name of the chosen folder, or null when the system no longer gives access to it. */
    private fun displayName(uri: Uri): String? = try {
        val folder = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        contentResolver.query(folder, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } catch (e: Exception) {
        null
    }

    /** The names inside the chosen folder (up to MAX_ITEMS), or null when it is not available. */
    private fun children(uri: Uri): List<String>? = try {
        val folder = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        contentResolver.query(folder, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { c ->
                val names = mutableListOf<String>()
                while (c.moveToNext() && names.size < MAX_ITEMS) names.add(c.getString(0) ?: "?")
                names.sortedBy { it.lowercase() }
            }
    } catch (e: Exception) {
        null
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
