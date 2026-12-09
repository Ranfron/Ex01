// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import com.example.explorerpro.R
import com.example.explorerpro.databinding.DialogImageToolsBinding
import com.example.explorerpro.fs.ImageTools
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Asks how the copies of the chosen pictures should look: longest side, format and quality. */
object ImageToolsDialog {

    private val sides = intArrayOf(0, 3840, 2048, 1280, 800)
    private val qualities = intArrayOf(95, 85, 70, 50)
    private val formats = ImageTools.Format.entries

    private fun fill(activity: Activity, spinner: Spinner, items: List<String>, selected: Int) {
        val adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(selected)
    }

    fun show(activity: Activity, onOk: (maxSide: Int, format: ImageTools.Format, quality: Int) -> Unit) {
        val binding = DialogImageToolsBinding.inflate(LayoutInflater.from(activity))
        fill(
            activity, binding.spSize,
            sides.map { if (it == 0) activity.getString(R.string.img_size_original) else activity.getString(R.string.img_px, it) },
            3 // 1280 px is what most people want for sharing
        )
        fill(activity, binding.spFormat, formats.map { it.name }, 0)
        fill(
            activity, binding.spQuality,
            listOf(R.string.img_q_high, R.string.img_q_good, R.string.img_q_medium, R.string.img_q_low).map { activity.getString(it) },
            1
        )
        // PNG has no quality setting
        binding.spFormat.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                binding.spQuality.isEnabled = formats[position] != ImageTools.Format.PNG
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.img_title)
            .setView(binding.root)
            .setPositiveButton(R.string.img_start) { _, _ ->
                onOk(
                    sides[binding.spSize.selectedItemPosition.coerceIn(0, sides.size - 1)],
                    formats[binding.spFormat.selectedItemPosition.coerceIn(0, formats.size - 1)],
                    qualities[binding.spQuality.selectedItemPosition.coerceIn(0, qualities.size - 1)]
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
