package com.example.explorerpro.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivitySettingsBinding
import com.example.explorerpro.util.AllFiles
import com.example.explorerpro.util.AppLock
import com.example.explorerpro.util.Prefs

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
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
        binding.swHidden.setOnCheckedChangeListener { _, checked -> Prefs.setShowHidden(this, checked) }
        binding.swThumbs.setOnCheckedChangeListener { _, checked -> Prefs.setThumbs(this, checked) }
        binding.swConfirmDelete.setOnCheckedChangeListener { _, checked -> Prefs.setConfirmDelete(this, checked) }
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
    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }
}
