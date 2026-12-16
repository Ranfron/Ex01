// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import com.example.explorerpro.R
import com.example.explorerpro.util.Prefs
import com.google.android.material.color.DynamicColors

/**
 * Applies the accent colour the user picked. Call it first in onCreate, BEFORE super.onCreate.
 * Every palette is checked for contrast by docs/tools/contrast_check.py.
 */
object AccentTheme {

    fun apply(activity: Activity) {
        activity.setTheme(
            when (Prefs.accent(activity)) {
                "monsoon" -> R.style.Theme_ExplorerPro_Monsoon
                "saffron" -> R.style.Theme_ExplorerPro_Saffron
                "lotus" -> R.style.Theme_ExplorerPro_Lotus
                "peepal" -> R.style.Theme_ExplorerPro_Peepal
                "graphite" -> R.style.Theme_ExplorerPro_Graphite
                "ruby" -> R.style.Theme_ExplorerPro_Ruby
                "ember" -> R.style.Theme_ExplorerPro_Ember
                "gold" -> R.style.Theme_ExplorerPro_Gold
                "lime" -> R.style.Theme_ExplorerPro_Lime
                "ocean" -> R.style.Theme_ExplorerPro_Ocean
                "indigo" -> R.style.Theme_ExplorerPro_Indigo
                "orchid" -> R.style.Theme_ExplorerPro_Orchid
                "cocoa" -> R.style.Theme_ExplorerPro_Cocoa
                else -> R.style.Theme_ExplorerPro
            }
        )
        // Android 12 and newer: take the colours from the wallpaper. Older phones keep the chosen palette.
        if (Prefs.accent(activity) == "dynamic") DynamicColors.applyToActivityIfAvailable(activity)
        // Pure black in dark mode. The colour resolves to the normal background in light mode, so nothing changes there.
        if (Prefs.amoled(activity)) activity.theme.applyStyle(R.style.ThemeOverlay_ExplorerPro_Amoled, true)
    }
}
