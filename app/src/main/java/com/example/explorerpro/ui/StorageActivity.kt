// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityStorageBinding
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.StorageScan
import com.example.explorerpro.fs.Volume
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.util.AllFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Shows where the space of a storage volume went: a bar split by kind of file, the biggest folders and the
 * biggest files. A tap on a row opens that folder in the file manager.
 */
class StorageActivity : AppCompatActivity() {

    private lateinit var binding: ActivityStorageBinding
    private var volumes: List<Volume> = emptyList()
    private var selected = 0
    private var scannedIndex = -1
    private var job: Job? = null

    /** One line of the legend: several kinds of file can share it (PDF, Word and text files are "Documents"). */
    private class Group(val labelRes: Int, val icon: Kind, val kinds: List<Kind>)

    private val groups = listOf(
        Group(R.string.cat_images, Kind.IMAGE, listOf(Kind.IMAGE)),
        Group(R.string.cat_videos, Kind.VIDEO, listOf(Kind.VIDEO)),
        Group(R.string.cat_audio, Kind.AUDIO, listOf(Kind.AUDIO)),
        Group(R.string.cat_docs, Kind.DOC, listOf(Kind.PDF, Kind.DOC, Kind.TEXT)),
        Group(R.string.cat_archives, Kind.ARCHIVE, listOf(Kind.ARCHIVE)),
        Group(R.string.cat_apks, Kind.APK, listOf(Kind.APK)),
        Group(R.string.storage_other_files, Kind.OTHER, listOf(Kind.OTHER))
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityStorageBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.inflateMenu(R.menu.menu_storage)
        binding.toolbar.setOnMenuItemClickListener {
            if (it.itemId == R.id.actRescan) {
                scan()
                true
            } else {
                false
            }
        }

        volumes = Volumes.list(this)
        if (volumes.size > 1) {
            val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, volumes.map { it.label })
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            binding.spVolume.adapter = adapter
            binding.spVolume.showIf(true)
            binding.spVolume.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (position == scannedIndex) return // the first call, right after the screen opens
                    selected = position
                    scan()
                }

                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        scan()
    }

    private fun scan() {
        job?.cancel()
        val volume = volumes.getOrNull(selected) ?: return
        scannedIndex = selected
        binding.legendBox.removeAllViews()
        binding.foldersBox.removeAllViews()
        binding.filesBox.removeAllViews()
        binding.tvFoldersTitle.showIf(false)
        binding.tvFilesTitle.showIf(false)
        binding.tvMapTitle.showIf(false)
        binding.treemap.showIf(false)
        binding.usageBar.setSegments(emptyList())

        val total = volume.total
        val used = (total - volume.free).coerceAtLeast(0L)
        binding.tvSummary.text = getString(R.string.storage_used_of, Formatters.size(used), Formatters.size(total))
        if (!AllFiles.granted(this)) {
            binding.tvStatus.setText(R.string.storage_no_access)
            return
        }
        binding.loading.showIf(true)
        binding.tvStatus.setText(R.string.scanning)

        job = lifecycleScope.launch {
            val self = coroutineContext[Job]
            var finished = false
            var shownAt = 0L
            try {
                val result = withContext(Dispatchers.IO) {
                    // what has been counted so far is put on screen about once a second while the walk goes on
                    val live: (() -> StorageScan.Result) -> Unit = { soFar ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - shownAt >= 1_000L) {
                            shownAt = now
                            val partial = soFar()
                            binding.tvStatus.post { if (job === self && !finished) show(volume, partial, partial = true) }
                        }
                    }
                    StorageScan.scan(volume.root, TOP, live) { files, bytes ->
                        ensureActive() // leaving the screen (or another volume) stops the walk
                        binding.tvStatus.post {
                            binding.tvStatus.text = getString(R.string.storage_scanning, files, Formatters.size(bytes))
                        }
                    }
                }
                finished = true
                show(volume, result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                binding.tvStatus.text = getString(R.string.error_fmt, e.message ?: e.javaClass.simpleName)
            } finally {
                // a scan that was replaced by a newer one must not hide the newer scan's progress bar
                if (job === self) binding.loading.showIf(false)
            }
        }
    }

    /** [partial]: the walk is still going on, so the status line keeps counting and nothing is called "system" yet. */
    private fun show(volume: Volume, r: StorageScan.Result, partial: Boolean = false) {
        binding.legendBox.removeAllViews()
        binding.foldersBox.removeAllViews()
        binding.filesBox.removeAllViews()
        val used = (volume.total - volume.free).coerceAtLeast(0L)
        if (!partial) binding.tvStatus.text = getString(R.string.storage_scanned, r.files, Formatters.size(r.bytes))

        // the bar covers the used space; what the scan could not see (system, other apps' private data) is grey
        val whole = maxOf(used, r.bytes).coerceAtLeast(1L).toDouble()
        val segments = ArrayList<Pair<Int, Float>>()
        for (g in groups) {
            val bytes = g.kinds.sumOf { r.bytesByKind[it.ordinal] }
            if (bytes <= 0L) continue
            val count = g.kinds.sumOf { r.countByKind[it.ordinal] }
            val color = ContextCompat.getColor(this, Icons.color(g.icon))
            segments.add(color to (bytes / whole).toFloat())
            addRow(
                binding.legendBox, Icons.icon(g.icon), color, getString(g.labelRes),
                getString(R.string.storage_files_count, count), Formatters.size(bytes) + " • " + percent(bytes, whole), null
            )
        }
        val unseen = used - r.bytes
        if (unseen > 0L && !partial) {
            val color = ContextCompat.getColor(this, R.color.usage_system)
            segments.add(color to (unseen / whole).toFloat())
            addRow(
                binding.legendBox, R.drawable.ic_storage, color, getString(R.string.storage_system),
                getString(R.string.storage_system_hint), Formatters.size(unseen) + " • " + percent(unseen, whole), null
            )
        }
        binding.usageBar.setSegments(segments)

        // the disk map: the same top-level items as the folder list, each a box sized by its bytes
        val mapItems = r.biggestFolders.mapIndexed { index, (file, size) ->
            TreemapView.Item(
                label = file.name,
                detail = Formatters.size(size),
                value = size.toDouble(),
                color = mapColours[index % mapColours.size].toInt()
            )
        }
        binding.tvMapTitle.showIf(mapItems.isNotEmpty())
        binding.treemap.showIf(mapItems.isNotEmpty())
        binding.treemap.setItems(mapItems) { index ->
            val file = r.biggestFolders[index].first
            openInFiles(if (file.isDirectory) file.path else volume.root.path)
        }

        binding.tvFoldersTitle.showIf(r.biggestFolders.isNotEmpty())
        for ((file, size) in r.biggestFolders) {
            val kind = FileKinds.of(file.name, file.isDirectory)
            addRow(
                binding.foldersBox, Icons.icon(kind), ContextCompat.getColor(this, Icons.color(kind)), file.name,
                percent(size, whole) + " " + getString(R.string.storage_of_used), Formatters.size(size)
            ) { openInFiles(if (file.isDirectory) file.path else volume.root.path) }
        }

        binding.tvFilesTitle.showIf(r.biggestFiles.isNotEmpty())
        for (e in r.biggestFiles) {
            addRow(
                binding.filesBox, Icons.icon(e.kind), ContextCompat.getColor(this, Icons.color(e.kind)), e.name,
                e.localFileOrNull?.parent ?: "", Formatters.size(e.size)
            ) { openInFiles(e.localFileOrNull?.parent ?: volume.root.path) }
        }
    }

    private fun percent(part: Long, whole: Double): String =
        String.format(Locale.getDefault(), "%.0f%%", part * 100.0 / whole)

    private fun addRow(
        box: ViewGroup,
        icon: Int,
        tint: Int,
        name: String,
        sub: String,
        value: String,
        onClick: (() -> Unit)?
    ) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_usage_row, box, false)
        val iv = row.findViewById<ImageView>(R.id.ivRowIcon)
        iv.setImageResource(icon)
        iv.imageTintList = ColorStateList.valueOf(tint)
        row.findViewById<TextView>(R.id.tvRowName).text = name
        row.findViewById<TextView>(R.id.tvRowSub).text = sub
        row.findViewById<TextView>(R.id.tvRowValue).text = value
        val px = resources.displayMetrics.density
        fun dp(v: Int) = (v * px).toInt()
        iv.imageTintList = ColorStateList.valueOf(android.graphics.Color.WHITE)
        iv.background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            intArrayOf(androidx.core.graphics.ColorUtils.blendARGB(tint, android.graphics.Color.BLACK, 0.15f),
                androidx.core.graphics.ColorUtils.blendARGB(tint, android.graphics.Color.BLACK, 0.4f))
        ).apply { cornerRadius = 12 * px }
        iv.layoutParams = iv.layoutParams.apply { width = dp(40); height = dp(40) }
        iv.setPadding(dp(8), dp(8), dp(8), dp(8))
        Regex("(\\d+)%").find(value)?.groupValues?.get(1)?.toIntOrNull()?.let { percent ->
            val share = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
            share.max = 100
            share.progress = percent.coerceAtLeast(1)
            share.progressTintList = ColorStateList.valueOf(tint)
            share.progressBackgroundTintList = ColorStateList.valueOf(tint and 0x00FFFFFF or 0x33000000)
            val column = row.findViewById<TextView>(R.id.tvRowSub).parent as android.view.ViewGroup
            column.addView(share, android.widget.LinearLayout.LayoutParams(-1, dp(6)).apply { topMargin = dp(4) })
        }
        if (onClick != null) {
            row.setOnClickListener { onClick() }
        } else {
            row.isClickable = false
        }
        val ink = com.google.android.material.color.MaterialColors.getColor(row, com.google.android.material.R.attr.colorOnSurface)
        row.background = Effects.glass(tint, ink, 18 * px)
        if (onClick != null) Effects.press(row)
        (row.layoutParams as? android.view.ViewGroup.MarginLayoutParams)?.bottomMargin = dp(8)
        box.addView(row)
    }

    /** Back to the file manager, which opens [path]. */
    private fun openInFiles(path: String) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_PATH, path)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
    }

    private companion object {
        const val TOP = 15
    }

    /** Strong colours that stay readable under white text. */
    private val mapColours = longArrayOf(
        0xFF3B7DDD, 0xFF00936A, 0xFFD9742B, 0xFF8452D1, 0xFFCC3F63, 0xFF12889C,
        0xFF5F7F1D, 0xFFB44A30, 0xFF4F5DB3, 0xFFA07414, 0xFF2A7D4F, 0xFF8E4488)
}
