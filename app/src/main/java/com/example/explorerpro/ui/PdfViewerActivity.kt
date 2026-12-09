// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityPdfViewerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** A simple PDF reader: the pages are drawn one below the other, only the visible ones are rendered. */
class PdfViewerActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATH = "path"

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, PdfViewerActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    private lateinit var binding: ActivityPdfViewerBinding
    private var descriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var closed = false
    private val lock = Any()
    private val executor = Executors.newSingleThreadExecutor() // PdfRenderer handles one page at a time
    private val renderThread = executor.asCoroutineDispatcher()
    private var pageWidth = 1080

    private val cache = object : LruCache<Int, Bitmap>(((Runtime.getRuntime().maxMemory() / 1024L) / 6L).toInt()) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount / 1024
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
        val pageCount: Int = try {
            val pfd = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
            descriptor = pfd
            val r = PdfRenderer(pfd)
            renderer = r
            r.pageCount
        } catch (_: Exception) {
            Toast.makeText(this, R.string.pdf_failed, Toast.LENGTH_LONG).show()
            finish()
            return
        }

        binding = ActivityPdfViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        binding.toolbar.title = File(path).name
        binding.toolbar.setNavigationOnClickListener { finish() }

        pageWidth = minOf(1600, resources.displayMetrics.widthPixels)
        val manager = LinearLayoutManager(this)
        binding.rvPages.layoutManager = manager
        binding.rvPages.adapter = PageAdapter(pageCount)
        binding.rvPages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val first = manager.findFirstVisibleItemPosition()
                if (first >= 0) binding.toolbar.subtitle = getString(R.string.viewer_position, first + 1, pageCount)
            }
        })
        binding.toolbar.subtitle = getString(R.string.viewer_position, 1, pageCount)
    }

    /** Draws one page at the screen width. Runs on the single render thread. */
    private fun render(index: Int): Bitmap? = synchronized(lock) {
        val r = renderer
        if (closed || r == null) {
            null
        } else {
            val page = r.openPage(index)
            try {
                val w = pageWidth
                val h = maxOf(1, (w.toFloat() * page.height / page.width).toInt())
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            } finally {
                page.close()
            }
        }
    }

    override fun onDestroy() {
        synchronized(lock) {
            closed = true
            try {
                renderer?.close()
                descriptor?.close()
            } catch (_: Exception) {
                // already closed
            }
        }
        executor.shutdown()
        super.onDestroy()
    }

    private inner class PageHolder(val image: ImageView) : RecyclerView.ViewHolder(image) {
        var job: Job? = null
        var page = -1
    }

    private inner class PageAdapter(private val count: Int) : RecyclerView.Adapter<PageHolder>() {

        override fun getItemCount(): Int = count

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val image = ImageView(parent.context)
            val params = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            params.bottomMargin = (8 * resources.displayMetrics.density).toInt()
            image.layoutParams = params
            image.adjustViewBounds = true
            image.setBackgroundColor(Color.WHITE)
            return PageHolder(image)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            holder.job?.cancel()
            holder.page = position
            val cached = cache.get(position)
            if (cached != null) {
                holder.image.minimumHeight = 0
                holder.image.setImageBitmap(cached)
                return
            }
            holder.image.setImageDrawable(null)
            holder.image.minimumHeight = (pageWidth * 1.4f).toInt() // a page-sized gap while it is drawn
            holder.job = lifecycleScope.launch {
                val bitmap = withContext(renderThread) { render(position) }
                if (bitmap != null) {
                    cache.put(position, bitmap)
                    if (holder.page == position) {
                        holder.image.minimumHeight = 0
                        holder.image.setImageBitmap(bitmap)
                    }
                }
            }
        }

        override fun onViewRecycled(holder: PageHolder) {
            holder.job?.cancel()
            holder.job = null
            super.onViewRecycled(holder)
        }
    }
}
