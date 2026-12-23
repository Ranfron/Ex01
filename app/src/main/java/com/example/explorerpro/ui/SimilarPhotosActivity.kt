// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.media.MediaScannerConnection
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivitySimilarBinding
import com.example.explorerpro.databinding.ItemSimilarGroupBinding
import com.example.explorerpro.databinding.ItemSimilarThumbBinding
import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.SimilarImages
import com.example.explorerpro.fs.TrashBin
import com.example.explorerpro.fs.Volumes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds pictures in DCIM and Pictures that look alike. Groups appear while the pictures are still being looked at. A picture
 * opens in the viewer; pictures can be selected and moved to the trash, but never every picture of a group.
 */
class SimilarPhotosActivity : AppCompatActivity() {

    companion object {
        /** A cap, so a phone with tens of thousands of pictures still finishes in reasonable time. The newest are taken. */
        private const val MAX_PICTURES = 3_000

        /** Pictures read at the same time. */
        private const val THREADS = 4

        /** Hashes of this run of the app, so coming back (or turning the phone) does not read every picture again. */
        private val hashCache = ConcurrentHashMap<String, Long>()
    }

    private lateinit var b: ActivitySimilarBinding
    private val adapter = GroupAdapter()
    private val grouper = SimilarImages.Grouper()
    private var groups: List<List<File>> = emptyList()
    private val selected = LinkedHashSet<String>() // paths
    private var scanning = true
    private var checked = 0
    private var total = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivitySimilarBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        b.rvGroups.layoutManager = LinearLayoutManager(this)
        b.rvGroups.adapter = adapter
        (b.rvGroups.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false // a group that grows must not flash
        b.btnTrash.setOnClickListener { confirmTrash() }
        scan()
    }

    override fun onResume() {
        super.onResume()
        refresh() // the viewer may have deleted or renamed pictures
    }

    private fun scan() {
        b.tvStatus.setText(R.string.scanning)
        lifecycleScope.launch {
            val (pictures, found) = withContext(Dispatchers.IO) { findPictures() }
            checked = pictures.size
            total = found
            b.progress.max = pictures.size.coerceAtLeast(1)
            var done = 0
            for (chunk in pictures.chunked(THREADS)) {
                val hashes = chunk.map { file -> async(Dispatchers.IO) { hashOf(file) } }.awaitAll()
                var changed = false
                chunk.forEachIndexed { i, file ->
                    val hash = hashes[i]
                    if (hash != null && grouper.add(file, hash)) changed = true
                }
                done += chunk.size
                if (changed) refresh()
                b.progress.setProgressCompat(done, true)
                b.tvStatus.text = getString(R.string.similar_progress, done, pictures.size, groups.size)
            }
            scanning = false
            b.progress.visibility = View.GONE
            refresh()
            showSummary()
        }
    }

    /** The pictures of DCIM and Pictures, newest first, and how many there are. Hidden folders (thumbnail caches, the trash) are left out. */
    private fun findPictures(): Pair<List<File>, Int> {
        val roots = listOf(File(Volumes.primaryRoot(), "DCIM"), File(Volumes.primaryRoot(), "Pictures"))
            .filter { it.isDirectory }
        val all = ArrayList<Pair<File, Long>>()
        for (root in roots) {
            val walk = root.walkTopDown().onEnter { it == root || !it.name.startsWith(".") }
            for (f in walk) {
                if (f.isFile && !f.name.startsWith(".") && FileKinds.of(f.name, false) == Kind.IMAGE) all.add(f to f.lastModified())
            }
        }
        all.sortByDescending { it.second }
        return all.take(MAX_PICTURES).map { it.first } to all.size
    }

    private fun hashOf(file: File): Long? {
        val key = file.path + "|" + file.length() + "|" + file.lastModified()
        hashCache[key]?.let { return it }
        val hash = runCatching { SimilarImages.hashOf(file) }.getOrNull() ?: return null
        hashCache[key] = hash
        return hash
    }

    /** Puts the groups on screen as they are now, without pictures that no longer exist. Only the rows that changed are redrawn. */
    private fun refresh() {
        val next = grouper.groups().map { group -> group.filter { it.exists() } }.filter { it.size > 1 }
        val old = groups
        groups = next
        for (i in 0 until minOf(old.size, next.size)) {
            if (old[i] != next[i]) adapter.notifyItemChanged(i)
        }
        if (next.size > old.size) adapter.notifyItemRangeInserted(old.size, next.size - old.size)
        else if (next.size < old.size) adapter.notifyItemRangeRemoved(next.size, old.size - next.size)
        updateBar()
        if (!scanning) showSummary()
    }

    private fun showSummary() {
        var text = if (groups.isEmpty()) getString(R.string.similar_none)
        else getString(R.string.similar_found, groups.size) + "\n" + getString(R.string.similar_hint)
        if (total > checked) text += "\n" + getString(R.string.similar_capped, checked, total)
        b.tvStatus.text = text
    }

