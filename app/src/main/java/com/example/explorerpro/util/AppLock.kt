// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import android.app.Activity
import android.app.Application
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import com.example.explorerpro.R
import com.example.explorerpro.ui.ExternalActivity
import com.example.explorerpro.ui.MainActivity

/**
 * Optional app lock: when it is on, the app asks for the phone's own screen lock (PIN, pattern,
 * password or fingerprint) every time it comes back after more than [GRACE_MS] in the background.
 * No password of our own is stored anywhere. While the lock is on, no screen of the app can be
 * screenshotted and the recent-apps picture is blank.
 */
object AppLock {
    private const val GRACE_MS = 30_000L

    private var unlocked = false
    private var leftAt = 0L // 0 = the app is in front

    /** True while the system lock screen is showing, so it is never asked twice. */
    @Volatile
    var asking = false

    /** Call once from [Application.onCreate]: watches when the whole app goes to the background. */
    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var started = 0

            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0 && leftAt > 0L) {
                    if (SystemClock.elapsedRealtime() - leftAt > GRACE_MS) unlocked = false
                    leftAt = 0L
                }
                val lockOn = Prefs.appLock(activity)
                if (lockOn) {
                    activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                // A viewer or settings screen that comes back while locked is closed: the main screen
                // below it then asks for the lock.
                // (the screen for other apps asks for the lock itself, like the main screen)
                if (lockOn && !unlocked && !asking && activity !is MainActivity && activity !is ExternalActivity) {
                    activity.finish()
                }
            }

            override fun onActivityStopped(activity: Activity) {
                started--
                if (started <= 0 && !activity.isChangingConfigurations) leftAt = SystemClock.elapsedRealtime()
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun keyguard(context: Context): KeyguardManager? =
        context.getSystemService(KeyguardManager::class.java)

    /** The phone has a PIN, pattern, password or fingerprint set up. */
    fun deviceHasLock(context: Context): Boolean = keyguard(context)?.isDeviceSecure == true

    fun needed(context: Context): Boolean = Prefs.appLock(context) && !asking && !unlocked

    fun markUnlocked() {
        unlocked = true
        leftAt = 0L // the time spent on the lock screen does not count as time in the background
    }

    /**
     * The system screen that asks for the phone's lock, or null when the phone has none. (Android marks this call as
     * "deprecated" in favour of a separate biometric library, but it is still the one that accepts every kind of lock:
     * PIN, pattern, password and fingerprint, with no extra dependency.)
     */
    @Suppress("DEPRECATION")
    fun intent(context: Context): Intent? =
        keyguard(context)?.createConfirmDeviceCredentialIntent(
            context.getString(R.string.app_name),
            context.getString(R.string.lock_prompt)
        )
}
