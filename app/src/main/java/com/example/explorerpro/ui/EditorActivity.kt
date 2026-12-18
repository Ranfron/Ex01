// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.Spanned
import android.text.TextWatcher
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.util.TypedValue
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityEditorBinding
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.text.EditHistory
import com.example.explorerpro.text.Highlighter
import com.example.explorerpro.text.TextLines
import com.example.explorerpro.util.Prefs
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A text editor for notes, configs and source files (UTF-8, up to 5 MB): undo / redo, find and replace, go to line,
 * line numbers, a "Ln / Col" bar and colours for common programming languages.
 */
class EditorActivity : AppCompatActivity() {

    companion object {
        const val MAX_BYTES = 5L * 1024L * 1024L

        /** Bigger texts are not coloured: it would make typing slow. */
        private const val MAX_HIGHLIGHT_CHARS = 300_000
        private const val HIGHLIGHT_DELAY_MS = 400L
        private const val EXTRA_PATH = "path"

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, EditorActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    private lateinit var binding: ActivityEditorBinding
    private lateinit var file: File
    private var loaded = false
    private var dirty = false
    private var textSizeSp = 13f
    private lateinit var pinch: PinchTextZoom

    private val history = EditHistory()
    private var restoring = false // true while undo / redo write into the text, so they are not recorded again
    private var version = 0 // grows with every change: a colouring made for an older text is thrown away
    private var profile: Highlighter.Profile? = null
    private var highlightOn = true
    private val ui = Handler(Looper.getMainLooper())
    private val highlightRunnable = Runnable { highlight() }
    private var statusPosted = false

    /**
     * A colour for a piece of text. It is not a "parcelable" span on purpose: Android does not keep it when the
     * screen is saved, and only these spans are removed when the text is coloured again.
     */
    private class SyntaxSpan(private val color: Int) : CharacterStyle() {
        override fun updateDrawState(tp: TextPaint) {
            tp.color = color
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra(EXTRA_PATH)
        if (path == null) {
            finish()
            return
        }
        file = File(path)
        binding = ActivityEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupPinchZoom()
        binding.fastScroller.source = binding.etEditor.fastScrollSource()
        binding.etEditor.onScrolled = { binding.fastScroller.onSourceScrolled() }
        binding.root.applySystemBarAndKeyboardPadding()
        setupFind()

        binding.toolbar.title = file.name
        binding.toolbar.inflateMenu(R.menu.menu_editor)
        binding.toolbar.setNavigationOnClickListener { confirmExit() }
        binding.toolbar.setOnMenuItemClickListener { onMenuItem(it) }

        profile = Highlighter.profileFor(FileKinds.ext(file.name))
        highlightOn = Prefs.editorHighlight(this)
        binding.toolbar.menu.findItem(R.id.actLineNumbers).isChecked = Prefs.editorLineNumbers(this)
        binding.toolbar.menu.findItem(R.id.actPreview).isVisible =
            intent.getStringExtra(EXTRA_PATH)?.endsWith(".md", ignoreCase = true) == true
        binding.toolbar.menu.findItem(R.id.actHighlight).isChecked = highlightOn
        binding.etEditor.showLineNumbers = Prefs.editorLineNumbers(this)
        binding.etEditor.onSelection = { _, _ -> scheduleStatus() }

        binding.etEditor.addTextChangedListener(object : TextWatcher {
            // what a change replaced: the text that went away and the text that came in
            private var at = 0
            private var removed = ""
            private var added = ""

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                if (loaded && !restoring && s != null) {
                    at = start
                    removed = s.subSequence(start, start + count).toString()
                }
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (loaded && !restoring && s != null) added = s.subSequence(start, start + count).toString()
            }

            override fun afterTextChanged(s: Editable?) {
                if (!loaded) return
                dirty = true
                version++
                if (!restoring) {
                    history.record(at, removed, added)
                    removed = ""
                    added = ""
                }
                updateUndoRedo()
                scheduleHighlight(HIGHLIGHT_DELAY_MS)
                scheduleStatus()
            }
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (binding.findBar.visibility == View.VISIBLE) toggleFind() else confirmExit()
            }
        })

        load()
    }

