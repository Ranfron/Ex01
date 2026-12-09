// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File

/**
 * Where an entry lives. A local item is reached through java.io.File. An item inside a folder the user granted
 * with the system picker is reached through its tree URI and document id (ContentResolver). Pure data, no Android
 * types, so it is unit tested on the JVM.
 */
sealed interface Source {

    /** A normal file or folder on this phone. */
    data class Local(val file: File) : Source

    /** An item inside a folder granted with the system picker. [treeUri] and [documentId] are the strings the system gave. */
    data class Saf(val treeUri: String, val documentId: String, val displayName: String) : Source

    /** A key that is unique per item: the path for a local item, "saf|tree|document" for a granted-folder item. */
    val key: String
        get() = when (this) {
            is Local -> file.path
            is Saf -> "saf|$treeUri|$documentId"
        }

    /** The name shown for the item. */
    val name: String
        get() = when (this) {
            is Local -> file.name
            is Saf -> displayName
        }
}
