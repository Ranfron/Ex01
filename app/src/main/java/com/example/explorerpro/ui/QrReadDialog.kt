// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.QrCodes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** Reads the QR code in one picture (no camera needed). The text can be copied, and a web link can be opened. */
object QrReadDialog {

    private const val MAX_SIDE = 1600

    fun read(activity: AppCompatActivity, files: List<File>) {
        val file = files.singleOrNull()
        if (file == null || !file.isFile) {
            Toast.makeText(activity, R.string.qr_pick_one, Toast.LENGTH_LONG).show()
            return
        }
        activity.lifecycleScope.launch {
            val outcome = withContext(Dispatchers.IO) { runCatching { decodeFile(file) } }
            outcome.onSuccess { text ->
                if (text == null) Toast.makeText(activity, R.string.qr_none, Toast.LENGTH_LONG).show()
                else showResult(activity, text)
            }.onFailure {
                Toast.makeText(activity, R.string.qr_unreadable, Toast.LENGTH_LONG).show()
            }
        }
    }

    /** The picture is scaled down first when it is very large, which keeps memory use low. */
    private fun decodeFile(file: File): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("not a picture")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("could not decode")
        try {
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            return QrCodes.read(w, h, pixels)
        } finally {
            bitmap.recycle()
        }
    }

    private fun showResult(activity: AppCompatActivity, text: String) {
        val webLink = text.startsWith("https://", ignoreCase = true) || text.startsWith("http://", ignoreCase = true)
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.qr_result_title)
            .setMessage(text)
            .setPositiveButton(R.string.qr_copy) { _, _ ->
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("qr", text))
                Toast.makeText(activity, R.string.qr_copied, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.close, null)
        // Only web links are offered for opening; any other text is just shown and copied.
        if (webLink) {
            builder.setNeutralButton(R.string.qr_open) { _, _ ->
                try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(text)))
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(activity, R.string.qr_no_app, Toast.LENGTH_LONG).show()
                }
            }
        }
        builder.show()
    }
}