    private fun load() {
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    file.readText()
                } catch (e: Exception) {
                    null
                }
            }
            if (text == null) {
                Toast.makeText(this@EditorActivity, R.string.cannot_open, Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            binding.etEditor.setText(text)
            loaded = true
            restorePlace()
            dirty = false
            history.clear()
            updateUndoRedo()
            scheduleHighlight(0L)
            scheduleStatus()
        }
    }

    /** Back to the cursor and the scroll place where the editor was left with this file. */
    private fun restorePlace() {
        val place = ReadingMemory.numbers(Prefs.readingPlace(this, file.path))
        if (place.size < 2) return
        binding.etEditor.post {
            val length = binding.etEditor.text?.length ?: 0
            binding.etEditor.setSelection(place[0].toInt().coerceIn(0, length))
            binding.etEditor.post { binding.etEditor.restoreScroll(place[1].toInt()) } // after the cursor moved the view
        }
    }

    override fun onPause() {
        if (loaded) {
            Prefs.setReadingPlace(
                this, file.path,
                ReadingMemory.encode(binding.etEditor.selectionStart.coerceAtLeast(0).toFloat(), binding.etEditor.scrollY.toFloat())
            )
        }
        super.onPause()
    }

    override fun onDestroy() {
        ui.removeCallbacks(highlightRunnable)
        super.onDestroy()
    }

    private fun save(afterSave: (() -> Unit)?) {
        val text = binding.etEditor.text.toString()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    file.writeText(text)
                    true
                } catch (e: Exception) {
                    false
                }
            }
            if (ok) {
                dirty = false
                Toast.makeText(this@EditorActivity, R.string.saved, Toast.LENGTH_SHORT).show()
                afterSave?.invoke()
            } else {
                Toast.makeText(this@EditorActivity, R.string.save_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun confirmExit() {
        if (!dirty) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.unsaved_title)
            .setMessage(R.string.unsaved_message)
            .setPositiveButton(R.string.save) { _, _ -> save { finish() } }
            .setNegativeButton(R.string.discard) { _, _ -> finish() }
            .setNeutralButton(R.string.cancel, null)
            .show()
    }

    private fun onMenuItem(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.actSave -> save(null)
            R.id.actUndo -> undo()
            R.id.actPreview -> intent.getStringExtra(EXTRA_PATH)?.let { MarkdownActivity.start(this, File(it)) }
            R.id.actRedo -> redo()
            R.id.actFind -> toggleFind()
            R.id.actGoto -> Dialogs.input(this, R.string.goto_title, "") { text ->
                text.trim().toIntOrNull()?.let { goToLine(it) }
            }
            R.id.actLineNumbers -> {
                item.isChecked = !item.isChecked
                Prefs.setEditorLineNumbers(this, item.isChecked)
                binding.etEditor.showLineNumbers = item.isChecked
            }
            R.id.actHighlight -> {
                item.isChecked = !item.isChecked
                highlightOn = item.isChecked
                Prefs.setEditorHighlight(this, highlightOn)
                if (highlightOn) scheduleHighlight(0L) else clearHighlight()
            }
            R.id.actWrap -> {
                item.isChecked = !item.isChecked
                binding.etEditor.setHorizontallyScrolling(!item.isChecked)
            }
            R.id.actBigger -> setTextSize(textSizeSp + 1f)
            R.id.actSmaller -> setTextSize(textSizeSp - 1f)
            else -> return false
        }
        return true
    }

    // ───────────────────────────── undo / redo, go to line, status ─────────────────────────────

    private fun updateUndoRedo() {
        val menu = binding.toolbar.menu
        menu.findItem(R.id.actUndo)?.isEnabled = history.canUndo
        menu.findItem(R.id.actRedo)?.isEnabled = history.canRedo
    }

    private fun undo() {
        val e = history.undo() ?: return
        applyEdit(e.start, e.added.length, e.removed)
        updateUndoRedo()
    }

    private fun redo() {
        val e = history.redo() ?: return
        applyEdit(e.start, e.removed.length, e.added)
        updateUndoRedo()
    }

    /** Replaces [removeLen] characters at [start] by [insert] without recording it as a new change. */
    private fun applyEdit(start: Int, removeLen: Int, insert: String) {
        val text = binding.etEditor.text ?: return
        if (start < 0 || start + removeLen > text.length) { // the text no longer fits the history: start over
            history.clear()
            return
        }
        restoring = true
        try {
            text.replace(start, start + removeLen, insert)
        } finally {
            restoring = false
        }
        binding.etEditor.setSelection(start + insert.length)
    }

    private fun goToLine(line: Int) {
        val offset = TextLines.offsetOfLine(binding.etEditor.text, line)
        binding.etEditor.requestFocus()
        binding.etEditor.setSelection(offset)
        binding.etEditor.bringPointIntoView(offset)
    }

    /** Updates the "Ln 3, Col 7" bar once, however many changes arrive at the same time. */
    private fun scheduleStatus() {
        if (statusPosted) return
        statusPosted = true
        ui.post {
            statusPosted = false
            val text = binding.etEditor.text ?: return@post
            val start = binding.etEditor.selectionStart.coerceAtLeast(0)
            val end = binding.etEditor.selectionEnd.coerceAtLeast(0)
            val (line, column) = TextLines.lineColumn(text, start)
            var info = getString(R.string.editor_status, line, column, TextLines.lineCount(text), text.length)
            if (end != start) info += " • " + getString(R.string.editor_status_sel, kotlin.math.abs(end - start))
            binding.tvStatus.text = info
        }
    }

    // ───────────────────────────── syntax colours ─────────────────────────────

    private fun scheduleHighlight(delayMs: Long) {
        ui.removeCallbacks(highlightRunnable)
        if (highlightOn && profile != null) ui.postDelayed(highlightRunnable, delayMs)
    }

    private fun clearHighlight() {
        ui.removeCallbacks(highlightRunnable)
        val text = binding.etEditor.text ?: return
        for (span in text.getSpans(0, text.length, SyntaxSpan::class.java)) text.removeSpan(span)
    }

    /** Colours a copy of the text in the background; the result is only used if the text did not change meanwhile. */
    private fun highlight() {
        val p = profile ?: return
        if (!highlightOn || !loaded) return
        val snapshot = binding.etEditor.text?.toString() ?: return
        if (snapshot.length > MAX_HIGHLIGHT_CHARS) {
            clearHighlight()
            return
        }
        val forVersion = version
        lifecycleScope.launch {
            val tokens = withContext(Dispatchers.Default) { Highlighter.tokens(snapshot, p) }
            if (forVersion != version || !highlightOn) return@launch
            val text = binding.etEditor.text ?: return@launch
            for (span in text.getSpans(0, text.length, SyntaxSpan::class.java)) text.removeSpan(span)
            for (t in tokens) {
                if (t.end > text.length) break
                text.setSpan(SyntaxSpan(colorFor(t.kind)), t.start, t.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun colorFor(kind: Highlighter.Kind): Int = ContextCompat.getColor(
        this,
        when (kind) {
            Highlighter.Kind.KEYWORD, Highlighter.Kind.ATTR -> R.color.syntax_keyword
            Highlighter.Kind.STRING -> R.color.syntax_string
            Highlighter.Kind.COMMENT -> R.color.syntax_comment
            Highlighter.Kind.NUMBER -> R.color.syntax_number
            Highlighter.Kind.TAG -> R.color.syntax_tag
        }
    )

    private fun setupFind() {
        binding.btnFindNext.setOnClickListener { findNext() }
        binding.btnReplace.setOnClickListener { replaceOne() }
        binding.btnReplaceAll.setOnClickListener { replaceAll() }
        binding.etFind.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                findNext()
                true
            } else {
                false
            }
        }
    }

    /** Shows or hides the bar. Opening it fills the search box with the selected text. */
    private fun toggleFind() {
        val show = binding.findBar.visibility != View.VISIBLE
        binding.findBar.showIf(show)
        if (show) {
            val text = binding.etEditor.text?.toString().orEmpty()
            val start = binding.etEditor.selectionStart
            val end = binding.etEditor.selectionEnd
            if (start >= 0 && end > start && end <= text.length) {
                binding.etFind.setText(text.substring(start, end))
            }
            binding.etFind.requestFocus()
            binding.etFind.setSelection(binding.etFind.text?.length ?: 0)
        } else {
            binding.tvFindInfo.text = ""
        }
    }

    /** Selects the next match after the cursor; wraps around to the top of the text. */
    private fun findNext(): Boolean {
        val query = binding.etFind.text?.toString().orEmpty()
        if (query.isEmpty()) return false
        val text = binding.etEditor.text?.toString().orEmpty()
        val from = binding.etEditor.selectionEnd.coerceAtLeast(0)
        var at = text.indexOf(query, from, ignoreCase = true)
        if (at < 0) at = text.indexOf(query, 0, ignoreCase = true)
        if (at < 0) {
            binding.tvFindInfo.setText(R.string.find_none)
            return false
        }
        binding.etEditor.setSelection(at, at + query.length)
        binding.etEditor.bringPointIntoView(at)
        binding.tvFindInfo.text = getString(R.string.find_count, countOf(text, query))
        return true
    }

    /** Replaces the selection if it is a match, then moves on to the next one. */
    private fun replaceOne() {
        val query = binding.etFind.text?.toString().orEmpty()
        if (query.isEmpty()) return
        val replacement = binding.etReplace.text?.toString().orEmpty()
        val editable = binding.etEditor.text
        val start = binding.etEditor.selectionStart
        val end = binding.etEditor.selectionEnd
        if (editable != null && start >= 0 && end > start &&
            editable.substring(start, end).equals(query, ignoreCase = true)
        ) {
            editable.replace(start, end, replacement)
            // continue after the new text, so a replacement that contains the query is not matched again
            binding.etEditor.setSelection(start + replacement.length)
        }
        findNext()
    }

    private fun replaceAll() {
        val query = binding.etFind.text?.toString().orEmpty()
        if (query.isEmpty()) return
        val replacement = binding.etReplace.text?.toString().orEmpty()
        val text = binding.etEditor.text?.toString().orEmpty()
        val count = countOf(text, query)
        if (count == 0) {
            binding.tvFindInfo.setText(R.string.find_none)
            return
        }
        val out = StringBuilder(text.length)
        var pos = 0
        while (true) {
            val at = text.indexOf(query, pos, ignoreCase = true)
            if (at < 0) break
            out.append(text, pos, at).append(replacement)
            pos = at + query.length
        }
        out.append(text, pos, text.length)
        binding.etEditor.setText(out.toString())
        binding.tvFindInfo.text = getString(R.string.replaced_count, count)
    }

    private fun countOf(text: String, query: String): Int {
        var n = 0
        var i = text.indexOf(query, 0, ignoreCase = true)
        while (i >= 0) {
            n++
            i = text.indexOf(query, i + query.length, ignoreCase = true)
        }
        return n
    }

    /** Used by the menu buttons; a pinch sets the size through [pinch] and saves it itself. */
    private fun setTextSize(sp: Float) {
        textSizeSp = sp.coerceIn(8f, 32f)
        binding.etEditor.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
        if (::pinch.isInitialized) pinch.set(textSizeSp)
        Prefs.setTextSize(this, "editor", textSizeSp)
    }

    /** Sets up pinch-to-zoom and brings back the size the editor was left at. */
    private fun setupPinchZoom() {
        textSizeSp = Prefs.textSize(this, "editor", 13f).coerceIn(8f, 32f)
        binding.etEditor.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
        pinch = PinchTextZoom(
            this, 8f, 32f, textSizeSp,
            apply = { size ->
                textSizeSp = size
                binding.etEditor.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            },
            onEnd = { size -> Prefs.setTextSize(this, "editor", size) }
        )
        binding.etEditor.pinch = pinch
    }
}
