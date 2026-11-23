package com.example.explorerpro

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.example.explorerpro.util.Prefs

class App : Application() {

    override fun onCreate() {
        super.onCreate()
        // Theme and language the user picked in Settings (English is the default).
        AppCompatDelegate.setDefaultNightMode(Prefs.themeMode(this))
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(Prefs.language(this)))
    }
}
