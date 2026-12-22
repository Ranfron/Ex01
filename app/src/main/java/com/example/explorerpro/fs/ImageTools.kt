// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Build
import java.io.File
import java.io.IOException

/**
 * Makes smaller or differently packed copies of pictures: a longest side, a format and a quality. The copy is
 * turned the right way up (from the EXIF "orientation") and carries no camera or location data. The original
 * stays untouched.
 */
object ImageTools {

    enum class Format(val ext: String) { JPEG("jpg"), WEBP("webp"), PNG("png") }

    /** The size with the longest side at most [maxSide] (0 = keep the size). A picture is never enlarged. */
    fun targetSize(w: Int, h: Int, maxSide: Int): Pair<Int, Int> {
        val longest = maxOf(w, h)
        if (maxSide <= 0 || longest <= maxSide) return w to h
        val scale = maxSide.toDouble() / longest
        return maxOf(1, Math.round(w * scale).toInt()) to maxOf(1, Math.round(h * scale).toInt())
    }

    /** The biggest power of two by which the picture can be shrunk while decoding and still be at least the target size. */
    fun sampleSize(w: Int, h: Int, targetW: Int, targetH: Int): Int {
        var sample = 1
        while (w / (sample * 2) >= targetW && h / (sample * 2) >= targetH) sample *= 2
        return sample
    }

    /** "photo.jpg" -> "photo_1280.webp" (or "photo_copy.png" when the size is kept). */
    fun outputName(src: File, maxSide: Int, format: Format): String {
        val base = src.nameWithoutExtension.ifEmpty { "image" }
        return base + (if (maxSide > 0) "_$maxSide" else "_copy") + "." + format.ext
    }

    private fun isRotatedQuarter(orientation: Int): Boolean =
        orientation == ExifInterface.ORIENTATION_ROTATE_90 || orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE || orientation == ExifInterface.ORIENTATION_TRANSVERSE

    /** The EXIF orientation of the picture at [path] (an `ExifInterface.ORIENTATION_*` value); "normal" when it has none or cannot be read. */
    internal fun orientationOf(path: String): Int = try {
        ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    /** The matrix that turns a picture decoded as stored the right way up, for an `ExifInterface.ORIENTATION_*` value. */
    internal fun orientationMatrix(orientation: Int): Matrix {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(-90f)
                m.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(-90f)
        }
        return m
    }

    /** Writes the copy to [dst] (through a temporary file, so a failure leaves nothing behind). [quality] is 1..100 and ignored for PNG. */
    fun convert(src: File, dst: File, maxSide: Int, format: Format, quality: Int) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(src.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Cannot read ${src.name}")

        val orientation = try {
            ExifInterface(src.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val quarter = isRotatedQuarter(orientation)
        val upright = if (quarter) bounds.outHeight to bounds.outWidth else bounds.outWidth to bounds.outHeight
        val (tw, th) = targetSize(upright.first, upright.second, maxSide)

        // decode at a reduced size when the picture is much bigger than the result (saves memory)
        val sample = if (quarter) sampleSize(bounds.outWidth, bounds.outHeight, th, tw) else sampleSize(bounds.outWidth, bounds.outHeight, tw, th)
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = try {
            BitmapFactory.decodeFile(src.path, options)
        } catch (e: OutOfMemoryError) {
            throw IOException("${src.name} is too big for this phone's memory")
        } ?: throw IOException("Cannot read ${src.name}")

        var result: Bitmap = decoded
        try {
            val matrix = orientationMatrix(orientation)
            val dw = if (quarter) decoded.height else decoded.width // size after turning, before scaling
            val scale = tw.toFloat() / dw
            if (scale < 0.999f || scale > 1.001f) matrix.postScale(scale, scale)
            if (!matrix.isIdentity) {
                result = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            }
            if (format == Format.JPEG && result.hasAlpha()) { // JPEG has no transparency: put the picture on white
                val flat = Bitmap.createBitmap(result.width, result.height, Bitmap.Config.ARGB_8888)
                Canvas(flat).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(result, 0f, 0f, null)
                }
                if (result !== decoded) result.recycle()
                result = flat
            }

            val compress = when (format) {
                Format.JPEG -> Bitmap.CompressFormat.JPEG
                Format.PNG -> Bitmap.CompressFormat.PNG
                Format.WEBP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
            }
            val tmp = File(dst.parentFile, dst.name + ".part")
            try {
                tmp.outputStream().buffered().use { out ->
                    if (!result.compress(compress, quality.coerceIn(1, 100), out)) throw IOException("Cannot write ${dst.name}")
                }
                if (!tmp.renameTo(dst)) throw IOException("Cannot create ${dst.name}")
                dst.setLastModified(src.lastModified())
            } catch (e: Throwable) {
                tmp.delete()
                throw e
            }
        } finally {
            if (result !== decoded) result.recycle()
            decoded.recycle()
        }
    }
}
