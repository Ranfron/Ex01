// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import com.google.android.material.color.MaterialColors
import android.text.style.ForegroundColorSpan
import android.text.Spanned
import android.text.SpannableString
import android.graphics.Color
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.util.LruCache
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.example.explorerpro.R
import com.example.explorerpro.util.Prefs
import com.example.explorerpro.databinding.ActivityHexBinding
import com.example.explorerpro.text.HexDump
import java.io.File
import java.io.RandomAccessFile

/**
 * Any file as a hex dump: offset, bytes in hex, characters. Only the rows on screen are read, so a file of
 * several gigabytes opens at once. The menu jumps to an offset.
 */
class HexActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATH = "path"
        private const val PAGE = 4096 // bytes read from the file at a time

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, HexActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    private lateinit var binding: ActivityHexBinding
    private var raf: RandomAccessFile? = null
    private var length = 0L
    private var width = HexDump.WIDTH // bytes per row: 8 on a narrow screen
    private var textSp = 12f // changed by pinching
    private val pages = LruCache<Int, ByteArray>(48)

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityHexBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.inflateMenu(R.menu.menu_hex)
        binding.toolbar.setOnMenuItemClickListener {
            if (it.itemId == R.id.actHexGoto) {
                Dialogs.input(this, R.string.hex_goto_title, "") { text -> goTo(text) }
                true
            } else {
                false
            }
        }

        val file = File(intent.getStringExtra(EXTRA_PATH) ?: "")
        if (!file.isFile) {
            finish()
            return
        }
        binding.toolbar.title = file.name
        length = file.length()
        if (length == 0L) {
            binding.tvEmpty.showIf(true)
            binding.list.showIf(false)
            return
        }
        raf = RandomAccessFile(file, "r")
        width = if (resources.configuration.screenWidthDp < 480) 8 else HexDump.WIDTH
        val rows = RowAdapter()
        binding.list.adapter = rows
        textSp = Prefs.textSize(this, "hex", 12f).coerceIn(7f, 24f)
        binding.pinchLayout.pinch = PinchTextZoom(
            this, 7f, 24f, textSp,
            apply = {
                textSp = it
                rows.notifyDataSetChanged()
            },
            onEnd = { Prefs.setTextSize(this, "hex", it) }
        )
    }

    private fun goTo(text: String) {
        val offset = HexDump.parseOffset(text)
        if (offset == null) {
            Toast.makeText(this, R.string.hex_bad_offset, Toast.LENGTH_SHORT).show()
            return
        }
        val row = (offset.coerceIn(0, length - 1) / width).toInt()
        binding.list.setSelection(row)
    }

    /** The bytes of one page of the file (cached). */
    private fun page(number: Int): ByteArray {
        pages.get(number)?.let { return it }
        val start = number.toLong() * PAGE
        val size = minOf(PAGE.toLong(), length - start).toInt().coerceAtLeast(0)
        val data = ByteArray(size)
        try {
            raf?.let {
                it.seek(start)
                it.readFully(data)
            }
        } catch (_: Exception) {
            // the file changed or went away: show what we have
        }
        pages.put(number, data)
        return data
    }

    private inner class RowAdapter : BaseAdapter() {
        private val rowCount = ((length + width - 1) / width).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        private val padding = (resources.displayMetrics.density * 12).toInt()
        private val band = MaterialColors.getColor(binding.root, com.google.android.material.R.attr.colorSurfaceContainerLow)
        private val offsetColor = MaterialColors.getColor(binding.root, androidx.appcompat.R.attr.colorPrimary)

        override fun getCount(): Int = rowCount
        override fun getItem(position: Int): Any = position
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? TextView) ?: TextView(this@HexActivity).apply {
                typeface = Typeface.MONOSPACE
                setSingleLine()
                setPadding(padding, padding / 4, padding, padding / 4)
            }
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            val offset = position.toLong() * width
            val data = page((offset / PAGE).toInt())
            val inPage = (offset % PAGE).toInt()
            val count = minOf(width, data.size - inPage).coerceAtLeast(0)
            val text = HexDump.row(offset, data, inPage, count, width)
            val line = SpannableString(text)
            val end = text.indexOf(' ') // the offset column is coloured, so the eye finds a row's address
            if (end > 0) line.setSpan(ForegroundColorSpan(offsetColor), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            view.text = line
            view.setBackgroundColor(if (position % 2 == 1) band else Color.TRANSPARENT)
            return view
        }
    }

    override fun onDestroy() {
        try {
            raf?.close()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}