    /** The button at the bottom: how many pictures are selected and how much space they take. */
    private fun updateBar() {
        if (selected.isNotEmpty()) selected.retainAll(groups.flatten().map { it.path }.toSet())
        b.btnTrash.showIf(selected.isNotEmpty())
        if (selected.isNotEmpty()) {
            val size = Formatters.size(selected.sumOf { File(it).length() })
            b.btnTrash.text = getString(R.string.similar_trash, selected.size, size)
        }
    }

    private fun confirmTrash() {
        val picked = selected.toSet()
        if (picked.isEmpty()) return
        // pictures that look alike are not always the same picture: one of each group always stays
        if (groups.any { group -> group.all { it.path in picked } }) {
            Toast.makeText(this, R.string.similar_keep_one, Toast.LENGTH_LONG).show()
            return
        }
        val size = Formatters.size(picked.sumOf { File(it).length() })
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.similar_trash_confirm, picked.size, size))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.similar_trash_yes) { _, _ -> moveToTrash(picked) }
            .show()
    }

    private fun moveToTrash(paths: Set<String>) {
        b.btnTrash.isEnabled = false
        lifecycleScope.launch {
            val moved = withContext(Dispatchers.IO) {
                val volumes = Volumes.list(applicationContext)
                paths.filter { path -> runCatching { TrashBin.moveToTrash(volumes, File(path)) }.getOrDefault(false) }
            }
            // so the gallery drops them too
            MediaScannerConnection.scanFile(applicationContext, moved.toTypedArray(), null, null)
            val message = if (moved.size == paths.size) getString(R.string.similar_trashed, moved.size)
            else getString(R.string.similar_trash_failed, paths.size - moved.size)
            Toast.makeText(this@SimilarPhotosActivity, message, Toast.LENGTH_LONG).show()
            selected.clear()
            b.btnTrash.isEnabled = true
            refresh()
        }
    }

    /** One group: a heading and its pictures side by side. */
    private inner class GroupAdapter : RecyclerView.Adapter<GroupAdapter.Holder>() {

        inner class Holder(val row: ItemSimilarGroupBinding) : RecyclerView.ViewHolder(row.root) {
            val thumbs = ThumbAdapter()

            init {
                row.rvThumbs.layoutManager = LinearLayoutManager(this@SimilarPhotosActivity, RecyclerView.HORIZONTAL, false)
                row.rvThumbs.adapter = thumbs
                row.rvThumbs.itemAnimator = null
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemSimilarGroupBinding.inflate(layoutInflater, parent, false))

        override fun getItemCount() = groups.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val group = groups[position]
            holder.row.tvGroup.text =
                getString(R.string.similar_group, group.size) + " • " + Formatters.size(group.sumOf { it.length() })
            holder.row.btnKeepBiggest.setOnClickListener {
                // only selects; nothing is removed until the button at the bottom is pressed and confirmed
                val keep = group.maxByOrNull { it.length() }
                group.forEach { if (it == keep) selected.remove(it.path) else selected.add(it.path) }
                holder.thumbs.show(group)
                updateBar()
            }
            holder.thumbs.show(group)
        }
    }

    private inner class ThumbAdapter : RecyclerView.Adapter<ThumbAdapter.Holder>() {

        private var files: List<File> = emptyList()

        fun show(next: List<File>) {
            files = next
            notifyDataSetChanged()
        }

        inner class Holder(val cell: ItemSimilarThumbBinding) : RecyclerView.ViewHolder(cell.root) {
            var job: Job? = null
            var path = ""

            fun mark() {
                val picked = path in selected
                cell.cbPick.isChecked = picked
                cell.ivThumb.alpha = if (picked) 0.5f else 1f
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            Holder(ItemSimilarThumbBinding.inflate(layoutInflater, parent, false))

        override fun getItemCount() = files.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val file = files[position]
            val cell = holder.cell
            holder.job?.cancel()
            holder.path = file.path
            val entry = Entry.of(file)
            val px = (resources.displayMetrics.density * 104).toInt()
            val cached = Thumbs.cached(Thumbs.key(entry, px))
            if (cached != null) {
                cell.ivThumb.setImageBitmap(cached)
            } else {
                cell.ivThumb.setImageResource(Icons.icon(Kind.IMAGE))
                holder.job = Thumbs.load(this@SimilarPhotosActivity, entry, px) { bitmap ->
                    if (holder.path == file.path) cell.ivThumb.setImageBitmap(bitmap)
                }
            }
            cell.ivThumb.contentDescription = file.name
            cell.tvThumbInfo.text = Formatters.size(entry.size)
            holder.mark()

            fun toggle() {
                if (!selected.remove(file.path)) selected.add(file.path)
                holder.mark()
                updateBar()
            }
            cell.cbPick.setOnClickListener { toggle() }
            cell.ivThumb.setOnLongClickListener { toggle(); true }
            cell.ivThumb.setOnClickListener { ImageViewerActivity.start(this@SimilarPhotosActivity, file, files) }
        }

        override fun onViewRecycled(holder: Holder) {
            holder.job?.cancel()
        }
    }
}
