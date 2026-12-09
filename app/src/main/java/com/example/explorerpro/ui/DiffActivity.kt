// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityDiffBinding
import com.example.explorerpro.text.TextDiff
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Shows what differs between two text files: removed lines in red, added lines in green, the rest folded away. */
class DiffActivity : AppCompatActivity() {

    companion object {
        const val MAX_BYTES = 2L * 1024L * 1024L
        private const val EXTRA_OLD = "old"
        private const val EXTRA_NEW = "new"
        private const val CONTEXT_LINES = 3
        private const val MAX_ROWS = 4000 // more than this makes the text view slow

        fun start(context: Context, oldFile: File, newFile: File) {
            context.startActivity(
                Intent(context, DiffActivity::class.java)
                    .putExtra(EXTRA_OLD, oldFile.path)
                    .putExtra(EXTRA_NEW, newFile.path)
            )
        }
    }

    private lateinit var binding: ActivityDiffBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityDiffBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        binding.toolbar.setNavigationOnClickListener { finish() }

        val oldFile = File(intent.getStringExtra(EXTRA_OLD) ?: "")
        val newFile = File(intent.getStringExtra(EXTRA_NEW) ?: "")
        if (!oldFile.isFile || !newFile.isFile) {
            finish()
            return
        }
        if (oldFile.length() > MAX_BYTES || newFile.length() > MAX_BYTES) {
            Toast.makeText(this, R.string.diff_too_big, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        binding.toolbar.title = oldFile.name + " ↔ " + newFile.name
        binding.loading.showIf(true)
        binding.tvSummary.setText(R.string.diff_loading)

        lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) {
                TextDiff.diff(TextDiff.lines(oldFile.readText()), TextDiff.lines(newFile.readText()))
            }
            val text = withContext(Dispatchers.Default) { render(result) }
            binding.tvDiff.text = text
            binding.tvSummary.text = when {
                result.identical -> getString(R.string.diff_identical)
                result.tooDifferent -> getString(R.string.diff_too_different)
                else -> getString(R.string.diff_summary, result.added, result.removed)
            }
            binding.loading.showIf(false)
        }
    }

    /** One line per row: "  old   new  + text". Changed lines get a coloured background. */
    private fun render(result: TextDiff.Result): CharSequence {
        val added = ContextCompat.getColor(this, R.color.diff_added)
        val removed = ContextCompat.getColor(this, R.color.diff_removed)
        val muted = MaterialColors.getColor(binding.tvDiff, com.google.android.material.R.attr.colorOnSurfaceVariant)

        val sb = SpannableStringBuilder()
        val rows = TextDiff.compact(result.lines, CONTEXT_LINES)
        val shown = rows.take(MAX_ROWS)
        for (row in shown) {
            val start = sb.length
            val line = row.line
            if (line == null) {
                sb.append(getString(R.string.diff_skipped, row.skipped)).append('\n')
                sb.setSpan(ForegroundColorSpan(muted), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(StyleSpan(Typeface.ITALIC), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                continue
            }
            val old = if (line.oldNo > 0) line.oldNo.toString() else ""
            val new = if (line.newNo > 0) line.newNo.toString() else ""
            val sign = when (line.kind) {
                TextDiff.Kind.ADDED -> '+'
                TextDiff.Kind.REMOVED -> '-'
                TextDiff.Kind.SAME -> ' '
            }
            sb.append(old.padStart(6)).append(new.padStart(6)).append(' ').append(sign).append(' ').append(line.text).append('\n')
            when (line.kind) {
                TextDiff.Kind.ADDED -> sb.setSpan(BackgroundColorSpan(added), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                TextDiff.Kind.REMOVED -> sb.setSpan(BackgroundColorSpan(removed), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                TextDiff.Kind.SAME -> {}
            }
        }
        if (rows.size > shown.size) {
            val start = sb.length
            sb.append(getString(R.string.diff_truncated, rows.size - shown.size)).append('\n')
            sb.setSpan(ForegroundColorSpan(muted), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }
}
