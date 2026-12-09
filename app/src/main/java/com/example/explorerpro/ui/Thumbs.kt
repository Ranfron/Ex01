// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
import android.util.LruCache
import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.Kind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/** Small previews for pictures, videos and APK icons: decoded off the main thread, kept in memory. */
object Thumbs {

    private val cache = object : LruCache<String, Bitmap>(((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val pool = Executors.newFixedThreadPool(3).asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun supports(kind: Kind): Boolean = kind == Kind.IMAGE || kind == Kind.VIDEO || kind == Kind.APK

    fun key(e: Entry, px: Int): String = "${e.path}|${e.modified}|${e.size}|$px"

    fun cached(key: String): Bitmap? = cache.get(key)

    /** Decodes in the background and calls [onReady] on the main thread. Cancel the job when the row is reused. */
    fun load(context: Context, e: Entry, px: Int, onReady: (Bitmap) -> Unit): Job {
        val app = context.applicationContext
        val key = key(e, px)
        return scope.launch {
            val bitmap = withContext(pool) {
                try {
                    when (e.kind) {
                        Kind.IMAGE -> decodeImage(e.path, px)
                        Kind.VIDEO -> decodeVideo(e.path, px)
                        Kind.APK -> decodeApk(app, e.path, px)
                        else -> null
                    }
                } catch (_: Throwable) {
                    null
                }
            }
            if (bitmap != null) {
                cache.put(key, bitmap)
                onReady(bitmap)
            }
        }
    }

    private fun decodeImage(path: String, px: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= px && bounds.outHeight / (sample * 2) >= px) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeFile(path, options)
    }

    private fun decodeVideo(path: String, px: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            val frame = retriever.getFrameAtTime(0) ?: return null
            return scaleDown(frame, px)
        } catch (_: Exception) {
            return null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
                // nothing to do
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun decodeApk(context: Context, path: String, px: Int): Bitmap? {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(path, 0) ?: return null
        val app = info.applicationInfo ?: return null
        app.sourceDir = path
        app.publicSourceDir = path
        val icon = app.loadIcon(pm) ?: return null
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, px, px)
        icon.draw(Canvas(bitmap))
        return bitmap
    }

    private fun scaleDown(b: Bitmap, px: Int): Bitmap {
        val longest = maxOf(b.width, b.height)
        if (longest <= px) return b
        val s = px.toFloat() / longest
        return Bitmap.createScaledBitmap(
            b,
            (b.width * s).toInt().coerceAtLeast(1),
            (b.height * s).toInt().coerceAtLeast(1),
            true
        )
    }
}
