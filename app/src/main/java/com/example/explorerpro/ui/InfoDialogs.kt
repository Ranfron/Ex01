// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.ImageInfo
import com.example.explorerpro.fs.MediaInfo
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** "About this file" for pictures and for videos or songs. The file is read in the background. */
object InfoDialogs {

    fun image(activity: AppCompatActivity, file: File) {
        activity.lifecycleScope.launch {
            val facts = withContext(Dispatchers.IO) { runCatching { ImageInfo.read(file) }.getOrNull() }
            val lines = ArrayList<String>()
            val lat = facts?.latitude
            val lon = facts?.longitude
            if (facts != null) {
                facts.taken?.let { lines += activity.getString(R.string.info_taken, ImageInfo.prettyTaken(it)) }
                facts.camera?.let { lines += activity.getString(R.string.info_camera, it) }
                if (facts.exposureSeconds > 0) {
                    lines += activity.getString(R.string.info_exposure, ImageInfo.exposureText(facts.exposureSeconds))
                }
                if (facts.aperture > 0) {
                    lines += activity.getString(R.string.info_aperture, ImageInfo.apertureText(facts.aperture))
                }
                facts.iso?.let { lines += activity.getString(R.string.info_iso, it) }
                if (facts.focalMm > 0) lines += activity.getString(R.string.info_focal, ImageInfo.focalText(facts.focalMm))
                if (facts.width > 0 && facts.height > 0) {
                    lines += activity.getString(R.string.info_picture, "${facts.width} × ${facts.height}")
                }
                if (lat != null && lon != null) {
                    lines += activity.getString(R.string.info_place, ImageInfo.coordinates(lat, lon))
                }
            }
            lines += activity.getString(R.string.info_size, Formatters.size(file.length()))
            val builder = MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.info_title)
                .setMessage(if (facts == null) activity.getString(R.string.info_unknown) else lines.joinToString("\n"))
                .setNegativeButton(R.string.close, null)
            if (lat != null && lon != null) {
                builder.setPositiveButton(R.string.info_map) { _, _ ->
                    val query = ImageInfo.mapQuery(lat, lon)
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$query?q=$query")))
                }
            }
            builder.show()
        }
    }

    fun media(activity: AppCompatActivity, file: File) {
        activity.lifecycleScope.launch {
            val facts = withContext(Dispatchers.IO) { runCatching { MediaInfo.read(file) }.getOrNull() }
            val lines = ArrayList<String>()
            if (facts != null) {
                if (facts.durationMs > 0) lines += activity.getString(R.string.info_length, MediaInfo.duration(facts.durationMs))
                if (facts.width > 0 && facts.height > 0) {
                    lines += activity.getString(
                        R.string.info_picture, MediaInfo.resolution(facts.width, facts.height, facts.rotation)
                    )
                }
                if (facts.bitRate > 0) lines += activity.getString(R.string.info_rate, MediaInfo.bitRate(facts.bitRate))
                if (facts.mime.isNotBlank()) lines += activity.getString(R.string.info_type, facts.mime)
            }
            lines += activity.getString(R.string.info_size, Formatters.size(file.length()))
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.info_title)
                .setMessage(lines.joinToString("\n"))
                .setNegativeButton(R.string.close, null)
                .show()
        }
    }
}
