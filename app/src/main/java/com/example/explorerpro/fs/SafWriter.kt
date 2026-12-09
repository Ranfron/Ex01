// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import com.example.explorerpro.fs.remote.Names
import java.io.File
import java.io.IOException

/** Whole-number percent of [done] out of [total], never below 0 or above 100. Pure logic, unit tested. */
object CopyMath {
    fun percent(done: Long, total: Long): Int =
        ((done * 100) / total.coerceAtLeast(1L)).coerceIn(0L, 100L).toInt()
}

/**
 * Copies one item (a file, or a folder with everything in it) into a granted folder, through a [DocStore].
 *
 * Each item is atomic: it is either all there and checked, or nothing of it is left. A file is first written under a
 * ".partial-" name, which keeps its extension, and is renamed to its final name only after its size is checked. If
 * anything fails or the copy is cancelled, everything this item created is removed, children before folders. If a
 * removal fails too, the error says how many items are left. A file whose provider reports no size is kept and
 * counted as unverified; a size that does not match is a failure.
 */
class SafWriter(
    private val store: DocStore,
    private val mimeOf: (String) -> String = { name ->
        FileKinds.mime(name).let { if (it == "*/*") "application/octet-stream" else it }
    }
) {

    /** What one copy call wrote: the files copied, and how many of them the provider could not size-check. */
    data class Stats(val files: Int, val unverified: Int)

    private class Tally {
        var files = 0
        var unverified = 0
    }

    /** What one item created so far, in creation order: a folder comes before the things put inside it. */
    private class Run {
        val created = ArrayList<String>()
        val tally = Tally()
    }

    companion object {
        private const val BUFFER = 64 * 1024
        private const val PARTIAL_PREFIX = ".partial-"
    }

    /** Copies [source] into the folder [parentId]. On any failure nothing of this item is left behind. */
    fun copyInto(parentId: String, source: File, ticker: FileOps.Ticker, cancelled: () -> Boolean): Stats {
        val run = Run()
        try {
            copyEntry(parentId, source, store.childNames(parentId).toMutableSet(), ticker, cancelled, run)
        } catch (e: Exception) {
            val left = removeCreated(run.created)
            if (left == 0) throw e
            throw IOException("${e.message ?: e.javaClass.simpleName}; $left item(s) could not be removed", e)
        }
        return Stats(run.tally.files, run.tally.unverified)
    }

    /**
     * Removes leftover partial files from an earlier run that was killed. Only old ones are removed (see OrphanRule).
     * Walks at most [maxFolders] folders below [rootId]. Returns how many were removed.
     */
    fun sweepOrphans(rootId: String, now: Long, maxFolders: Int = 200): Int {
        var removed = 0
        val queue = ArrayDeque<String>()
        queue.addLast(rootId)
        var visited = 0
        while (queue.isNotEmpty() && visited < maxFolders) {
            val folder = queue.removeFirst()
            visited++
            for (child in store.children(folder)) {
                if (child.isDir) {
                    queue.addLast(child.id)
                } else if (OrphanRule.isOrphan(child.name, child.modified, now) && store.delete(child.id)) {
                    removed++
                }
            }
        }
        return removed
    }

    /** Removes what the item created, children first. Returns how many could not be removed. */
    private fun removeCreated(created: List<String>): Int {
        var left = 0
        for (id in created.asReversed()) {
            if (!store.delete(id)) left++
        }
        return left
    }

    private fun copyEntry(
        parentId: String,
        source: File,
        taken: MutableSet<String>,
        ticker: FileOps.Ticker,
        cancelled: () -> Boolean,
        run: Run
    ) {
        if (cancelled()) throw IOException("cancelled")
        // Links are not followed, so a link cannot pull in files from outside the chosen selection.
        if (FileOps.isSymlink(source)) return
        val name = Names.firstFree(source.name) { it in taken }
        taken.add(name)
        ticker.label(source.name)
        if (source.isDirectory) {
            val folderId = store.createDir(parentId, name)
            run.created.add(folderId)
            val childTaken = store.childNames(folderId).toMutableSet()
            source.listFiles()?.sortedBy { it.name.lowercase() }?.forEach { child ->
                copyEntry(folderId, child, childTaken, ticker, cancelled, run)
            }
            return
        }
        copyFile(parentId, source, name, taken, ticker, cancelled, run)
    }

    private fun copyFile(
        parentId: String,
        source: File,
        name: String,
        taken: MutableSet<String>,
        ticker: FileOps.Ticker,
        cancelled: () -> Boolean,
        run: Run
    ) {
        val partial = Names.firstFree("$PARTIAL_PREFIX$name") { it in taken }
        val partialId = store.createFile(parentId, mimeOf(name), partial)
        run.created.add(partialId)
        store.openOutput(partialId).use { out ->
            source.inputStream().use { input ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    if (cancelled()) throw IOException("cancelled")
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    ticker.tick(n.toLong())
                }
            }
        }
        val expected = source.length()
        val reported = store.size(partialId)
        when (SizeCheck.verdict(expected, reported)) {
            SizeCheck.Verdict.VERIFIED -> Unit
            SizeCheck.Verdict.UNVERIFIED -> run.tally.unverified++
            SizeCheck.Verdict.MISMATCH ->
                throw IOException("size mismatch: wrote $reported bytes, expected $expected")
        }
        // The partial file is the last thing this item created, so its entry is replaced by the final document.
        val finalId = store.rename(partialId, name)
        run.created[run.created.lastIndex] = finalId
        run.tally.files++
    }
}
