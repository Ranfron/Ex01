// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityEpubReaderBinding
import com.example.explorerpro.fs.Epub
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipFile

/**
 * Reads an EPUB book. The chapters are shown in a WebView that gets every page and picture straight from the zip file, so
 * nothing is unpacked to disk. JavaScript is off and every address outside the book is refused, so a book cannot run code or
 * call out. The colours follow the app's light or dark theme, the text size can be changed, and the chapter you were on is
 * remembered for next time.
 */
class EpubReaderActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATH = "path"
        private const val HOST = "epub.local"
        private const val MENU_CONTENTS = 1
        private const val MENU_BIGGER = 2
        private const val MENU_SMALLER = 3
        private const val ZOOM_MIN = 60
        private const val ZOOM_MAX = 220
        private const val ZOOM_STEP = 10

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, EpubReaderActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    private lateinit var b: ActivityEpubReaderBinding
    private lateinit var prefs: SharedPreferences
    private var book: Epub? = null
    private var zip: ZipFile? = null
    private var css = ""
    private var index = 0
    private var zoom = 100
    private var positionKey = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityEpubReaderBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        prefs = getSharedPreferences("epub_reader", Context.MODE_PRIVATE)

        val file = intent.getStringExtra(EXTRA_PATH)?.let { File(it) }
        if (file == null || !file.isFile) {
            Toast.makeText(this, R.string.epub_unreadable_short, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        b.toolbar.title = file.name
        positionKey = "pos_" + file.path.hashCode() + "_" + file.length()
        zoom = prefs.getInt("zoom", 100).coerceIn(ZOOM_MIN, ZOOM_MAX)
        css = pageStyle()
        setupWebView()
        setupMenu()
        b.btnPrev.setOnClickListener { openChapter(index - 1) }
        b.btnNext.setOnClickListener { openChapter(index + 1) }

        lifecycleScope.launch {
            try {
                val opened = withContext(Dispatchers.IO) { Epub.read(file) to ZipFile(file) }
                book = opened.first
                zip = opened.second
                if (opened.first.title.isNotBlank()) b.toolbar.title = opened.first.title
                openChapter(prefs.getInt(positionKey, 0))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                b.tvPosition.text = getString(R.string.epub_unreadable, e.message ?: e.javaClass.simpleName)
                b.btnPrev.isEnabled = false
                b.btnNext.isEnabled = false
            }
        }
    }

    private fun setupWebView() {
        val web = b.webView
        web.settings.javaScriptEnabled = false
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.settings.textZoom = zoom
        // two fingers zoom the page (the text-size buttons keep working); the on-screen + / - buttons stay hidden
        web.settings.setSupportZoom(true)
        web.settings.builtInZoomControls = true
        web.settings.displayZoomControls = false
        web.setBackgroundColor(MaterialColors.getColor(b.root, com.google.android.material.R.attr.colorSurface))
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? =
                if (request == null) null else serve(request.url)

            // links inside the book load; any other address (a web link) is not opened
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean =
                request?.url?.host != HOST

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (url != null) followLink(url)
            }
        }
    }

    private fun setupMenu() {
        val menu = b.toolbar.menu
        menu.add(Menu.NONE, MENU_CONTENTS, Menu.NONE, R.string.epub_contents).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(Menu.NONE, MENU_BIGGER, Menu.NONE, R.string.epub_bigger).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_SMALLER, Menu.NONE, R.string.epub_smaller).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        b.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_CONTENTS -> showContents()
                MENU_BIGGER -> changeZoom(ZOOM_STEP)
                MENU_SMALLER -> changeZoom(-ZOOM_STEP)
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
    }

    private fun changeZoom(delta: Int) {
        zoom = (zoom + delta).coerceIn(ZOOM_MIN, ZOOM_MAX)
        b.webView.settings.textZoom = zoom
        prefs.edit().putInt("zoom", zoom).apply()
    }

    /** The page colours of the book follow the theme of the app. */
    private fun pageStyle(): String {
        fun hex(color: Int) = String.format("#%06X", color and 0xFFFFFF)
        val bg = hex(MaterialColors.getColor(b.root, com.google.android.material.R.attr.colorSurface))
        val fg = hex(MaterialColors.getColor(b.root, com.google.android.material.R.attr.colorOnSurface))
        val link = hex(MaterialColors.getColor(b.root, androidx.appcompat.R.attr.colorPrimary))
        return "html{background:$bg !important}" +
            "body{background:$bg !important;color:$fg !important;margin:0;padding:16px;line-height:1.6;overflow-wrap:break-word}" +
            "body *{color:inherit !important;background-color:transparent !important}" +
            "a{color:$link !important}" +
            "img,svg,video{max-width:100% !important;height:auto !important}"
    }

    // ───────────────────────── serving the book ─────────────────────────

    /** Answers a WebView request from the zip. Anything that is not an address inside the book is refused. */
    private fun serve(url: Uri): WebResourceResponse {
        val epub = book
        val archive = zip
        if (url.host != HOST || epub == null || archive == null) return refused(403, "Blocked")
        val path = Epub.resolve("", url.encodedPath.orEmpty())
        val entry = archive.getEntry(path) ?: return refused(404, "Not found")
        return try {
            val mime = epub.mimeFor(path)
            if (mime == "application/xhtml+xml" || mime == "text/html") {
                val html = archive.getInputStream(entry).use { it.readBytes() }.toString(Charsets.UTF_8)
                WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(Epub.injectStyle(html, css).toByteArray(Charsets.UTF_8)))
            } else {
                WebResourceResponse(mime, null, archive.getInputStream(entry))
            }
        } catch (e: Exception) {
            refused(404, "Not found")
        }
    }

    private fun refused(status: Int, reason: String) =
        WebResourceResponse("text/plain", "utf-8", status, reason, emptyMap(), ByteArrayInputStream(ByteArray(0)))

    // ───────────────────────── moving around ─────────────────────────

    private fun openChapter(i: Int) {
        val epub = book ?: return
        index = i.coerceIn(0, epub.chapters.size - 1)
        b.webView.loadUrl("https://$HOST/" + Uri.encode(epub.chapters[index], "/"))
        showPosition()
    }

    /** A link inside the book may lead to another chapter: keep the position text and the saved place in step. */
    private fun followLink(url: String) {
        val epub = book ?: return
        val uri = Uri.parse(url)
        if (uri.host != HOST) return
        val i = epub.chapters.indexOf(Epub.resolve("", uri.encodedPath.orEmpty()))
        if (i >= 0 && i != index) {
            index = i
            showPosition()
        }
    }

    private fun showPosition() {
        val epub = book ?: return
        b.tvPosition.text = getString(R.string.epub_chapter_of, index + 1, epub.chapters.size)
        b.btnPrev.isEnabled = index > 0
        b.btnNext.isEnabled = index < epub.chapters.size - 1
        prefs.edit().putInt(positionKey, index).apply()
    }

    private fun showContents() {
        val epub = book ?: return
        val entries = epub.toc.ifEmpty {
            epub.chapters.mapIndexed { n, path -> Epub.TocEntry(getString(R.string.epub_chapter_n, n + 1), path, null) }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.epub_contents)
            .setItems(entries.map { it.title }.toTypedArray()) { _, which ->
                val target = entries[which]
                val chapter = epub.chapters.indexOf(target.path)
                if (chapter >= 0) {
                    index = chapter
                    val suffix = target.fragment?.let { "#" + Uri.encode(it) } ?: ""
                    b.webView.loadUrl("https://$HOST/" + Uri.encode(target.path, "/") + suffix)
                    showPosition()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onDestroy() {
        b.webView.stopLoading()
        b.webView.destroy()
        runCatching { zip?.close() }
        super.onDestroy()
    }
}
