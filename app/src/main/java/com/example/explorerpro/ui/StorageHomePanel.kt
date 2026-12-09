// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.res.ColorStateList
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.widget.ImageViewCompat
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.Category
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.StorageScan
import com.example.explorerpro.fs.StorageSnapshot
import com.example.explorerpro.fs.StorageSnapshots
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.util.AllFiles
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The storage summary at the top of the navigation drawer. The bar shows how the used space splits by file
 * type, and each tile opens its category. The numbers come from the last count, saved between launches.
 * The drawer counts again when the last count is more than six hours old, and never twice at once.
 */
class StorageHomePanel(
    private val activity: AppCompatActivity,
    root: View,
    private val onCategory: (Category) -> Unit
) {

    private class Group(val label: Int, val kind: Kind, val kinds: List<Kind>, val category: Category)

    private class Tile(val group: Group, val size: TextView, val count: TextView)

    private val groups = listOf(
        Group(R.string.cat_images, Kind.IMAGE, listOf(Kind.IMAGE), Category.IMAGES),
        Group(R.string.cat_videos, Kind.VIDEO, listOf(Kind.VIDEO), Category.VIDEOS),
        Group(R.string.cat_audio, Kind.AUDIO, listOf(Kind.AUDIO), Category.AUDIO),
        Group(R.string.cat_docs, Kind.DOC, listOf(Kind.PDF, Kind.DOC, Kind.TEXT), Category.DOCS),
        Group(R.string.cat_archives, Kind.ARCHIVE, listOf(Kind.ARCHIVE), Category.ARCHIVES),
        Group(R.string.cat_apks, Kind.APK, listOf(Kind.APK), Category.APKS)
    )

    private val usedText: TextView = root.findViewById(R.id.tvHomeUsed)
    private val bar: UsageBarView = root.findViewById(R.id.barHomeUsage)
    private val status: TextView = root.findViewById(R.id.tvHomeStatus)
    private val recount: View = root.findViewById(R.id.btnHomeRescan)
    private val tiles = ArrayList<Tile>()

    init {
        val rowTop: LinearLayout = root.findViewById(R.id.homeRowTop)
        val rowBottom: LinearLayout = root.findViewById(R.id.homeRowBottom)
        val inflater = LayoutInflater.from(activity)
        groups.forEachIndexed { index, group ->
            val row = if (index < 3) rowTop else rowBottom
            val tile = inflater.inflate(R.layout.item_home_tile, row, false)
            row.addView(
                tile,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    val m = dp(4)
                    setMargins(m, 0, m, 0)
                }
            )
            val color = ContextCompat.getColor(activity, Icons.color(group.kind))
            val icon: ImageView = tile.findViewById(R.id.ivTileIcon)
            icon.setImageResource(Icons.icon(group.kind))
            ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(color))
            ViewCompat.setBackgroundTintList(
                tile, ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, 0x1F))
            )
            tile.findViewById<TextView>(R.id.tvTileTitle).setText(group.label)
            tile.setOnClickListener { onCategory(group.category) }
            tile.contentDescription = activity.getString(R.string.home_tile_open, activity.getString(group.label))
            tiles += Tile(group, tile.findViewById(R.id.tvTileSize), tile.findViewById(R.id.tvTileCount))
        }
        recount.setOnClickListener { refresh(force = true) }
        show(StorageSnapshots.load(activity))
    }

    /** Counts the main storage in the background, unless a recent count is saved and [force] is off. */
    fun refresh(force: Boolean) {
        val saved = StorageSnapshots.load(activity)
        show(saved)
        val stale = saved == null || System.currentTimeMillis() - saved.scannedAt > MAX_AGE_MS
        if (!force && !stale) return
        if (!counting.compareAndSet(false, true)) return
        setCounting(true)
        activity.lifecycleScope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val root = Volumes.primaryRoot()
                    val scanned = StorageScan.scan(root, 1) { files, bytes ->
                        activity.runOnUiThread {
                            status.text = activity.getString(R.string.storage_scanning, files, Formatters.size(bytes))
                        }
                    }
                    StorageSnapshots.fromScan(root, scanned).also { StorageSnapshots.save(activity, it) }
                }
            }
            counting.set(false)
            setCounting(false)
            result.onSuccess { show(it) }.onFailure {
                show(StorageSnapshots.load(activity))
                status.setText(R.string.home_scan_failed)
            }
        }
    }

    private fun show(snap: StorageSnapshot?) {
        if (snap == null) {
            usedText.setText(R.string.home_not_counted)
            bar.setSegments(emptyList())
            tiles.forEach {
                it.size.text = "–"
                it.count.text = ""
            }
            status.text = if (AllFiles.granted(activity)) "" else activity.getString(R.string.home_need_access)
            return
        }
        usedText.text = activity.getString(
            R.string.storage_used_of, Formatters.size(snap.used), Formatters.size(snap.total)
        )

        // The bar: one segment per file type, then "other", then the part the scan could not see.
        val whole = snap.used.coerceAtLeast(1L).toFloat()
        val segments = ArrayList<Pair<Int, Float>>()
        for (group in groups) {
            val bytes = group.kinds.sumOf { snap.bytesByKind[it.ordinal] }
            if (bytes > 0) segments += ContextCompat.getColor(activity, Icons.color(group.kind)) to bytes / whole
        }
        val other = snap.bytesByKind[Kind.OTHER.ordinal] + snap.bytesByKind[Kind.FOLDER.ordinal]
        if (other > 0) segments += ContextCompat.getColor(activity, Icons.color(Kind.OTHER)) to other / whole
        val unseen = (snap.used - snap.bytesByKind.sum()).coerceAtLeast(0L)
        if (unseen > 0) {
            val grey = MaterialColors.getColor(bar, com.google.android.material.R.attr.colorOutlineVariant)
            segments += grey to unseen / whole
        }
        bar.setSegments(segments)

        for (tile in tiles) {
            val bytes = tile.group.kinds.sumOf { snap.bytesByKind[it.ordinal] }
            val files = tile.group.kinds.sumOf { snap.countByKind[it.ordinal] }
            tile.size.text = Formatters.size(bytes)
            tile.count.text = activity.getString(R.string.storage_files_count, files)
        }

        status.text = if (!AllFiles.granted(activity)) {
            activity.getString(R.string.home_need_access)
        } else {
            val ago = DateUtils.getRelativeTimeSpanString(
                snap.scannedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
            )
            activity.getString(R.string.home_counted, ago.toString())
        }
    }

    private fun setCounting(on: Boolean) {
        recount.isEnabled = !on
        if (on) status.setText(R.string.scanning)
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()

    private companion object {
        /** Only one count may run at a time, across every drawer that is open. */
        val counting = AtomicBoolean(false)
        const val MAX_AGE_MS = 6L * 60 * 60 * 1000
    }
}
