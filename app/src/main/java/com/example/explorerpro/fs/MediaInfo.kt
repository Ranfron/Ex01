// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.media.MediaMetadataRetriever
import java.io.File
import java.util.Locale

/** What a video or a song says about itself. Reading uses Android's own retriever; the text is pure and tested. */
object MediaInfo {

    data class Facts(
        val durationMs: Long,
        val width: Int,
        val height: Int,
        val rotation: Int,
        val bitRate: Long,
        val mime: String
    )

    fun read(file: File): Facts {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(file.path)
            fun number(key: Int): Long = retriever.extractMetadata(key)?.toLongOrNull() ?: 0L
            return Facts(
                durationMs = number(MediaMetadataRetriever.METADATA_KEY_DURATION),
                width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(),
                height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt(),
                rotation = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION).toInt(),
                bitRate = number(MediaMetadataRetriever.METADATA_KEY_BITRATE),
                mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
            )
        } finally {
            retriever.release()
        }
    }

    /** The album picture a song carries, decoded small, or null when the song has none. */
    fun readCover(file: File): android.graphics.Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            val bytes = retriever.embeddedPicture ?: return null
            val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    /** "3:05", or "1:02:05" for longer material. */
        fun duration(ms: Long): String {
        val total = ms / 1000
        val hours = total / 3600
        val minutes = (total % 3600) / 60
        val seconds = total % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    /** The picture size as people see it: a rotation of 90 or 270 degrees swaps width and height. */
    fun resolution(width: Int, height: Int, rotation: Int): String {
        val (w, h) = if (rotation == 90 || rotation == 270) height to width else width to height
        return "$w × $h"
    }

    /** "1.5 Mbps", "128 kbps", or the plain number for very small rates. */
    fun bitRate(bitsPerSecond: Long): String = when {
        bitsPerSecond >= 1_000_000 -> String.format(Locale.US, "%.1f Mbps", bitsPerSecond / 1_000_000.0)
        bitsPerSecond >= 1_000 -> "${bitsPerSecond / 1_000} kbps"
        else -> "$bitsPerSecond bps"
    }
}
