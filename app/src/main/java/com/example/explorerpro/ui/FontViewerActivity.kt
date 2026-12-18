// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityFontViewerBinding
import com.example.explorerpro.fs.FontMetadata
import com.example.explorerpro.fs.FontMetadataReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Shows a font file (.ttf, .otf, .ttc) with sample text in a size you choose, and checks whether the font has the
 * English and the Hindi (Devanagari) letters, so you can see before installing it whether it will look right.
 */
class FontViewerActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATH = "path"
        private const val MAX_BYTES = 30_000_000L

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, FontViewerActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    private lateinit var b: ActivityFontViewerBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityFontViewerBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }

        val file = intent.getStringExtra(EXTRA_PATH)?.let { File(it) }
        if (file == null || !file.isFile) {
            Toast.makeText(this, R.string.font_unreadable, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        b.toolbar.title = file.name
        if (file.length() > MAX_BYTES) {
            showMessage(getString(R.string.font_too_big))
            return
        }
        b.seekSize.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                applySize(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        // two fingers: the sample text grows or shrinks, and the slider follows (12 to 72 sp)
        b.pinchLayout.pinch = PinchTextZoom(
            this, 12f, 72f, 12f + b.seekSize.progress,
            apply = { b.seekSize.progress = (it - 12f).toInt().coerceIn(0, b.seekSize.max) }
        )
        lifecycleScope.launch {
            val face = withContext(Dispatchers.IO) { runCatching { Typeface.createFromFile(file) }.getOrNull() }
            val meta = withContext(Dispatchers.IO) { runCatching { FontMetadataReader.read(file) }.getOrNull() }
            if (face == null) {
                showMessage(getString(R.string.font_unreadable))
            } else {
                show(face)
                showMeta(meta)
            }
        }
    }

    /** The names stored inside the font file, when its name table can be read. */
    private fun showMeta(meta: FontMetadata?) {
        val lines = ArrayList<String>()
        meta?.fullName?.let { lines.add(getString(R.string.font_meta_full, it)) }
        meta?.familyName?.let { lines.add(getString(R.string.font_meta_family, it)) }
        meta?.styleName?.let { lines.add(getString(R.string.font_meta_style, it)) }
        meta?.postScriptName?.let { lines.add(getString(R.string.font_meta_ps, it)) }
        if (meta != null) {
            val faces = meta.collectionFaces
            lines.add(
                if (faces != null) getString(R.string.font_meta_collection, meta.format.name, faces)
                else getString(R.string.font_meta_format, meta.format.name)
            )
        }
        b.tvMeta.text = lines.joinToString("\n")
        b.tvMeta.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun showMessage(text: String) {
        b.tvStatus.text = text
        b.tvStatus.visibility = View.VISIBLE
        b.content.visibility = View.GONE
    }

    private fun show(face: Typeface) {
        for (view in listOf(b.tvBig, b.tvLatin, b.tvPangram, b.tvHindi)) view.typeface = face
        val english = covers(face, "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789")
        val hindi = covers(face, getString(R.string.font_sample_hindi))
        b.tvCoverage.text = getString(
            R.string.font_coverage,
            getString(if (english) R.string.font_yes else R.string.font_no),
            getString(if (hindi) R.string.font_yes else R.string.font_no)
        )
        applySize(b.seekSize.progress)
        b.tvStatus.visibility = View.GONE
        b.content.visibility = View.VISIBLE
    }

    /** True when the font has a glyph for every letter of [sample] (spaces do not count). */
    private fun covers(face: Typeface, sample: String): Boolean {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.typeface = face
        return sample.all { it.isWhitespace() || paint.hasGlyph(it.toString()) }
    }

    /** The slider runs from 12 to 72 sp; the big sample is twice that. */
    private fun applySize(progress: Int) {
        val sp = 12f + progress
        b.tvBig.textSize = sp * 2f
        b.tvLatin.textSize = sp
        b.tvPangram.textSize = sp
        b.tvHindi.textSize = sp
    }
}
