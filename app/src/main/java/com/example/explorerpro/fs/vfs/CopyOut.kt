// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.vfs

import com.example.explorerpro.fs.BatchCopy
import com.example.explorerpro.fs.ItemResult
import com.example.explorerpro.fs.Source
import com.example.explorerpro.fs.SizeCheck
import com.example.explorerpro.fs.remote.Names
import java.io.File
import java.io.IOException

/**
 * Copies items from any [Vfs] (in practice a granted folder) into a local folder. Each item is atomic: a file is
 * written under a ".partial-" name and renamed only when it is complete; a failed or cancelled item leaves nothing
 * behind. A file whose provider reports no size is kept and counted as unverified.
 */
class CopyOut(private val vfs: Vfs) {

    private class Tally {
        var files = 0
        var unverified = 0
    }

    companion object {
        private const val BUFFER = 64 * 1024
        private const val PARTIAL_PREFIX = ".partial-"
    }

    /** Copies every item into [dest] (created when missing). A failed item does not stop the others. */
    suspend fun copyAll(items: List<Source>, dest: File, cancelled: () -> Boolean): BatchCopy.Report<Source> {
        dest.mkdirs()
        val results = ArrayList<ItemResult<Source>>()
        for ((index, item) in items.withIndex()) {
            if (cancelled()) return BatchCopy.Report(results, items.subList(index, items.size).toList(), true)
            val result: ItemResult<Source> = try {
                val meta = vfs.stat(item)
                val created = ArrayList<File>()
                val tally = Tally()
                try {
                    copyTree(item, meta, dest, created, cancelled, tally)
                } catch (e: Exception) {
                    removeCreated(created)
                    throw e
                }
                if (tally.unverified == 0) ItemResult.Verified(item) else ItemResult.Unverified(item)
            } catch (e: Exception) {
                ItemResult.Failed(item, e.message ?: e.javaClass.simpleName)
            }
            results.add(result)
            if (cancelled() && index + 1 < items.size) {
                return BatchCopy.Report(results, items.subList(index + 1, items.size).toList(), true)
            }
        }
        return BatchCopy.Report(results, emptyList(), false)
    }

    private suspend fun copyTree(
        item: Source,
        meta: EntryMeta,
        dest: File,
        created: MutableList<File>,
        cancelled: () -> Boolean,
        tally: Tally
    ) {
        if (cancelled()) throw IOException("cancelled")
        val name = Names.firstFree(meta.name) { File(dest, it).exists() }
        val target = File(dest, name)
        if (meta.isDir) {
            if (!target.mkdir()) throw IOException("could not create ${target.name}")
            created.add(target)
            for (child in vfs.list(item)) {
                copyTree(child.source, EntryMeta(child.name, child.dir, child.size, child.modified), target, created, cancelled, tally)
            }
            return
        }
        val partial = File(dest, Names.firstFree("$PARTIAL_PREFIX$name") { File(dest, it).exists() })
        created.add(partial)
        var written = 0L
        vfs.read(item).use { input ->
            partial.outputStream().use { out ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    if (cancelled()) throw IOException("cancelled")
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    written += n
                }
            }
        }
        // A size of 0 from the provider means "unknown" here, so an empty file is not a mismatch.
        val reported = if (meta.size > 0L) meta.size else null
        when (SizeCheck.verdict(written, reported)) {
            SizeCheck.Verdict.VERIFIED -> Unit
            SizeCheck.Verdict.UNVERIFIED -> tally.unverified++
            SizeCheck.Verdict.MISMATCH -> throw IOException("size mismatch: got $written bytes, expected ${meta.size}")
        }
        if (!partial.renameTo(target)) throw IOException("could not finish ${target.name}")
        created[created.lastIndex] = target
        tally.files++
    }

    /** Removes what the item created, children first. */
    private fun removeCreated(created: List<File>) {
        for (f in created.asReversed()) f.delete()
    }
}
