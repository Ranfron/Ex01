// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.ClipboardManager
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.view.KeyEvent
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityPdfViewerBinding
import com.example.explorerpro.text.PdfBoxText
import com.example.explorerpro.text.PageText
import com.example.explorerpro.util.Prefs
import kotlinx.coroutines.Dispatchers
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * A PDF reader: the pages are drawn one below the other and only the visible ones are rendered. Pinch, double-tap or the
 * menu zoom in (up to 5 times), one finger moves around, "Go to page" jumps. Every page has its true height from the start,
 * so the list does not jump while it is scrolled; when the zoom changes, the pages are drawn again at the new width.
 */
class PdfViewerActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATH = "path"

        /** No page is drawn wider than this, however far the zoom goes. */
        private const val MAX_RENDER_WIDTH = 4096

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, PdfViewerActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    /** A drawn page, the width it was drawn at, and its height / width. */
    private class Rendered(val bitmap: Bitmap, val width: Int, val ratio: Float)

    private lateinit var binding: ActivityPdfViewerBinding
    private lateinit var manager: LinearLayoutManager
    private lateinit var adapter: PageAdapter
    private var descriptor: ParcelFileDescriptor? = null
    private var renderer: PdfRenderer? = null
    private var closed = false
    private val lock = Any()
    private val executor = Executors.newSingleThreadExecutor() // PdfRenderer handles one page at a time
    private val renderThread = executor.asCoroutineDispatcher()

    private var filePath = ""
    private var night = false

    // sharp parts of the pages on screen, drawn again when the page is zoomed in
    private var tileGeneration = 0
    private val tileTask = Runnable { updateTiles() }

    // search (Android 15 and newer can find the words in a page)
    private class Match(val page: Int, val rects: List<RectF>)

    private var matches: List<Match> = emptyList()
    private var matchIndex = -1
    private var searchWords = ""
    private var highlightMap: Map<Int, List<RectF>> = emptyMap()
    private var searchJob: Job? = null

    /** Light and dark swapped: white paper becomes black, black text white. */
    private val nightFilter = ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
    private val gapPx: Int get() = (8 * resources.displayMetrics.density).toInt()

    private var pageCount = 0
    private var ratios = FloatArray(0) // height / width of every page

    private val cacheBytes = Runtime.getRuntime().maxMemory() / 4L

    /** One drawn page may not have more pixels than this (a quarter of the cache is 8 bytes per pixel, at most 12 million). */
    private val maxPixels = minOf(12_000_000L, cacheBytes / 8L)

    private val cache = object : LruCache<Int, Rendered>((cacheBytes / 1024L).toInt().coerceAtLeast(1024)) {
        override fun sizeOf(key: Int, value: Rendered): Int = value.bitmap.byteCount / 1024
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
        val firstRatio: Float = try {
            val pfd = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
            descriptor = pfd
            val r = PdfRenderer(pfd)
            renderer = r
            pageCount = r.pageCount
            val page = r.openPage(0)
            try {
                page.height.toFloat() / maxOf(1, page.width)
            } finally {
                page.close()
            }
        } catch (_: Exception) {
            Toast.makeText(this, R.string.pdf_failed, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        ratios = FloatArray(pageCount) { firstRatio }
        filePath = path
        night = Prefs.readerNight(this)

        binding = ActivityPdfViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        binding.toolbar.title = File(path).name
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.inflateMenu(R.menu.menu_pdf)
        binding.toolbar.setOnMenuItemClickListener { onMenu(it.itemId) }
        binding.toolbar.menu.findItem(R.id.actPdfNight)?.isChecked = night
        val awake = Prefs.readerAwake(this)
        binding.toolbar.menu.findItem(R.id.actPdfAwake)?.isChecked = awake
        keepAwake(awake)

        manager = LinearLayoutManager(this)
        adapter = PageAdapter()
        binding.rvPages.layoutManager = manager
        binding.rvPages.adapter = adapter
        binding.rvPages.setItemViewCacheSize(2)
        binding.rvPages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                updatePosition()
                binding.fastScroller.onSourceScrolled()
            }

            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) scheduleTiles()
            }
        })
        binding.fastScroller.source = pageScrollSource()
        binding.btnSelCopy.setOnClickListener { copySelection() }
        binding.btnSelShare.setOnClickListener { shareSelection() }
        binding.btnSelAll.setOnClickListener { selectWholePage() }
        binding.btnSelDone.setOnClickListener { clearSelection() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (selPage >= 0) {
                    clearSelection() // the first Back only ends the selection
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        binding.zoom.itemHeight = { position, width -> ZoomMath.pageHeight(width, ratios[position]) }
        binding.zoom.onZoomCommitted = {
            keepPlace { adapter.notifyDataSetChanged() }
            updatePosition()
            binding.fastScroller.onSourceScrolled()
            scheduleTiles()
        }
        binding.zoom.onSettled = { scheduleTiles() }
        updatePosition()
        learnPageShapes(firstRatio)

        // back where the reader stopped last time
        val saved = ReadingMemory.numbers(Prefs.readingPlace(this, path))
        if (saved.size >= 3) binding.zoom.post { restorePlace(saved[0].toInt(), saved[1], saved[2]) }
    }

    /** The handle of the fast scroller: its length is the whole list, worked out from the shapes of the pages. */
    private fun pageScrollSource() = object : FastScroller.Source {
        override fun range(): Long = ZoomMath.totalHeight(ratios, binding.zoom.contentWidth, gapPx)

        override fun offset(): Long {
            val position = manager.findFirstVisibleItemPosition()
            if (position < 0) return 0L
            val top = manager.findViewByPosition(position)?.top ?: 0
            return ZoomMath.scrollOffset(ratios, binding.zoom.contentWidth, gapPx, position, top)
        }

        override fun extent(): Long = binding.rvPages.height.toLong()

        override fun scrollToFraction(fraction: Float) {
            val room = maxOf(0L, range() - extent())
            val (page, inPage) = ZoomMath.locate(ratios, binding.zoom.contentWidth, gapPx, (fraction * room).toLong())
            manager.scrollToPositionWithOffset(page, -inPage)
        }

        override fun label(fraction: Float): String {
            val room = maxOf(0L, range() - extent())
            val (page, _) = ZoomMath.locate(ratios, binding.zoom.contentWidth, gapPx, (fraction * room).toLong())
            return getString(R.string.viewer_position, ZoomMath.pageNumber(page, pageCount), pageCount)
        }
    }

    private fun restorePlace(page: Int, zoom: Float, fraction: Float) {
        binding.zoom.restoreZoom(zoom)
        val position = ZoomMath.pageNumber(page - 1, pageCount) - 1
        val height = ZoomMath.pageHeight(binding.zoom.contentWidth, ratios[position])
        manager.scrollToPositionWithOffset(position, -(fraction.coerceIn(0f, 1f) * height).toInt())
        updatePosition()
        scheduleTiles()
    }

    /** Notes the page, the zoom and how far into the page the reader is. */
    private fun savePlace() {
        if (filePath.isEmpty() || !::manager.isInitialized) return
        val position = manager.findFirstVisibleItemPosition()
        if (position < 0) return
        val view = manager.findViewByPosition(position)
        val fraction = if (view != null && view.height > 0) (-view.top).coerceAtLeast(0).toFloat() / view.height else 0f
        Prefs.setReadingPlace(this, filePath, ReadingMemory.encode((position + 1).toFloat(), binding.zoom.zoom, fraction))
    }

    override fun onPause() {
        savePlace()
        super.onPause()
    }

    private fun keepAwake(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Keyboard, remote or Bluetooth keys: page up / down, space, arrows, home / end, + / - to zoom, 0 to fit. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!::binding.isInitialized) return super.onKeyDown(keyCode, event)
        val screen = binding.rvPages.height
        when (keyCode) {
            KeyEvent.KEYCODE_PAGE_DOWN -> binding.rvPages.smoothScrollBy(0, screen * 9 / 10)
            KeyEvent.KEYCODE_PAGE_UP -> binding.rvPages.smoothScrollBy(0, -screen * 9 / 10)
            KeyEvent.KEYCODE_SPACE -> binding.rvPages.smoothScrollBy(0, if (event.isShiftPressed) -screen * 9 / 10 else screen * 9 / 10)
            KeyEvent.KEYCODE_DPAD_DOWN -> binding.rvPages.smoothScrollBy(0, screen / 6)
            KeyEvent.KEYCODE_DPAD_UP -> binding.rvPages.smoothScrollBy(0, -screen / 6)
            KeyEvent.KEYCODE_MOVE_HOME -> goTo(1)
            KeyEvent.KEYCODE_MOVE_END -> goTo(pageCount)
            KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_NUMPAD_ADD -> binding.zoom.zoomIn()
            KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> binding.zoom.zoomOut()
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> binding.zoom.fit()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    private fun onMenu(id: Int): Boolean {
        when (id) {
            R.id.actPdfZoomIn -> binding.zoom.zoomIn()
            R.id.actPdfZoomOut -> binding.zoom.zoomOut()
            R.id.actPdfFit -> binding.zoom.fit()
            R.id.actPdfSearch -> Dialogs.input(this, R.string.pdf_search, searchWords) { search(it) }
            R.id.actPdfNext -> goToMatch(matchIndex + 1)
            R.id.actPdfPrev -> goToMatch(matchIndex - 1)
            R.id.actPdfNight -> {
                night = !night
                Prefs.setReaderNight(this, night)
                binding.toolbar.menu.findItem(R.id.actPdfNight)?.isChecked = night
                adapter.notifyDataSetChanged()
            }
            R.id.actPdfAwake -> {
                val on = !Prefs.readerAwake(this)
                Prefs.setReaderAwake(this, on)
                binding.toolbar.menu.findItem(R.id.actPdfAwake)?.isChecked = on
                keepAwake(on)
            }
            R.id.actPdfGoto -> Dialogs.input(this, R.string.pdf_goto, currentPage().toString()) { text ->
                text.trim().toIntOrNull()?.let { goTo(it) }
            }
            else -> return false
        }
        return true
    }

    /** The page under the middle of the screen (1-based). */
    private fun currentPage(): Int {
        val list = binding.rvPages
        val under = list.findChildViewUnder(list.width / 2f, list.height / 2f)
        val position = if (under != null) list.getChildAdapterPosition(under) else manager.findFirstVisibleItemPosition()
        return ZoomMath.pageNumber(position, pageCount)
    }

    private fun goTo(page: Int) {
        val position = ZoomMath.pageNumber(page - 1, pageCount) - 1
        manager.scrollToPositionWithOffset(position, 0)
    }

    private fun updatePosition() {
        var text = getString(R.string.viewer_position, currentPage(), pageCount)
        val zoom = binding.zoom.zoom
        if (zoom > 1.01f) text += "  ·  ${(zoom * 100).toInt()}%"
        if (matches.isNotEmpty() && matchIndex >= 0) text += "  ·  " + getString(R.string.pdf_match_of, matchIndex + 1, matches.size)
        binding.toolbar.subtitle = text
    }

    /** Keeps the first visible page where it is on screen while the pages change their size or the way they are drawn. */
    private inline fun keepPlace(change: () -> Unit) {
        val position = manager.findFirstVisibleItemPosition()
        val top = if (position >= 0) manager.findViewByPosition(position)?.top ?: 0 else 0
        change()
        if (position >= 0) manager.scrollToPositionWithOffset(position, top)
    }

    /**
     * Pages of one PDF can differ in shape. Their true shapes are read in the background (between the drawing jobs, on the
     * same thread); the list is then updated once, in place, if any page turned out to be different from the first.
     */
    private fun learnPageShapes(first: Float) {
        lifecycleScope.launch(renderThread) {
            var differs = false
            for (i in 1 until pageCount) {
                val ratio = pageRatio(i) ?: return@launch
                ratios[i] = ratio
                if (abs(ratio - first) > 0.005f) differs = true
                if (i % 20 == 0) yield() // let the pages that are waiting be drawn first
            }
            if (differs) withContext(Dispatchers.Main) { keepPlace { adapter.notifyDataSetChanged() } }
        }
    }

    private fun pageRatio(index: Int): Float? = synchronized(lock) {
        val r = renderer
        if (closed || r == null) {
            null
        } else {
            val page = r.openPage(index)
            try {
                page.height.toFloat() / maxOf(1, page.width)
            } finally {
                page.close()
            }
        }
    }

    /** Draws one page [width] pixels wide (less when that would be too many pixels). Runs on the single render thread. */
    private fun render(index: Int, width: Int): Rendered? = synchronized(lock) {
        val r = renderer
        if (closed || r == null) {
            null
        } else {
            val page = r.openPage(index)
            try {
                val ratio = page.height.toFloat() / maxOf(1, page.width)
                val w = ZoomMath.renderWidth(width, ratio, maxPixels)
                val h = ZoomMath.pageHeight(w, ratio)
                try {
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    Rendered(bitmap, w, ratio)
                } catch (_: OutOfMemoryError) {
                    cache.evictAll() // too much zoom for this phone: free what is kept, the page stays as it was
                    null
                }
            } finally {
                page.close()
            }
        }
    }

    // ── sharp parts of zoomed pages ─────────────────────────────────────────────────────────────────────────

    private fun scheduleTiles() {
        binding.rvPages.removeCallbacks(tileTask)
        binding.rvPages.postDelayed(tileTask, 220L) // a moment after everything stopped moving
    }

    /**
     * Zoomed in, a page that is drawn as one picture is soft (it cannot have more pixels than the memory allows). So for the part
     * of every page that is on screen, a second picture is drawn at one pixel per screen pixel and laid over the first. Only
     * what is visible (plus a margin) is drawn, so it never needs much memory, however far the zoom goes.
     */
    private fun updateTiles() {
        if (isFinishing || !::binding.isInitialized) return
        val zoom = binding.zoom
        val list = binding.rvPages
        val generation = ++tileGeneration
        val zoomNow = zoom.zoom
        for (i in 0 until list.childCount) {
            val child = list.getChildAt(i)
            val holder = list.getChildViewHolder(child) as? PageHolder ?: continue
            if (zoomNow < 1.3f) {
                holder.tileJob?.cancel()
                holder.image.clearTile()
                continue
            }
            val w = child.width.toFloat()
            val h = child.height.toFloat()
            val seen = ZoomMath.visiblePart(zoom.panOffset, zoom.width.toFloat(), w, child.top.toFloat(), h, list.height.toFloat()) ?: continue
            val have = holder.image.tilePart
            if (have != null && ZoomMath.covers(have, seen)) continue
            val part = ZoomMath.withMargin(seen, w, h)
            val page = holder.page
            holder.tileJob?.cancel()
            holder.tileJob = lifecycleScope.launch {
                val (bw, bh) = ZoomMath.tileSize(part[2] - part[0], part[3] - part[1], maxPixels)
                val bitmap = withContext(renderThread) {
                    renderRegion(page, part[0] / w, part[1] / h, part[2] / w, part[3] / h, bw, bh)
                }
                if (bitmap != null && generation == tileGeneration && holder.page == page && abs(zoom.zoom - zoomNow) < 0.001f) {
                    holder.image.setTile(bitmap, RectF(part[0], part[1], part[2], part[3]))
                }
            }
        }
    }

    /** Draws the part of a page between the given fractions (0 to 1) of its width and height into a bitmap of [bw] x [bh]. */
    private fun renderRegion(index: Int, fx0: Float, fy0: Float, fx1: Float, fy1: Float, bw: Int, bh: Int): Bitmap? = synchronized(lock) {
        val r = renderer
        if (closed || r == null) {
            null
        } else {
            val page = r.openPage(index)
            try {
                val left = fx0 * page.width
                val top = fy0 * page.height
                val regionW = (fx1 - fx0) * page.width
                val regionH = (fy1 - fy0) * page.height
                if (regionW <= 0f || regionH <= 0f) {
                    null
                } else {
                    // page points -> bitmap pixels: the part starts at the corner and is stretched to fill the bitmap
                    val transform = Matrix()
                    transform.postTranslate(-left, -top)
                    transform.postScale(bw / regionW, bh / regionH)
                    try {
                        val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmap
                    } catch (_: OutOfMemoryError) {
                        null
                    }
                }
            } finally {
                page.close()
            }
        }
    }

    // ── text: select, copy, search ──────────────────────────────────────────────────────────────────────────

    private val textExecutor = Executors.newSingleThreadExecutor() // PDFBox has its own thread, apart from the one that draws
    private val textThread = textExecutor.asCoroutineDispatcher()
    private var textDoc: PDDocument? = null
    private val pageTexts = LruCache<Int, PageText>(24)

    private var selPage = -1
    private var selStart = -1
    private var selEnd = -1
    private var anchorStart = -1
    private var anchorEnd = -1
    private var selText: PageText? = null
    private var selBoxes: List<RectF> = emptyList()
    private var pendingDrag: FloatArray? = null
    private var dragging = false
    private var selectionJob: Job? = null

    /** The text of a page with the place of every letter; null when it cannot be read. The first call opens the PDF for PDFBox. */
    private suspend fun pageText(page: Int): PageText? = withContext(textThread) {
        val cached = pageTexts.get(page)
        if (cached != null) {
            cached
        } else {
            try {
                var doc = textDoc
                if (doc == null) {
                    PdfBoxText.init(applicationContext)
                    doc = PdfBoxText.open(File(filePath))
                    textDoc = doc
                }
                val text = PdfBoxText.extract(doc, page)
                pageTexts.put(page, text)
                text
            } catch (_: Throwable) {
                null // a PDF that cannot be read for text (damaged, protected): no selection, no search
            }
        }
    }

    /** A long press on a page: the word under the finger is selected; dragging makes the selection longer (within the page). */
    private fun beginSelection(page: Int, fx: Float, fy: Float) {
        selectionJob?.cancel()
        selPage = page
        selStart = -1
        selEnd = -1
        selText = null
        pendingDrag = null
        dragging = true
        selBoxes = emptyList()
        paintSelection()
        binding.selectionBar.visibility = View.GONE
        selectionJob = lifecycleScope.launch {
            val text = pageText(page)
            if (text == null || text.isEmpty) {
                Toast.makeText(this@PdfViewerActivity, R.string.sel_no_text, Toast.LENGTH_SHORT).show()
                selPage = -1
                return@launch
            }
            val i = text.indexAt(fx * text.width, fy * text.height)
            if (i < 0) {
                selPage = -1 // the finger was on empty paper
                return@launch
            }
            val word = text.wordRange(i)
            selText = text
            anchorStart = word.first
            anchorEnd = word.last
            selStart = word.first
            selEnd = word.last
            binding.rvPages.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            val drag = pendingDrag
            if (drag != null) extendSelection(page, drag[0], drag[1]) else showSelection()
            if (!dragging) binding.selectionBar.visibility = View.VISIBLE // the finger had already lifted
        }
    }

    /** The finger moves on: the selection reaches the letter nearest to it. */
    private fun extendSelection(page: Int, fx: Float, fy: Float) {
        if (page != selPage) return
        val text = selText
        if (text == null) {
            pendingDrag = floatArrayOf(fx, fy) // the text of the page is still being read
            return
        }
        val i = text.nearest(fx * text.width, fy * text.height)
        if (i < 0) return
        selStart = minOf(anchorStart, i)
        selEnd = maxOf(anchorEnd, i)
        showSelection()
    }

    private fun endDrag() {
        dragging = false
        if (selStart >= 0) binding.selectionBar.visibility = View.VISIBLE
    }

    private fun showSelection() {
        val text = selText ?: return
        if (selStart < 0 || selEnd < selStart) return
        selBoxes = text.boxesFor(selStart..selEnd).map { RectF(it.left, it.top, it.right, it.bottom) }
        paintSelection()
    }

    /** Gives the page that has the selection its colour, and takes it from the others. */
    private fun paintSelection() {
        val list = binding.rvPages
        for (i in 0 until list.childCount) {
            val holder = list.getChildViewHolder(list.getChildAt(i)) as? PageHolder ?: continue
            holder.image.selection = if (holder.page == selPage) selBoxes else emptyList()
        }
    }

    private fun clearSelection() {
        selectionJob?.cancel()
        selPage = -1
        selStart = -1
        selEnd = -1
        selText = null
        selBoxes = emptyList()
        pendingDrag = null
        dragging = false
        binding.selectionBar.visibility = View.GONE
        paintSelection()
    }

    private fun selectedText(): String? {
        val text = selText ?: return null
        if (selStart < 0 || selEnd < selStart) return null
        return text.textOf(selStart..selEnd)
    }

    private fun copySelection() {
        val text = selectedText() ?: return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(File(filePath).name, text))
        Toast.makeText(this, R.string.sel_copied, Toast.LENGTH_SHORT).show()
    }

    private fun shareSelection() {
        val text = selectedText() ?: return
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
    }

    private fun selectWholePage() {
        val text = selText ?: return
        val all = text.allRange() ?: return
        anchorStart = all.first
        anchorEnd = all.last
        selStart = all.first
        selEnd = all.last
        showSelection()
    }

    // ── search ──────────────────────────────────────────────────────────────────────────────────────────────

    /** Finds [text] on every page, reading the text of the pages one after the other (it is kept, so the next search is quick). */
    private fun search(text: String) {
        searchJob?.cancel()
        val words = text.trim()
        searchWords = words
        if (words.isEmpty()) {
            clearSearch()
            return
        }
        searchJob = lifecycleScope.launch {
            val found = ArrayList<Match>()
            for (i in 0 until pageCount) {
                if (i % 5 == 0) binding.toolbar.subtitle = getString(R.string.pdf_searching_progress, i + 1, pageCount)
                val page = pageText(i) ?: continue
                for (range in page.find(words)) {
                    found.add(Match(i, page.boxesFor(range).map { RectF(it.left, it.top, it.right, it.bottom) }))
                }
            }
            matches = found
            matchIndex = -1
            val map = HashMap<Int, MutableList<RectF>>()
            for (m in found) map.getOrPut(m.page) { ArrayList() }.addAll(m.rects)
            highlightMap = map
            val hasMatches = found.isNotEmpty()
            binding.toolbar.menu.findItem(R.id.actPdfNext)?.isVisible = hasMatches
            binding.toolbar.menu.findItem(R.id.actPdfPrev)?.isVisible = hasMatches
            keepPlace { adapter.notifyDataSetChanged() }
            if (hasMatches) {
                // the first match from the page that is on screen
                val from = found.indexOfFirst { it.page >= currentPage() - 1 }
                goToMatch(if (from >= 0) from else 0)
            } else {
                Toast.makeText(this@PdfViewerActivity, R.string.pdf_search_none, Toast.LENGTH_SHORT).show()
                updatePosition()
            }
        }
    }

    private fun clearSearch() {
        matches = emptyList()
        matchIndex = -1
        highlightMap = emptyMap()
        binding.toolbar.menu.findItem(R.id.actPdfNext)?.isVisible = false
        binding.toolbar.menu.findItem(R.id.actPdfPrev)?.isVisible = false
        keepPlace { adapter.notifyDataSetChanged() }
        updatePosition()
    }

    private fun goToMatch(index: Int) {
        if (matches.isEmpty()) return
        val previous = matches.getOrNull(matchIndex)?.page
        matchIndex = ZoomMath.wrapIndex(index, matches.size)
        val match = matches[matchIndex]
        val pageHeight = ZoomMath.pageHeight(binding.zoom.contentWidth, ratios[match.page])
        val top = match.rects.minOf { it.top }
        manager.scrollToPositionWithOffset(match.page, ZoomMath.matchOffset(top, pageHeight, binding.rvPages.height))
        if (previous != null) adapter.notifyItemChanged(previous)
        adapter.notifyItemChanged(match.page)
        updatePosition()
    }

    override fun onDestroy() {
        searchJob?.cancel()
        selectionJob?.cancel()
        textExecutor.execute {
            try {
                textDoc?.close()
            } catch (_: Exception) {
                // already closed
            }
        }
        textExecutor.shutdown()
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

    private inner class PageHolder(val image: PdfPageView) : RecyclerView.ViewHolder(image) {
        var job: Job? = null
        var tileJob: Job? = null
        var page = -1
    }

    private inner class PageAdapter : RecyclerView.Adapter<PageHolder>() {

        override fun getItemCount(): Int = pageCount

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val image = PdfPageView(parent.context)
            image.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            image.scaleType = ImageView.ScaleType.FIT_XY
            return PageHolder(image)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            holder.job?.cancel()
            holder.page = position
            holder.tileJob?.cancel()
            holder.image.clearTile()
            holder.image.tileFilter = if (night) nightFilter else null
            holder.image.highlights = highlightMap[position] ?: emptyList()
            holder.image.focus = matches.getOrNull(matchIndex)?.takeIf { it.page == position }?.rects ?: emptyList()
            holder.image.selection = if (position == selPage) selBoxes else emptyList()
            holder.image.onLongPress = { fx, fy ->
                beginSelection(holder.page, fx, fy)
                true
            }
            holder.image.onDrag = { fx, fy -> extendSelection(holder.page, fx, fy) }
            holder.image.onDragEnd = { endDrag() }
            holder.image.onTap = { if (selPage >= 0) clearSelection() }
            holder.image.setBackgroundColor(if (night) Color.BLACK else Color.WHITE)
            if (night) holder.image.colorFilter = nightFilter else holder.image.clearColorFilter()
            val listWidth = binding.zoom.contentWidth
            val ratio = ratios[position]

            // the page has its true height before it is drawn: nothing moves when the picture arrives
            val params = holder.image.layoutParams as RecyclerView.LayoutParams
            val height = ZoomMath.pageHeight(listWidth, ratio)
            val gap = gapPx
            if (params.height != height || params.bottomMargin != gap) {
                params.height = height
                params.bottomMargin = gap
                holder.image.layoutParams = params
            }

            // the picture of the whole page needs no more than twice the screen width: the sharp part is drawn on top when zoomed
            val wanted = ZoomMath.renderWidth(minOf(listWidth, MAX_RENDER_WIDTH, binding.zoom.width * 2), ratio, maxPixels)
            val have = cache.get(position)
            if (have != null) {
                holder.image.setImageBitmap(have.bitmap) // a page drawn at another zoom is shown, stretched, until the new one is ready
                if (have.width == wanted) return
            } else {
                holder.image.setImageDrawable(null)
            }
            holder.job = lifecycleScope.launch {
                val drawn = withContext(renderThread) { render(position, wanted) }
                if (drawn != null) {
                    cache.put(position, drawn)
                    if (holder.page == position) holder.image.setImageBitmap(drawn.bitmap)
                    if (abs(drawn.ratio - ratios[position]) > 0.005f) {
                        ratios[position] = drawn.ratio
                        notifyItemChanged(position)
                    }
                }
            }
        }

        override fun onViewRecycled(holder: PageHolder) {
            holder.job?.cancel()
            holder.job = null
            holder.tileJob?.cancel()
            holder.tileJob = null
            holder.image.clearTile()
            super.onViewRecycled(holder)
        }
    }
}
