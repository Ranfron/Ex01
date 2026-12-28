// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import com.google.android.material.color.MaterialColors
import android.graphics.drawable.StateListDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.Drawable
import android.graphics.Color
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivitySettingsBinding
import android.content.Intent
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import androidx.core.content.ContextCompat
import com.example.explorerpro.util.AllFiles
import com.example.explorerpro.util.AppLock
import com.example.explorerpro.util.Prefs

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        binding.toolbar.setNavigationOnClickListener { finish() }

        // current values first, listeners after (so setting a value does not trigger a listener)
        when (Prefs.language(this)) {
            Prefs.LANG_HI -> binding.rbHindi.isChecked = true
            Prefs.LANG_HINGLISH -> binding.rbHinglish.isChecked = true
            else -> binding.rbEnglish.isChecked = true
        }
        when (Prefs.themeMode(this)) {
            AppCompatDelegate.MODE_NIGHT_NO -> binding.rbThemeLight.isChecked = true
            AppCompatDelegate.MODE_NIGHT_YES -> binding.rbThemeDark.isChecked = true
            else -> binding.rbThemeSystem.isChecked = true
        }
        binding.swHidden.isChecked = Prefs.showHidden(this)
        binding.swThumbs.isChecked = Prefs.thumbs(this)
        binding.swConfirmDelete.isChecked = Prefs.confirmDelete(this)
        binding.swFoldersFirst.isChecked = Prefs.foldersFirst(this)
        binding.swGrid.isChecked = Prefs.grid(this)
        binding.swViewers.isChecked = Prefs.viewers(this)
        binding.swTrash.isChecked = Prefs.useTrash(this)
        binding.swAppLock.isChecked = Prefs.appLock(this)
        when (Prefs.conflict(this)) {
            1 -> binding.rbReplace.isChecked = true
            2 -> binding.rbSkip.isChecked = true
            else -> binding.rbKeepBoth.isChecked = true
        }
        binding.tvVersion.text = getString(R.string.app_version, versionName())

        binding.rgLanguage.setOnCheckedChangeListener { _, checkedId ->
            val tag = when (checkedId) {
                R.id.rbHindi -> Prefs.LANG_HI
                R.id.rbHinglish -> Prefs.LANG_HINGLISH
                else -> Prefs.LANG_EN
            }
            if (tag != Prefs.language(this)) {
                Prefs.setLanguage(this, tag)
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag)) // restarts the screens
            }
        }
        binding.rgTheme.setOnCheckedChangeListener { _, checkedId ->
            val mode = when (checkedId) {
                R.id.rbThemeLight -> AppCompatDelegate.MODE_NIGHT_NO
                R.id.rbThemeDark -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            if (mode != Prefs.themeMode(this)) {
                Prefs.setThemeMode(this, mode)
                AppCompatDelegate.setDefaultNightMode(mode)
            }
        }
        setupAccentPicker()
        setupAmoled()
        binding.swHidden.setOnCheckedChangeListener { _, checked -> Prefs.setShowHidden(this, checked) }
        binding.swAdvanced.isChecked = Prefs.advanced(this)
        binding.swAdvanced.setOnCheckedChangeListener { _, checked -> Prefs.setAdvanced(this, checked) }
        binding.swThumbs.setOnCheckedChangeListener { _, checked -> Prefs.setThumbs(this, checked) }
        binding.swConfirmDelete.setOnCheckedChangeListener { _, checked -> Prefs.setConfirmDelete(this, checked) }
        binding.swFoldersFirst.setOnCheckedChangeListener { _, checked -> Prefs.setFoldersFirst(this, checked) }
        binding.swGrid.setOnCheckedChangeListener { _, checked -> Prefs.setGrid(this, checked) }
        binding.swViewers.setOnCheckedChangeListener { _, checked -> Prefs.setViewers(this, checked) }
        binding.swTrash.setOnCheckedChangeListener { _, checked -> Prefs.setUseTrash(this, checked) }
        binding.swAppLock.setOnCheckedChangeListener { button, checked ->
            if (checked && !AppLock.deviceHasLock(this)) {
                button.isChecked = false // this runs the listener again with "false", which saves it
                Toast.makeText(this, R.string.lock_no_screenlock, Toast.LENGTH_LONG).show()
            } else {
                Prefs.setAppLock(this, checked)
                if (checked) AppLock.markUnlocked() // the person who just switched it on is already in
            }
        }
        binding.rgConflict.setOnCheckedChangeListener { _, checkedId ->
            val value = when (checkedId) {
                R.id.rbReplace -> 1
                R.id.rbSkip -> 2
                else -> 0
            }
            Prefs.setConflict(this, value)
        }
        binding.btnAccess.setOnClickListener { AllFiles.openSettings(this) }
    }

    override fun onResume() {
        super.onResume()
        // The user may come back from the Android settings screen.
        binding.tvAccess.setText(if (AllFiles.granted(this)) R.string.access_on else R.string.access_off)
    }

    @Suppress("DEPRECATION")
    /** The accent swatches. Picking one restarts the app, so every open screen gets the new colours. */
    private fun setupAccentPicker() {
        val density = resources.displayMetrics.density
        val swatches = linkedMapOf(
            binding.rbAccSapphire to R.color.brand_primary,
            binding.rbAccMonsoon to R.color.accent_monsoon_primary,
            binding.rbAccSaffron to R.color.accent_saffron_primary,
            binding.rbAccLotus to R.color.accent_lotus_primary,
            binding.rbAccPeepal to R.color.accent_peepal_primary,
            binding.rbAccGraphite to R.color.accent_graphite_primary,
            binding.rbAccRuby to R.color.accent_ruby_primary,
            binding.rbAccEmber to R.color.accent_ember_primary,
            binding.rbAccGold to R.color.accent_gold_primary,
            binding.rbAccLime to R.color.accent_lime_primary,
            binding.rbAccOcean to R.color.accent_ocean_primary,
            binding.rbAccIndigo to R.color.accent_indigo_primary,
            binding.rbAccOrchid to R.color.accent_orchid_primary,
            binding.rbAccCocoa to R.color.accent_cocoa_primary
        )
        for ((button, colorRes) in swatches) {
            val color = ContextCompat.getColor(this, colorRes)
            button.background = swatch {
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(color)
                }
            }
        }
        // the wallpaper choice has no colour of its own: a sweep of several
        binding.rbAccDynamic.background = swatch {
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                gradientType = GradientDrawable.SWEEP_GRADIENT
                colors = intArrayOf(
                    0xFFE5484D.toInt(), 0xFFFFC53D.toInt(), 0xFF30A46C.toInt(), 0xFF3E63DD.toInt(), 0xFFE5484D.toInt()
                )
            }
        }
        // Wallpaper colours need Android 12 (API 31). Older phones do not see the option.
        binding.rbAccDynamic.visibility =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) View.VISIBLE else View.GONE

        // a colour of the user's own, also Android 12 and newer
        binding.rbAccCustom.visibility = binding.rbAccDynamic.visibility
        binding.rbAccCustom.background = swatch {
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Prefs.customAccent(this@SettingsActivity))
                setStroke((3 * density).toInt(), Color.WHITE, 4 * density, 3 * density) // dashed: "pick your own"
            }
        }

        binding.rgAccent.check(
            when (Prefs.accent(this)) {
                "custom" -> R.id.rbAccCustom
                "monsoon" -> R.id.rbAccMonsoon
                "saffron" -> R.id.rbAccSaffron
                "lotus" -> R.id.rbAccLotus
                "peepal" -> R.id.rbAccPeepal
                "graphite" -> R.id.rbAccGraphite
                "ruby" -> R.id.rbAccRuby
                "ember" -> R.id.rbAccEmber
                "gold" -> R.id.rbAccGold
                "lime" -> R.id.rbAccLime
                "ocean" -> R.id.rbAccOcean
                "indigo" -> R.id.rbAccIndigo
                "orchid" -> R.id.rbAccOrchid
                "cocoa" -> R.id.rbAccCocoa
                "dynamic" -> R.id.rbAccDynamic
                else -> R.id.rbAccSapphire
            }
        )
        // name the colour in use and bring its swatch into view
        val inUse: View? = binding.rgAccent.findViewById(binding.rgAccent.checkedRadioButtonId)
        if (inUse != null) {
            binding.tvAccentName.text = inUse.contentDescription
            binding.svAccent.post {
                val x = inUse.left - (binding.svAccent.width - inUse.width) / 2
                binding.svAccent.scrollTo(x.coerceAtLeast(0), 0)
            }
        }
        val idBefore = binding.rgAccent.checkedRadioButtonId
        // the custom swatch opens its dialog on every tap, also when it is already the one in use
        binding.rbAccCustom.setOnClickListener { pickCustomAccent(idBefore) }
        binding.rgAccent.setOnCheckedChangeListener { _, checkedId ->
            val picked = accentFor(checkedId)
            if (picked != "custom" && picked != Prefs.accent(this)) {
                Prefs.setAccent(this, picked)
                restartForColours()
            }
        }
    }

    /** Start again from the main screen, so no open screen keeps the old colours. */
    private fun restartForColours() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
    }

    /** A hue slider and a hex field; either one is enough to choose a colour. */
    private fun pickCustomAccent(idBefore: Int) {
        val density = resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        fun hexOf(color: Int) = String.format(Locale.US, "#%06X", color and 0xFFFFFF)
        val start = Prefs.customAccent(this)
        val preview = View(this)
        fun paint(color: Int) {
            preview.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
            }
        }
        paint(start)
        val hex = EditText(this).apply {
            setText(hexOf(start))
            isSingleLine = true
            gravity = Gravity.CENTER
        }
        hex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, from: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, from: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                AccentTheme.parseHex(s?.toString().orEmpty())?.let { paint(it) }
            }
        })
        val hsv = FloatArray(3)
        Color.colorToHSV(start, hsv)
        val hue = SeekBar(this).apply {
            max = 359
            progress = hsv[0].toInt()
        }
        hue.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
                if (fromUser) hex.setText(hexOf(Color.HSVToColor(floatArrayOf(value.toFloat(), 0.75f, 0.85f))))
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {}
            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(24), px(16), px(24), 0)
            addView(preview, LinearLayout.LayoutParams(px(64), px(64)))
            addView(hue, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(48)))
            addView(hex, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val back = { binding.rgAccent.check(idBefore) }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accent_custom)
            .setView(box)
            .setNegativeButton(R.string.cancel) { _, _ -> back() }
            .setOnCancelListener { back() }
            .setPositiveButton(R.string.ok) { _, _ ->
                val color = AccentTheme.parseHex(hex.text.toString())
                if (color == null) {
                    back()
                } else {
                    Prefs.setCustomAccent(this, color)
                    Prefs.setAccent(this, "custom")
                    restartForColours()
                }
            }
            .show()
    }

    /** Pure black in dark mode. Like the accent picker, a change starts the app again so no open screen keeps the old look. */
    private fun setupAmoled() {
        binding.swAmoled.isChecked = Prefs.amoled(this)
        binding.swAmoled.setOnCheckedChangeListener { _, checked ->
            if (checked != Prefs.amoled(this)) {
                Prefs.setAmoled(this, checked)
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
            }
        }
    }

    /** A round colour sample for a radio button; a ring marks the one in use. */
    private fun swatch(dot: () -> GradientDrawable): Drawable {
        val density = resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            setStroke(px(2), MaterialColors.getColor(binding.root, com.google.android.material.R.attr.colorOnSurface))
        }
        val picked = LayerDrawable(arrayOf<Drawable>(InsetDrawable(ring, px(3)), InsetDrawable(dot(), px(8))))
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked), picked)
            addState(intArrayOf(), InsetDrawable(dot(), px(7)))
        }
    }

    private fun accentFor(checkedId: Int): String = when (checkedId) {
        R.id.rbAccCustom -> "custom"
        R.id.rbAccMonsoon -> "monsoon"
        R.id.rbAccSaffron -> "saffron"
        R.id.rbAccLotus -> "lotus"
        R.id.rbAccPeepal -> "peepal"
        R.id.rbAccGraphite -> "graphite"
        R.id.rbAccRuby -> "ruby"
        R.id.rbAccEmber -> "ember"
        R.id.rbAccGold -> "gold"
        R.id.rbAccLime -> "lime"
        R.id.rbAccOcean -> "ocean"
        R.id.rbAccIndigo -> "indigo"
        R.id.rbAccOrchid -> "orchid"
        R.id.rbAccCocoa -> "cocoa"
        R.id.rbAccDynamic -> "dynamic"
        else -> "sapphire"
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }
}
