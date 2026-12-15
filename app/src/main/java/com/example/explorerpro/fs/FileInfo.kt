// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.Build
import com.example.explorerpro.R
import java.io.File
import java.util.zip.ZipFile

/** Extra facts for the properties dialog: picture size, song title, APK package, ZIP entries... */
object FileInfo {

    /** Pairs of (label, value). Blocking: call from a background thread. */
    fun extra(context: Context, f: File): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        if (f.isDirectory) {
            val (files, folders, _) = FileOps.stats(f)
            out.add(context.getString(R.string.prop_contains) to context.getString(R.string.prop_contents_fmt, files, folders))
            return out
        }
        try {
            // what the first bytes say (a name that says nothing, or the wrong thing, does not fool this)
            val sniffed = ContentSniff.detect(f)
            val byName = FileKinds.of(f.name, false)
            when (if (byName == Kind.OTHER) sniffed?.kind ?: byName else byName) {
                Kind.IMAGE -> image(context, f, out)
                Kind.VIDEO, Kind.AUDIO -> media(context, f, out)
                Kind.APK -> apk(context, f, out)
                else -> Unit
            }
            if (Archives.isZipLike(f.name) && FileKinds.of(f.name, false) != Kind.APK) {
                ZipFile(f).use { out.add(context.getString(R.string.prop_entries) to it.size().toString()) }
            }
            if (sniffed != null && FileKinds.ext(f.name) !in sniffed.exts) {
                out.add(context.getString(R.string.prop_looks_like) to "${sniffed.label} (.${sniffed.exts.first()})")
            }
        } catch (_: Exception) {
            // an unreadable file just shows fewer lines
        }
        return out
    }

    private fun image(context: Context, f: File, out: MutableList<Pair<String, String>>) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        if (bounds.outWidth > 0) {
            out.add(context.getString(R.string.prop_resolution) to "${bounds.outWidth} × ${bounds.outHeight}")
        }
        @Suppress("DEPRECATION")
        val exif = ExifInterface(f.path)
        val camera = listOfNotNull(exif.getAttribute(ExifInterface.TAG_MAKE), exif.getAttribute(ExifInterface.TAG_MODEL))
        if (camera.isNotEmpty()) out.add(context.getString(R.string.prop_camera) to camera.joinToString(" "))
        val taken = exif.getAttribute(ExifInterface.TAG_DATETIME)
        if (!taken.isNullOrBlank()) out.add(context.getString(R.string.prop_taken) to taken)
    }

    private fun media(context: Context, f: File, out: MutableList<Pair<String, String>>) {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(f.path)
            fun meta(key: Int): String? = r.extractMetadata(key)?.takeIf { it.isNotBlank() }
            meta(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let {
                out.add(context.getString(R.string.prop_duration) to duration(it))
            }
            meta(MediaMetadataRetriever.METADATA_KEY_TITLE)?.let { out.add(context.getString(R.string.prop_title) to it) }
            meta(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.let { out.add(context.getString(R.string.prop_artist) to it) }
            meta(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.let { out.add(context.getString(R.string.prop_album) to it) }
            val w = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            if (w != null && h != null) out.add(context.getString(R.string.prop_resolution) to "$w × $h")
            meta(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()?.let {
                out.add(context.getString(R.string.prop_bitrate) to "${it / 1000} kbps")
            }
        } finally {
            try {
                r.release()
            } catch (_: Exception) {
                // nothing to do
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun apk(context: Context, f: File, out: MutableList<Pair<String, String>>) {
        val pm = context.packageManager
        val flags = android.content.pm.PackageManager.GET_PERMISSIONS or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
            else android.content.pm.PackageManager.GET_SIGNATURES
        val info = pm.getPackageArchiveInfo(f.path, flags) ?: return
        out.add(context.getString(R.string.prop_package) to info.packageName)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
        out.add(context.getString(R.string.prop_version) to "${info.versionName ?: "?"} ($code)")
        val app = info.applicationInfo
        if (app != null) {
            out.add(context.getString(R.string.prop_sdk) to "min ${app.minSdkVersion} / target ${app.targetSdkVersion}")
        }
        val perms = info.requestedPermissions?.toList().orEmpty()
        out.add(context.getString(R.string.apk_perm_count) to perms.size.toString())
        val sensitive = ApkSecurity.sensitiveOf(perms)
        out.add(
            context.getString(R.string.apk_sensitive) to
                sensitive.ifEmpty { listOf(context.getString(R.string.apk_none)) }.joinToString(", ")
        )
        val signers: List<ByteArray> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.map { it.toByteArray() }.orEmpty()
        } else {
            info.signatures?.map { it.toByteArray() }.orEmpty()
        }
        if (signers.isNotEmpty()) {
            out.add(context.getString(R.string.apk_signer) to signers.joinToString("\n") { ApkSecurity.fingerprint(it) })
        }
    }

    fun duration(millis: Long): String {
        val total = millis / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
    }
}
