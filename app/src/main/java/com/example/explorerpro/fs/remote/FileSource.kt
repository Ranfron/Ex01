// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.io.Closeable
import java.io.InputStream

/** One file or folder on any storage: the phone, an SMB share, an SFTP server or a WebDAV server. */
data class FileItem(
    val name: String,
    /** Full path inside that storage. "/" is its top. Phone paths are absolute device paths. */
    val path: String,
    val isDir: Boolean,
    val size: Long,
    /** Last change in milliseconds since 1970, 0 when unknown. */
    val modified: Long
)

/**
 * The one interface every storage implements, so browsing, copying, moving and deleting work the same
 * way for the phone and for every network protocol. All calls block: run them on a background thread.
 * Failures are thrown as IOException (or a library exception) with a readable message.
 */
interface FileSource : Closeable {
    fun list(path: String): List<FileItem>

    /** Null when nothing exists at [path]. */
    fun stat(path: String): FileItem?

    /** Opens a file for reading. Closing the returned stream also releases the file. */
    fun openRead(path: String): InputStream

    /** Opens a file for reading from byte [offset] on. Used to continue an interrupted download. */
    fun openRead(path: String, offset: Long): InputStream = openRead(path).also { skipFully(it, offset) }

    /** Creates or overwrites the file at [path]. [size] is -1 when unknown. [input] is not closed here. */
    fun write(path: String, input: InputStream, size: Long)

    /** Creates one folder. Does nothing when it already exists. The parent folder must exist. */
    fun mkdir(path: String)

    fun delete(path: String, recursive: Boolean)

    /** Default: copy, then delete the original. Storages with a native rename override this. */
    fun rename(from: String, to: String) {
        Transfer.copy(this, from, this, to, Transfer.Progress {})
        delete(from, recursive = true)
    }
}

object RemotePaths {
    /** "/music" + "a.mp3" gives "/music/a.mp3". Works for the top folder too. */
    fun childOf(dir: String, name: String): String =
        if (dir.isEmpty() || dir == "/") "/$name" else dir.trimEnd('/') + "/" + name

    fun parentOf(path: String): String = path.trimEnd('/').substringBeforeLast('/', "").ifEmpty { "/" }

    /** A single name that is safe to create: not blank, not "." or "..", no slashes, no control characters. */
    fun isSafeName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.code < 32 }

    /** Starts with "/" and has no trailing "/". The top is "/". */
    fun normalize(path: String): String = "/" + path.trim('/')
}

/** Reads and throws away [bytes] bytes, for storages that cannot start in the middle of a file. */
internal fun skipFully(input: InputStream, bytes: Long) {
    var left = bytes
    while (left > 0) {
        val skipped = input.skip(left)
        if (skipped > 0) {
            left -= skipped
        } else {
            if (input.read() < 0) break
            left--
        }
    }
}
