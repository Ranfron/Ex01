// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.tags

/** The formats whose tags can be written safely (the same set Ordo Music edits). */
object TagEditRules {
    val editableExtensions = setOf("mp3", "flac", "ogg", "m4a", "m4b", "mp4")

    fun isEditableFormat(extension: String): Boolean = extension.lowercase() in editableExtensions
}
