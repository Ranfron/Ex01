// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.explorerpro.R
import com.example.explorerpro.fs.ApkBundle
import com.example.explorerpro.fs.ContentSearch
import com.example.explorerpro.fs.ContentSniff
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.util.Prefs
import java.io.File

/** Opening and sharing files through other apps (always with a content:// Uri from our FileProvider). */
object FileOpener {

    /** A file too big to be copied on the spot, when it is outside the folders that file_paths.xml names. */
    private const val MAX_SHARE_COPY = 64L * 1024 * 1024

    private fun uriFor(activity: Activity, file: File): Uri {
        val authority = "${activity.packageName}.fileprovider"
        return try {
            FileProvider.getUriForFile(activity, authority, file)
        } catch (e: IllegalArgumentException) {
            // Outside the folders of file_paths.xml (a file that only root could read, for example): hand over a copy.
            FileProvider.getUriForFile(activity, authority, copyForSharing(activity, file, e))
        }
    }

    private fun copyForSharing(activity: Activity, file: File, cause: IllegalArgumentException): File {
        if (!file.isFile || file.length() > MAX_SHARE_COPY) throw cause
        val dir = File(File(activity.cacheDir, "shared"), System.nanoTime().toString())
        if (!dir.mkdirs()) throw cause
        val copy = File(dir, file.name)
        try {
            file.copyTo(copy)
        } catch (e: java.io.IOException) {
            dir.deleteRecursively()
            throw cause
        }
        return copy
    }

    /**
     * Pictures, videos, songs and PDFs open in the built-in viewers (when that is on in Settings),
     * text in the editor, APKs in the installer, everything else in a matching app.
     * [siblings] are the other files of the list, so a viewer can go to the next or previous one.
     * A name that says nothing ("IMG_1234", "download", ".bin") is not the end of it: the first bytes of the file tell what it is.
     */
    fun open(activity: Activity, file: File, siblings: List<File> = emptyList()) {
        val ext = FileKinds.ext(file.name)
        val byName = FileKinds.of(file.name, false)
        val sniffed = if (byName == Kind.OTHER && ext != "apk" && ext !in FileKinds.textExt) ContentSniff.detect(file) else null
        val kind = sniffed?.kind ?: byName
        val builtin = Prefs.viewers(activity)
        when {
            ext == "apk" -> install(activity, file)
            ApkBundle.isBundleName(file.name) -> BundleInstallActivity.start(activity, file)
            builtin && kind == Kind.IMAGE ->
                ImageViewerActivity.start(activity, file, siblings.filter { FileKinds.of(it.name, false) == Kind.IMAGE })
            builtin && (kind == Kind.VIDEO || kind == Kind.AUDIO) ->
                MediaPlayerActivity.start(activity, file, siblings.filter { FileKinds.of(it.name, false) == kind })
            builtin && kind == Kind.PDF -> PdfViewerActivity.start(activity, file)
            builtin && ext in FileKinds.sqliteExt -> SqliteViewerActivity.start(activity, file)
            builtin && ext in FileKinds.fontExt -> FontViewerActivity.start(activity, file)
            builtin && ext == "epub" -> EpubReaderActivity.start(activity, file)
            ext in FileKinds.textExt && file.length() <= EditorActivity.MAX_BYTES -> EditorActivity.start(activity, file)
            // a file without any extension that is plain text (README, LICENSE, Makefile) belongs in the editor too
            ext.isEmpty() && sniffed == null && file.length() <= EditorActivity.MAX_BYTES && ContentSearch.looksLikeText(file) ->
                EditorActivity.start(activity, file)
            else -> view(activity, file, false, sniffed?.mime)
        }
    }

    /** [mime] is for a file whose name does not say what it is (see [open]); otherwise the name decides. */
    fun view(activity: Activity, file: File, chooser: Boolean, mime: String? = null) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriFor(activity, file), mime ?: FileKinds.mime(file.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            activity.startActivity(if (chooser) chooserWithoutUs(activity, intent, file.name) else intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.no_app, Toast.LENGTH_SHORT).show()
        }
    }

    /** "Open with" and "Share" from our own screens never offer Explorer Pro itself. */
    private fun chooserWithoutUs(activity: Activity, intent: Intent, title: String?): Intent =
        Intent.createChooser(intent, title)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(activity, ExternalActivity::class.java)))

    private fun install(activity: Activity, file: File) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(activity, R.string.allow_install, Toast.LENGTH_LONG).show()
            try {
                activity.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
                )
            } catch (_: Exception) {
                // no such settings screen on this device
            }
            return
        }
        view(activity, file, false)
    }

    fun share(activity: Activity, files: List<File>) {
        val uris = ArrayList<Uri>()
        for (f in files) {
            if (f.isFile) uris.add(uriFor(activity, f))
        }
        if (uris.isEmpty()) {
            Toast.makeText(activity, R.string.share_files_only, Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE)
        if (uris.size == 1) {
            intent.type = FileKinds.mime(files.first { it.isFile }.name)
            intent.putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            intent.type = "*/*"
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        activity.startActivity(chooserWithoutUs(activity, intent, null))
    }
}
