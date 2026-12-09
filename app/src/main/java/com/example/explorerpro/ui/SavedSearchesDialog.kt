// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.explorerpro.R
import com.example.explorerpro.fs.SavedSearch
import com.example.explorerpro.fs.SearchFilter
import com.example.explorerpro.util.SavedSearches
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Saves the open search and lists the saved ones, so one can be run again. */
object SavedSearchesDialog {

    fun save(activity: AppCompatActivity, query: String, filter: SearchFilter) {
        if (query.isBlank() && !filter.anything) {
            Toast.makeText(activity, R.string.saved_search_nothing, Toast.LENGTH_LONG).show()
            return
        }
        val added = SavedSearches.add(activity, SavedSearch(query.trim(), filter))
        Toast.makeText(activity, if (added) R.string.saved_search_saved else R.string.saved_search_exists, Toast.LENGTH_SHORT).show()
    }

    fun show(activity: AppCompatActivity, onRun: (SavedSearch) -> Unit) {
        val items = SavedSearches.all(activity)
        if (items.isEmpty()) {
            Toast.makeText(activity, R.string.saved_search_none, Toast.LENGTH_LONG).show()
            return
        }
        val labels = items.map { s ->
            val name = if (s.query.isBlank()) activity.getString(R.string.saved_search_everything) else s.query
            if (s.filter.active) "$name  •" else name
        }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.saved_searches_menu)
            .setItems(labels) { _, which -> onRun(items[which]) }
            .setNeutralButton(R.string.saved_search_forget) { _, _ -> SavedSearches.clear(activity) }
            .setNegativeButton(R.string.close, null)
            .show()
    }
}
