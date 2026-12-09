// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.ArrayAdapter
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityIndexSearchBinding
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.index.FileIndex
import com.example.explorerpro.index.IndexQuery
import com.example.explorerpro.index.IndexWalk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Searches the file names of the phone's storage through the index. A result opens its folder in the main screen.
 * The index is built on first use and can be rebuilt; the search itself is instant on a built index.
 */
class IndexSearchActivity : AppCompatActivity() {

    companion object {
        private const val WALK_LIMIT = 200_000
        private const val RESULT_LIMIT = 200
    }

    private lateinit var b: ActivityIndexSearchBinding
    private lateinit var fileIndex: FileIndex
    private lateinit var adapter: ArrayAdapter<String>
    private val labels = ArrayList<String>()
    private val hits = ArrayList<File>()
    private var searchJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityIndexSearchBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        fileIndex = FileIndex(this)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        b.lvResults.adapter = adapter
        b.lvResults.setOnItemClickListener { _, _, position, _ ->
            val folder = hits[position].parentFile ?: return@setOnItemClickListener
            startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_PATH, folder.path))
            finish()
        }
        b.btnRebuild.setOnClickListener { rebuild() }
        b.etQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = runSearch(s?.toString().orEmpty())
        })
        lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) { fileIndex.count() }
            if (count == 0L) rebuild() else showCount(count)
        }
    }

    private fun rebuild() {
        b.tvStatus.text = getString(R.string.index_status_building)
        lifecycleScope.launch {
            val written = withContext(Dispatchers.IO) {
                val files = IndexWalk.walk(Volumes.primaryRoot(), WALK_LIMIT) { it == "Android" }
                fileIndex.replaceAll(files)
            }
            showCount(written.toLong())
            runSearch(b.etQuery.text.toString())
        }
    }

    private fun showCount(count: Long) {
        b.tvStatus.text = if (count == 0L) getString(R.string.index_empty) else getString(R.string.index_status_count, count)
    }

    private fun runSearch(text: String) {
        searchJob?.cancel()
        val match = IndexQuery.toMatch(text)
        if (match == null) {
            labels.clear()
            hits.clear()
            adapter.notifyDataSetChanged()
            return
        }
        searchJob = lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) { fileIndex.search(match, RESULT_LIMIT) }
            labels.clear()
            hits.clear()
            for (f in found) {
                labels.add("${f.name}   —   ${f.parent ?: ""}")
                hits.add(f)
            }
            adapter.notifyDataSetChanged()
            b.tvStatus.text = if (found.isEmpty()) getString(R.string.index_no_results) else getString(R.string.index_found, found.size)
        }
    }

    override fun onDestroy() {
        fileIndex.close()
        super.onDestroy()
    }
}
