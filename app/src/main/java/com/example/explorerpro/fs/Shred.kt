// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.io.RandomAccessFile
import java.security.SecureRandom
import java.util.Random
import java.util.UUID

/**
 * "Secure delete": the contents of a file are overwritten with random bytes before it is deleted, so an
 * undelete tool finds noise. It cannot reach copies the storage keeps for itself (wear levelling on flash
 * memory), backups, or the trash - the dialog says so.
 */
object Shred {

    /** Overwrites the whole file with random bytes, in place, and waits until they are written. */
    fun overwrite(f: File, t: FileOps.Ticker) {
        val length = f.length()
        if (length == 0L) return
        val random = Random(SecureRandom().nextLong()) // fast noise, seeded from a strong source
        val buf = ByteArray(64 * 1024)
        RandomAccessFile(f, "rw").use { raf ->
            var left = length
            while (left > 0) {
                val n = minOf(buf.size.toLong(), left).toInt()
                random.nextBytes(buf)
                raf.write(buf, 0, n)
                left -= n
                t.tick(n.toLong())
            }
            raf.fd.sync()
            raf.setLength(0) // the old size is not left in the file system either
        }
    }

    /** Shreds a file, or a folder with everything in it. A link is removed, never followed. */
    fun delete(f: File, t: FileOps.Ticker): Boolean {
        t.tick(0)
        if (FileOps.isSymlink(f)) return f.delete()
        var ok = true
        if (f.isDirectory) {
            f.listFiles()?.forEach { ok = delete(it, t) && ok }
            return f.delete() && ok
        }
        try {
            overwrite(f, t)
        } catch (e: java.io.IOException) {
            ok = false // could not overwrite (read-only?): it is still deleted below
        }
        // the name goes too: rename to noise first, then delete
        val renamed = File(f.parentFile, UUID.randomUUID().toString())
        val gone = if (f.renameTo(renamed)) renamed else f
        return gone.delete() && ok
    }
}
