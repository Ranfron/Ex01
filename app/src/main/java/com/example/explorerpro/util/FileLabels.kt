// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.example.explorerpro.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The rules of colour labels: each path has one label number, and 0 means no label.
 * Stored as text entries "number|path". Pure logic, unit tested.
 */
object LabelRules {
    const val NONE = 0
    const val COUNT = 6

    fun entry(path: String, index: Int): String = "$index|$path"

    /** The path and label number in a stored entry, or null when the entry is broken. */
    fun decode(entry: String): Pair<String, Int>? {
        val bar = entry.indexOf('|')
        if (bar <= 0) return null
        val index = entry.substring(0, bar).toIntOrNull() ?: return null
        if (index !in 1..COUNT) return null
        return entry.substring(bar + 1) to index
    }

    fun toMap(entries: Set<String>): Map<String, Int> = entries.mapNotNull { decode(it) }.toMap()

    /** The stored entries after giving [paths] the label [index]. [NONE] removes the label; other paths are kept. */
    /** The stored entries after the path [from] became [to]: the same path, or a path inside it (a renamed folder). */
    fun migrate(entries: Set<String>, from: String, to: String): Set<String> =
        entries.map { item ->
            val decoded = decode(item) ?: return@map item
            val (path, index) = decoded
            val moved = when {
                path == from -> to
                path.startsWith("$from/") -> to + path.substring(from.length)
                else -> null
            }
            if (moved == null) item else entry(moved, index)
        }.toSet()

    /** The stored entries whose file [exists]. Broken entries are dropped. */
    fun purge(entries: Set<String>, exists: (String) -> Boolean): Set<String> =
        entries.filter { item ->
            val decoded = decode(item) ?: return@filter false
            exists(decoded.first)
        }.toSet()

    fun update(entries: Set<String>, paths: Collection<String>, index: Int): Set<String> {
        val changing = paths.toSet()
        val kept = entries.filter { entry ->
            val decoded = decode(entry)
            decoded == null || decoded.first !in changing
        }.toMutableSet()
        if (index in 1..COUNT) changing.forEach { kept.add(entry(it, index)) }
        return kept
    }
}

/** Colour labels for files, shown as a tint on the icon. Saved in the app only, never inside the files. */
object FileLabels {
    private const val PREFS = "file_labels"
    private const val KEY = "entries"

    private val COLORS = intArrayOf(
        0xFFE53935.toInt(), // red
        0xFFFB8C00.toInt(), // orange
        0xFFFDD835.toInt(), // yellow
        0xFF43A047.toInt(), // green
        0xFF1E88E5.toInt(), // blue
        0xFF8E24AA.toInt()  // purple
    )
    private val NAMES = intArrayOf(
        R.string.label_red, R.string.label_orange, R.string.label_yellow,
        R.string.label_green, R.string.label_blue, R.string.label_purple
    )

    /** The colour of label [index], from 1 to [LabelRules.COUNT]. */
    fun colorOf(index: Int): Int = COLORS[index - 1]

    fun all(context: Context): Map<String, Int> = LabelRules.toMap(stored(context))

    fun set(context: Context, paths: Collection<String>, index: Int) {
        val updated = LabelRules.update(stored(context), paths, index)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, updated).apply()
    }

    /** Asks for one colour (or none) and gives it to every path. */
    fun pickColor(activity: AppCompatActivity, paths: List<String>, onDone: () -> Unit) {
        val names = arrayOf(activity.getString(R.string.label_none)) + NAMES.map { activity.getString(it) }
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.label_title)
            .setItems(names) { _, which ->
                set(activity, paths, which)
                onDone()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Moves the labels of [from] (and of what is inside it) to [to]. */
    fun migrate(context: Context, from: String, to: String) {
        val updated = LabelRules.migrate(stored(context), from, to)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, updated).apply()
    }

    /** Drops the labels of files that no longer exist. Saved-search and other non-file keys are not local paths. */
    fun purge(context: Context) {
        val kept = LabelRules.purge(stored(context)) { path -> path.startsWith("saf|") || java.io.File(path).exists() }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, kept).apply()
    }

    private fun stored(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY, emptySet()).orEmpty()
}
