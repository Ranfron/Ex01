// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import com.example.explorerpro.ui.ReadingMemory
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import com.example.explorerpro.fs.FolderView
import com.example.explorerpro.fs.FolderViews
import com.example.explorerpro.fs.SortBy

/** The user preferences of the app, all in one SharedPreferences file. */
object Prefs {
    private const val FILE = "settings"

    /** The language tags the app knows. English is the default, whatever the phone says. */
    const val LANG_EN = "en"
    const val LANG_HI = "hi"
    const val LANG_HINGLISH = "hi-Latn"

    private fun sp(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun language(context: Context): String {
        val saved = sp(context).getString("language", LANG_EN) ?: LANG_EN
        return if (saved == LANG_HI || saved == LANG_HINGLISH) saved else LANG_EN
    }

    fun setLanguage(context: Context, tag: String) {
        sp(context).edit().putString("language", tag).apply()
    }

    /** One of AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, MODE_NIGHT_NO, MODE_NIGHT_YES. */
    fun themeMode(context: Context): Int =
        sp(context).getInt("theme", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)

    fun setThemeMode(context: Context, mode: Int) {
        sp(context).edit().putInt("theme", mode).apply()
    }

    fun sortBy(context: Context): SortBy =
        SortBy.entries.getOrElse(sp(context).getInt("sort", 0)) { SortBy.NAME }

    fun setSortBy(context: Context, by: SortBy) {
        sp(context).edit().putInt("sort", by.ordinal).apply()
    }

    /** The sort and view a single folder was given with "This folder only" (see [FolderViews]); null = the app-wide choice applies. */
    fun folderView(context: Context, path: String): FolderView? =
        FolderViews.parse(sp(context).getString("folder_views", "") ?: "")[path]

    fun setFolderView(context: Context, path: String, view: FolderView) {
        val map = FolderViews.parse(sp(context).getString("folder_views", "") ?: "")
        FolderViews.put(map, path, view)
        sp(context).edit().putString("folder_views", FolderViews.serialize(map)).apply()
    }

    fun clearFolderView(context: Context, path: String) {
        val map = FolderViews.parse(sp(context).getString("folder_views", "") ?: "")
        if (map.remove(path) != null) sp(context).edit().putString("folder_views", FolderViews.serialize(map)).apply()
    }

    /** The text size (sp) a viewer was last left at, set by pinching. [key] names the viewer ("editor", "markdown", "hex"). */
    fun textSize(context: Context, key: String, default: Float): Float =
        sp(context).getFloat("text_size_$key", default)

    fun setTextSize(context: Context, key: String, size: Float) {
        sp(context).edit().putFloat("text_size_$key", size).apply()
    }

    /** Where the reader stopped in a file (see ReadingMemory); null when it was never opened. */
    fun readingPlace(context: Context, path: String): String? =
        ReadingMemory.parse(sp(context).getString("reading_places", "") ?: "")[path]

    fun setReadingPlace(context: Context, path: String, value: String) {
        val map = ReadingMemory.parse(sp(context).getString("reading_places", "") ?: "")
        ReadingMemory.put(map, path, value)
        sp(context).edit().putString("reading_places", ReadingMemory.serialize(map)).apply()
    }

    /** Columns of the file grid set by pinching; 0 = as many as fit. */
    fun gridSpan(context: Context): Int = sp(context).getInt("grid_span", 0)

    fun setGridSpan(context: Context, span: Int) {
        sp(context).edit().putInt("grid_span", span).apply()
    }

    /** Reader settings that stay: PDF with light and dark swapped, and the screen kept on while reading. */
    fun readerNight(context: Context): Boolean = sp(context).getBoolean("reader_night", false)

    fun setReaderNight(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("reader_night", value).apply()
    }

    fun readerAwake(context: Context): Boolean = sp(context).getBoolean("reader_awake", false)

    fun setReaderAwake(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("reader_awake", value).apply()
    }

    fun sortDesc(context: Context): Boolean = sp(context).getBoolean("sort_desc", false)

    fun setSortDesc(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("sort_desc", value).apply()
    }

    fun grid(context: Context): Boolean = sp(context).getBoolean("grid", false)

    fun setGrid(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("grid", value).apply()
    }

    fun advanced(context: Context): Boolean = sp(context).getBoolean("advanced", false)
    fun setAdvanced(context: Context, value: Boolean) = sp(context).edit().putBoolean("advanced", value).apply()

    fun showHidden(context: Context): Boolean = sp(context).getBoolean("hidden", false)

    fun setShowHidden(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("hidden", value).apply()
    }

    fun thumbs(context: Context): Boolean = sp(context).getBoolean("thumbs", true)

    fun setThumbs(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("thumbs", value).apply()
    }

    fun confirmDelete(context: Context): Boolean = sp(context).getBoolean("confirm_delete", true)

    fun setConfirmDelete(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("confirm_delete", value).apply()
    }

    /** Folders are listed before files (on by default). */
    fun foldersFirst(context: Context): Boolean = sp(context).getBoolean("folders_first", true)

    fun setFoldersFirst(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("folders_first", value).apply()
    }

    /** The editor shows line numbers. */
    fun editorLineNumbers(context: Context): Boolean = sp(context).getBoolean("editor_line_numbers", false)

    fun setEditorLineNumbers(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("editor_line_numbers", value).apply()
    }

    /** The editor colours source code. */
    fun editorHighlight(context: Context): Boolean = sp(context).getBoolean("editor_highlight", true)

    fun setEditorHighlight(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("editor_highlight", value).apply()
    }

    /** Pictures, videos, audio and PDFs open in the built-in viewers. */
    fun viewers(context: Context): Boolean = sp(context).getBoolean("viewers", true)

    fun setViewers(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("viewers", value).apply()
    }

    /** Delete moves files to the trash first. */
    fun useTrash(context: Context): Boolean = sp(context).getBoolean("use_trash", true)

    fun setUseTrash(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("use_trash", value).apply()
    }

    /** What happens when a pasted file already exists: 0 = keep both, 1 = replace, 2 = skip. */
    fun conflict(context: Context): Int = sp(context).getInt("conflict", 0)

    fun setConflict(context: Context, value: Int) {
        sp(context).edit().putInt("conflict", value).apply()
    }

    /** Ask for the phone's screen lock when the app opens. */
    fun appLock(context: Context): Boolean = sp(context).getBoolean("app_lock", false)

    fun setAppLock(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("app_lock", value).apply()
    }

    /** The Wi-Fi server lets the browser upload files. */
    fun serverUpload(context: Context): Boolean = sp(context).getBoolean("server_upload", true)

    fun setServerUpload(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("server_upload", value).apply()
    }

    /** Also start an FTP server next to the web server. */
    fun serverFtp(context: Context): Boolean = sp(context).getBoolean("server_ftp", false)

    fun setServerFtp(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("server_ftp", value).apply()
    }

    fun serverSftp(context: Context): Boolean = sp(context).getBoolean("server_sftp", false)

    fun setServerSftp(context: Context, value: Boolean) {
        sp(context).edit().putBoolean("server_sftp", value).apply()
    }

    fun bookmarks(context: Context): List<String> = readList(context, "bookmarks")

    fun setBookmarks(context: Context, list: List<String>) = writeList(context, "bookmarks", list)

    fun tabs(context: Context): List<String> = readList(context, "tabs")

    fun setTabs(context: Context, list: List<String>) = writeList(context, "tabs", list)

    fun activeTab(context: Context): Int = sp(context).getInt("active_tab", 0)

    fun setActiveTab(context: Context, index: Int) {
        sp(context).edit().putInt("active_tab", index).apply()
    }

    private fun readList(context: Context, key: String): List<String> =
        (sp(context).getString(key, "") ?: "").split('\n').filter { it.isNotBlank() }

    private fun writeList(context: Context, key: String, list: List<String>) {
        sp(context).edit().putString(key, list.joinToString("\n")).apply()
    }

    /** The accent the user picked: sapphire (default), monsoon, saffron, lotus, peepal, graphite, ruby, ember, gold, lime, ocean, indigo, orchid, cocoa or dynamic. */
    fun accent(context: Context): String = sp(context).getString("accent", "sapphire") ?: "sapphire"

    /** The source colour of the "custom" accent. */
    fun customAccent(context: Context): Int = sp(context).getInt("customAccent", 0xFF1E88E5.toInt())

    fun setCustomAccent(context: Context, color: Int) {
        sp(context).edit().putInt("customAccent", color).apply()
    }

    fun setAccent(context: Context, id: String) {
        sp(context).edit().putString("accent", id).apply()
    }

    /** Pure black background in dark mode, for OLED and AMOLED screens. Off by default. */
    fun amoled(context: Context): Boolean = sp(context).getBoolean("amoled", false)

    fun setAmoled(context: Context, on: Boolean) {
        sp(context).edit().putBoolean("amoled", on).apply()
    }
}
