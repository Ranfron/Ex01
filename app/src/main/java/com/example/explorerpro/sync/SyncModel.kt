// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.sync

/** One file or folder on one side, at one moment. Times are milliseconds since 1970. */
data class SyncEntry(val isDir: Boolean, val size: Long, val modified: Long)

/** What each side looked like after the last sync. Null means that side did not have the item. */
data class SyncRecord(val local: SyncEntry?, val remote: SyncEntry?)

/** How a file that changed on both sides is settled. */
enum class ConflictRule {
    /**
     * The newer copy wins. The older copy is kept in the .sync-conflicts folder on this phone,
     * so nothing is lost.
     */
    NEWER_WINS,

    /** Nothing is copied. The file is reported, and both copies stay as they are. */
    SKIP
}

/** One step of a sync. [rel] is the path inside the synced folder, with "/" as the separator. */
sealed interface SyncAction {
    val rel: String

    /** This phone's version goes to the connection (a folder is created there). */
    data class Upload(override val rel: String) : SyncAction

    /** The connection's version comes to this phone (a folder is created here). */
    data class Download(override val rel: String) : SyncAction

    /** Both changed and this phone's copy is newer: the connection's copy is kept aside, then this one is uploaded. */
    data class KeepLocal(override val rel: String) : SyncAction

    /** Both changed and the connection's copy is newer: this phone's copy is kept aside, then the other is downloaded. */
    data class KeepRemote(override val rel: String) : SyncAction

    /** Deleted on the connection, and deletion is allowed to follow. */
    data class DeleteLocal(override val rel: String) : SyncAction

    /** Deleted on this phone, and deletion is allowed to follow. */
    data class DeleteRemote(override val rel: String) : SyncAction

    /** Left alone on purpose. [reason] says why, in plain words. */
    data class Skip(override val rel: String, val reason: String) : SyncAction
}
