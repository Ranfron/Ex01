// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.example.explorerpro.transfer.BackupScheduler
import com.example.explorerpro.ui.CrashReporter
import com.example.explorerpro.util.AppLock
import com.example.explorerpro.util.Prefs

class App : Application() {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // First thing of all, before the system starts its own helpers (such as the WorkManager initializer):
        // a failure while the app starts up is then written down and shown on the crash screen, not lost.
        if (!CrashReporter.isCrashProcess()) CrashReporter.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(com.example.explorerpro.ui.Polish)
        // The extra process that only shows the crash screen must stay minimal: no lock, no scheduling.
        if (CrashReporter.isCrashProcess()) return
        // None of these is worth losing the whole app over. If one fails, the problem is kept as a report
        // (offered at the next start) and the app still opens.
        guard("app lock") { AppLock.install(this) }
        // Theme and language the user picked in Settings (English is the default).
        guard("theme") { AppCompatDelegate.setDefaultNightMode(Prefs.themeMode(this)) }
        guard("language") { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(Prefs.language(this))) }
        guard("backup schedule") { BackupScheduler.refresh(this) }
    }

    private inline fun guard(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            CrashReporter.keep(this, what, e)
        }
    }
}
