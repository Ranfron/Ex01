// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.util.PriorityQueue

/** Walks a whole storage volume once and adds up what is on it: by kind of file, by folder, and the biggest files. */
object StorageScan {

    class Result(
        /** Bytes per [Kind], indexed by `Kind.ordinal`. */
        val bytesByKind: LongArray,
        val countByKind: IntArray,
        /** The biggest items directly below the volume (folders and files), biggest first. */
        val biggestFolders: List<Pair<File, Long>>,
        val biggestFiles: List<Entry>,
        val files: Int,
        val bytes: Long
    )

    /**
     * [progress] is called every few hundred files with (files so far, bytes so far) and may throw to
     * cancel the scan. Hidden files count: they use space too.
     */
    fun scan(root: File, topN: Int, progress: (Int, Long) -> Unit): Result {
        val bytesByKind = LongArray(Kind.entries.size)
        val countByKind = IntArray(Kind.entries.size)
        // The worst of the kept files on top: the smallest, and of two of the same size the one whose path comes later. So the
        // result does not depend on the order in which the system lists a folder.
        val heap = PriorityQueue<Entry>(topN + 1, compareBy<Entry> { it.size }.thenByDescending { it.file.path })
        val levelOne = ArrayList<Pair<File, Long>>()
        var files = 0
        var bytes = 0L

        fun addFile(f: File): Long {
            val size = f.length()
            val kind = FileKinds.of(f.name, false)
            bytesByKind[kind.ordinal] += size
            countByKind[kind.ordinal]++
            files++
            bytes += size
            if (files % 300 == 0) progress(files, bytes)
            val smallest = heap.peek() // null while the list is still empty
            if (heap.size < topN || smallest == null || size >= smallest.size) {
                heap.add(Entry(f, false, size, f.lastModified(), kind))
                if (heap.size > topN) heap.poll()
            }
            return size
        }

        fun walk(dir: File): Long {
            val children = dir.listFiles() ?: return 0L
            var total = 0L
            for (c in children) {
                total += if (c.isDirectory) {
                    if (FileOps.isSymlink(c)) 0L else walk(c)
                } else {
                    addFile(c)
                }
            }
            return total
        }

        val top = root.listFiles() ?: emptyArray()
        for (c in top) {
            val size = if (c.isDirectory) {
                if (FileOps.isSymlink(c)) 0L else walk(c)
            } else {
                addFile(c)
            }
            levelOne.add(c to size)
        }
        progress(files, bytes)

        return Result(
            bytesByKind = bytesByKind,
            countByKind = countByKind,
            biggestFolders = levelOne.filter { it.second > 0L }.sortedByDescending { it.second }.take(topN),
            biggestFiles = heap.sortedWith(compareByDescending<Entry> { it.size }.thenBy { it.file.path }),
            files = files,
            bytes = bytes
        )
    }
}
