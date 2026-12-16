// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.io.IOException

/**
 * Unpacking an archive onto a full disk used to fill it up and then fail half way, leaving a broken folder. The size the
 * files will have once unpacked is known from the archive's index (a "zip bomb" shows up here too, as a size far bigger
 * than the file), so the check is made before anything is written.
 */
object SpaceCheck {

    /** Room that is always left over, so the phone is not filled to the last byte. */
    const val MARGIN = 32L * 1024 * 1024

    /** Total size of the files that [inners] pick (all of them when empty). Folders have no size of their own. */
    fun unpackedSize(entries: List<Triple<String, Boolean, Long>>, inners: List<String>): Long {
        var total = 0L
        for ((name, dir, size) in entries) {
            if (dir || size <= 0) continue
            val picked = inners.isEmpty() || inners.any { name == it || name.startsWith("$it/") }
            if (picked) total += size
        }
        return total
    }

    /** [free] of 0 or less means the system could not say: then nothing is refused. */
    fun enough(needed: Long, free: Long): Boolean = free <= 0 || needed + MARGIN <= free

    fun message(needed: Long, free: Long): String =
        "Not enough free space: ${Formatters.size(needed)} needed, ${Formatters.size(free)} free"

    /** The free space of the storage that [dir] is on, even if [dir] does not exist yet. */
    fun freeSpace(dir: File): Long {
        var d: File? = dir
        while (d != null && !d.exists()) d = d.parentFile
        return d?.usableSpace ?: 0L
    }

    fun require(needed: Long, dir: File) {
        val free = freeSpace(dir)
        if (!enough(needed, free)) throw IOException(message(needed, free))
    }
}
