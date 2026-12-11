// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.explorerpro.R
import com.example.explorerpro.fs.ApkBundle
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.util.Prefs
import java.io.File

/** Opening and sharing files through other apps (always with a content:// Uri from our FileProvider). */
object FileOpener {

    private fun uriFor(activity: Activity, file: File): Uri =
        FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)

    /**
     * Pictures, videos, songs and PDFs open in the built-in viewers (when that is on in Settings),
     * text in the editor, APKs in the installer, everything else in a matching app.
     * [siblings] are the other files of the list, so a viewer can go to the next or previous one.
     */
    fun open(activity: Activity, file: File, siblings: List<File> = emptyList()) {
        val ext = FileKinds.ext(file.name)
        val kind = FileKinds.of(file.name, false)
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
            else -> view(activity, file, false)
        }
    }

    fun view(activity: Activity, file: File, chooser: Boolean) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriFor(activity, file), FileKinds.mime(file.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            activity.startActivity(if (chooser) Intent.createChooser(intent, file.name) else intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, R.string.no_app, Toast.LENGTH_SHORT).show()
        }
    }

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
        activity.startActivity(Intent.createChooser(intent, null))
    }
}
