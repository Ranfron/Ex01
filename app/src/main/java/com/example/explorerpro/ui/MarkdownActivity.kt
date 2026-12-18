// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityMarkdownBinding
import com.example.explorerpro.text.MarkdownParser
import com.example.explorerpro.util.Prefs
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Shows a Markdown (.md) file as formatted text. Read-only: use the editor to change it. */
class MarkdownActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATH = "path"
        private const val MAX_BYTES = 1_000_000L

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, MarkdownActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    private lateinit var b: ActivityMarkdownBinding
    private var filePath: String? = null
    private var rendered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityMarkdownBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }

        // two fingers: bigger or smaller text, and the size is remembered
        val size = Prefs.textSize(this, "markdown", 16f).coerceIn(10f, 40f)
        b.tvDoc.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        b.pinchLayout.selectionTarget = b.tvDoc
        b.pinchLayout.pinch = PinchTextZoom(
            this, 10f, 40f, size,
            apply = { b.tvDoc.setTextSize(TypedValue.COMPLEX_UNIT_SP, it) },
            onEnd = { Prefs.setTextSize(this, "markdown", it) }
        )

        val file = intent.getStringExtra(EXTRA_PATH)?.let { File(it) }
        if (file == null || !file.isFile) {
            Toast.makeText(this, R.string.md_unreadable, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        b.toolbar.title = file.name
        filePath = file.path
        if (file.length() > MAX_BYTES) {
            b.tvDoc.text = getString(R.string.md_too_big)
            return
        }

        val linkColor = MaterialColors.getColor(b.root, androidx.appcompat.R.attr.colorPrimary)
        lifecycleScope.launch {
            val source = withContext(Dispatchers.IO) { runCatching { file.readText() }.getOrNull() }
            if (source == null) {
                b.tvDoc.text = getString(R.string.md_unreadable)
                return@launch
            }
            b.tvDoc.text = withContext(Dispatchers.Default) {
                MarkdownRenderer.render(MarkdownParser.parse(source), linkColor)
            }
            rendered = true
            // back to the place where the reading stopped
            val place = ReadingMemory.numbers(Prefs.readingPlace(this@MarkdownActivity, file.path))
            if (place.isNotEmpty()) b.scroll.post { b.scroll.scrollTo(0, place[0].toInt()) }
        }
    }

    override fun onPause() {
        val path = filePath
        if (rendered && path != null) Prefs.setReadingPlace(this, path, ReadingMemory.encode(b.scroll.scrollY.toFloat()))
        super.onPause()
    }
}
