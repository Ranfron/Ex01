// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.ImageTools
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
    private val pool = Executors.newFixedThreadPool((Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4))
        .asCoroutineDispatcher()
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
        val mime = bounds.outMimeType
        // RGB_565 has no alpha, so a transparent PNG, WebP or GIF would get a black background; everything else stays small.
        val hasAlpha = mime == "image/png" || mime == "image/webp" || mime == "image/gif"
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = if (hasAlpha) Bitmap.Config.ARGB_8888 else Bitmap.Config.RGB_565
        }
        val decoded = BitmapFactory.decodeFile(path, options) ?: return null
        // A camera photo is stored as the sensor saw it and carries its turn in the EXIF data. The viewer already honours
        // it; without this a portrait photo showed lying on its side in the list and the grid.
        if (mime != "image/jpeg" && mime != "image/webp" && mime != "image/heic" && mime != "image/heif") return decoded
        val orientation = ImageTools.orientationOf(path)
        if (orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED) return decoded
        val turned = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, ImageTools.orientationMatrix(orientation), true)
        if (turned !== decoded) decoded.recycle()
        return turned
    }

    private fun decodeVideo(path: String, px: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            val frame = scaledFrame(retriever, px) ?: retriever.getFrameAtTime(0) ?: return null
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

    /**
     * The first frame, already shrunk by the decoder (Android 8.1 and up), so a 4K video does not first become a 33 MB bitmap
     * on each of the three thumbnail threads. Only for a video stored upright (turn 0 or 180): whether the decoder takes the
     * size before or after the turn is not something to guess, and a wrong guess would squash the picture. Null means "take
     * the whole frame, as before".
     */
    private fun scaledFrame(retriever: MediaMetadataRetriever, px: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) return null
        return try {
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return null
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return null
            val turn = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val longest = maxOf(w, h)
            if (w <= 0 || h <= 0 || (turn != 0 && turn != 180) || longest <= px) return null
            val s = px.toFloat() / longest // the same size scaleDown gives: the longest side is px
            retriever.getScaledFrameAtTime(
                0L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                (w * s).toInt().coerceAtLeast(1),
                (h * s).toInt().coerceAtLeast(1)
            )
        } catch (_: Exception) {
            null
        }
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
