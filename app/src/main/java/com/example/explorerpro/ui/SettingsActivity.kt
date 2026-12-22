// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivitySettingsBinding
import android.content.Intent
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
            val dot = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(this@SettingsActivity, colorRes))
                setSize((20 * density).toInt(), (20 * density).toInt())
            }
            button.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null)
        }
        // Wallpaper colours need Android 12 (API 31). Older phones do not see the option.
        binding.rbAccDynamic.visibility =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) View.VISIBLE else View.GONE

        binding.rgAccent.check(
            when (Prefs.accent(this)) {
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
        binding.rgAccent.setOnCheckedChangeListener { _, checkedId ->
            val picked = accentFor(checkedId)
            if (picked != Prefs.accent(this)) {
                Prefs.setAccent(this, picked)
                // Start again from the main screen, so no open screen keeps the old colours.
                startActivity(
                    Intent(this, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
            }
        }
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

    private fun accentFor(checkedId: Int): String = when (checkedId) {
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
