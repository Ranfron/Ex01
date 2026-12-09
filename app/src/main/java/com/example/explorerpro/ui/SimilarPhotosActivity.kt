// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivitySimilarBinding
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.SimilarImages
import com.example.explorerpro.fs.Volumes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Finds pictures in DCIM and Pictures that look alike, and shows each group. A group opens in the viewer. */
class SimilarPhotosActivity : AppCompatActivity() {

    companion object {
        /** A cap, so a phone with tens of thousands of pictures still finishes in reasonable time. */
        private const val MAX_PICTURES = 3_000
    }

    private lateinit var b: ActivitySimilarBinding
    private val rows = mutableListOf<Row>()
    private val adapter = RowAdapter(rows)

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
        scan()
    }

    private fun scan() {
        val roots = listOf(File(Volumes.primaryRoot(), "DCIM"), File(Volumes.primaryRoot(), "Pictures"))
            .filter { it.isDirectory }
        b.tvStatus.visibility = View.VISIBLE
        lifecycleScope.launch {
            val groups = withContext(Dispatchers.IO) {
                val pictures = roots.asSequence()
                    .flatMap { root -> root.walkTopDown().filter { it.isFile && FileKinds.of(it.name, false) == Kind.IMAGE } }
                    .take(MAX_PICTURES)
                    .toList()
                val hashes = ArrayList<Pair<File, Long>>()
                pictures.forEachIndexed { i, file ->
                    SimilarImages.hashOf(file)?.let { hashes.add(file to it) }
                    if (i % 20 == 0) {
                        withContext(Dispatchers.Main) {
                            b.tvStatus.text = getString(R.string.similar_scanning, i + 1)
                        }
                    }
                }
                SimilarImages.groups(hashes)
            }
            b.tvStatus.text = if (groups.isEmpty()) {
                getString(R.string.similar_none)
            } else {
                getString(R.string.similar_found, groups.size)
            }
            rows.clear()
            groups.forEach { group ->
                rows += Row(
                    icon = Icons.icon(Kind.IMAGE),
                    title = getString(R.string.similar_group, group.size),
                    subtitle = group.joinToString(", ") { it.name },
                    onTap = { ImageViewerActivity.start(this@SimilarPhotosActivity, group.first(), group) },
                    onLong = {}
                )
            }
            adapter.notifyDataSetChanged()
        }
    }
}
