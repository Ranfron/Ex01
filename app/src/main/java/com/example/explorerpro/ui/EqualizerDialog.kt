// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.explorerpro.R
import com.example.explorerpro.media.EqualizerEngine
import com.example.explorerpro.media.EqualizerMath
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial

/** The equalizer: an on/off switch, a preset list, and one slider per band. Every change is heard at once. */
object EqualizerDialog {

    fun show(activity: AppCompatActivity) {
        if (!EqualizerEngine.isAvailable()) {
            Toast.makeText(activity, R.string.eq_nothing, Toast.LENGTH_LONG).show()
            return
        }
        val bands = EqualizerEngine.bands()
        if (bands.isEmpty()) {
            Toast.makeText(activity, R.string.eq_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        val app = activity.applicationContext
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
        }

        val enable = SwitchMaterial(activity).apply {
            setText(R.string.eq_enable)
            isChecked = EqualizerEngine.enabled(app)
            setOnCheckedChangeListener { _, on -> EqualizerEngine.setEnabled(app, on) }
        }
        box.addView(enable)

        val presetNames = EqualizerEngine.presets()
        val customIndex = presetNames.size
        val labels = presetNames + activity.getString(R.string.eq_custom)
        val spinner = Spinner(activity)
        spinner.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, labels)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        val current = EqualizerEngine.currentPreset(app)
        spinner.setSelection(if (current in 0 until customIndex) current else customIndex)
        box.addView(spinner)

        val sliders = ArrayList<SeekBar>()
        for (band in bands) {
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            row.addView(TextView(activity).apply {
                text = EqualizerMath.label(band.centerMilliHz)
                width = (72 * activity.resources.displayMetrics.density).toInt()
            })
            val slider = SeekBar(activity).apply {
                max = band.maxLevel - band.minLevel
                progress = band.level - band.minLevel
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        EqualizerEngine.setBand(app, band.index, progress + band.minLevel)
                        spinner.setSelection(customIndex)
                    }

                    override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

                    override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
                })
            }
            sliders.add(slider)
            row.addView(slider, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
        }

        fun refreshSliders() {
            EqualizerEngine.bands().forEachIndexed { i, band ->
                if (i < sliders.size) sliders[i].progress = band.level - band.minLevel
            }
        }

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                // The last entry is "Custom": it describes the sliders, it does not change them.
                if (position >= customIndex) return
                if (position == EqualizerEngine.currentPreset(app)) return
                EqualizerEngine.usePreset(app, position)
                refreshSliders()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.eq_title)
            .setView(box)
            .setNeutralButton(R.string.eq_reset) { _, _ ->
                if (customIndex > 0) {
                    EqualizerEngine.usePreset(app, 0)
                    spinner.setSelection(0)
                    refreshSliders()
                }
            }
            .setPositiveButton(R.string.net_ok, null)
            .show()
    }
}
