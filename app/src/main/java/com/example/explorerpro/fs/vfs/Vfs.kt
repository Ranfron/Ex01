// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.vfs

import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.Source
import java.io.InputStream

/** The same metadata for every kind of item. */
data class EntryMeta(val name: String, val isDir: Boolean, val size: Long, val modified: Long)

/**
 * One way of reaching files: the phone's own storage, a granted folder, later an archive or a cloud. The rest of the
 * app talks to items through this interface. Each implementation switches on [Source] and says so when a source is
 * not supported yet.
 */
interface Vfs {

    /** The items directly inside [folder], folders first. */
    suspend fun list(folder: Source): List<Entry>

    /** The metadata of one item. Throws when the item does not exist. */
    suspend fun stat(source: Source): EntryMeta

    /** Opens an item for reading. The caller closes the stream. */
    suspend fun read(source: Source): InputStream

    /** Writes [data] to [target], creating missing folders. Returns the number of bytes written. */
    suspend fun write(target: Source, data: InputStream): Long

    /** Deletes an item and, for a folder, everything in it. False when there was nothing to delete. */
    suspend fun delete(source: Source): Boolean

    /** Renames an item inside its folder and returns its new source. Refuses a name that already exists. */
    suspend fun rename(source: Source, newName: String): Source
}
