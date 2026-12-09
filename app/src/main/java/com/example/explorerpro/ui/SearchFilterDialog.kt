// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.Spinner
import com.example.explorerpro.R
import com.example.explorerpro.databinding.DialogSearchFilterBinding
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.KindGroup
import com.example.explorerpro.fs.SearchFilter
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Type / size / date conditions for the search. "Reset" clears all three. */
object SearchFilterDialog {

    private val sizes = longArrayOf(0L, 1L shl 20, 10L shl 20, 100L shl 20, 1L shl 30)
    private val days = intArrayOf(0, 1, 7, 30, 365, -30, -365)

    private fun typeLabel(g: KindGroup): Int = when (g) {
        KindGroup.ANY -> R.string.filter_any_type
        KindGroup.IMAGES -> R.string.cat_images
        KindGroup.VIDEOS -> R.string.cat_videos
        KindGroup.AUDIO -> R.string.cat_audio
        KindGroup.DOCS -> R.string.cat_docs
        KindGroup.ARCHIVES -> R.string.cat_archives
        KindGroup.APKS -> R.string.cat_apks
        KindGroup.FOLDERS -> R.string.filter_folders
    }

    private fun dateLabel(d: Int): Int = when (d) {
        1 -> R.string.filter_today
        7 -> R.string.filter_week
        30 -> R.string.filter_month
        365 -> R.string.filter_year
        -30 -> R.string.filter_older_month
        -365 -> R.string.filter_older_year
        else -> R.string.filter_any_date
    }

    private fun fill(activity: Activity, spinner: Spinner, items: List<String>, selected: Int) {
        val adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(selected.coerceAtLeast(0))
    }

    fun show(activity: Activity, current: SearchFilter, onApply: (SearchFilter) -> Unit) {
        val binding = DialogSearchFilterBinding.inflate(LayoutInflater.from(activity))
        val groups = KindGroup.entries

        fill(activity, binding.spType, groups.map { activity.getString(typeLabel(it)) }, groups.indexOf(current.group))
        fill(
            activity, binding.spSize,
            sizes.map { if (it == 0L) activity.getString(R.string.filter_any_size) else activity.getString(R.string.filter_at_least, Formatters.size(it)) },
            sizes.indexOf(current.minSize)
        )
        fill(activity, binding.spDate, days.map { activity.getString(dateLabel(it)) }, days.indexOf(current.withinDays))
        binding.cbContent.isChecked = current.inContent

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.filter_title)
            .setView(binding.root)
            .setPositiveButton(R.string.filter_apply) { _, _ ->
                onApply(
                    SearchFilter(
                        group = groups[binding.spType.selectedItemPosition.coerceIn(0, groups.size - 1)],
                        minSize = sizes[binding.spSize.selectedItemPosition.coerceIn(0, sizes.size - 1)],
                        withinDays = days[binding.spDate.selectedItemPosition.coerceIn(0, days.size - 1)],
                        inContent = binding.cbContent.isChecked
                    )
                )
            }
            .setNeutralButton(R.string.filter_reset) { _, _ -> onApply(SearchFilter.NONE) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
