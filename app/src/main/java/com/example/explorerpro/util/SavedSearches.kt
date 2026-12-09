// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import android.content.Context
import com.example.explorerpro.fs.SavedSearch
import com.example.explorerpro.fs.SavedSearchCodec

/** The saved searches, kept in the app's own preferences as one line per search. */
object SavedSearches {

    private const val PREFS = "saved_searches"
    private const val KEY = "items"

    fun all(context: Context): List<SavedSearch> {
        val text = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null).orEmpty()
        return if (text.isEmpty()) emptyList() else SavedSearchCodec.decodeAll(text.split('\n'))
    }

    /** Adds a search unless the same one is saved already. False when it was there. */
    fun add(context: Context, search: SavedSearch): Boolean {
        val current = all(context)
        if (search in current) return false
        write(context, current + search)
        return true
    }

    fun clear(context: Context) = write(context, emptyList())

    private fun write(context: Context, list: List<SavedSearch>) {
        val text = SavedSearchCodec.encodeAll(list).joinToString("\n")
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, text).apply()
    }
}
