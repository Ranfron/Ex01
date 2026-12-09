// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * Finds files with the same content, in steps that read as little as possible: first by size, then by a quick sample
 * (the size and the first and last 64 KB), and only then by a full SHA-256 of the files that still match. The full
 * hash decides; the sample only narrows the candidates, so it can never report a false duplicate.
 */
object Duplicates {

    private const val MIN_SIZE = 1024L
    private const val SAMPLE = 64L * 1024L

    /** Groups of identical files, the biggest waste first. In each group the oldest file comes first. */
    fun find(root: File, showHidden: Boolean, t: FileOps.Ticker): List<List<File>> {
        val bySize = HashMap<Long, MutableList<File>>()
        val walk = root.walkTopDown().onEnter {
            !FileOps.isSymlink(it) &&
                (showHidden || it == root || !it.name.startsWith(".")) &&
                !TrashBin.isInTrash(it) && it.name != ".ExplorerProTrash"
        }
        for (f in walk) {
            t.tick(0)
            if (!f.isFile) continue
            val length = f.length()
            if (length < MIN_SIZE) continue
            bySize.getOrPut(length) { ArrayList() }.add(f)
        }
        val groups = ArrayList<List<File>>()
        for (candidates in bySize.values) {
            if (candidates.size < 2) continue
            groups.addAll(groupSameContent(candidates, t))
        }
        return groups.sortedByDescending { it[0].length() * (it.size - 1) }
    }

    /** Groups of identical files among [candidates] (they all have the same size). The oldest file of a group comes first. */
    fun groupSameContent(candidates: List<File>, t: FileOps.Ticker): List<List<File>> {
        val groups = ArrayList<List<File>>()
        val bySample = HashMap<String, MutableList<File>>()
        for (f in candidates) {
            t.label(f.name)
            val key = try {
                sampleKey(f)
            } catch (_: IOException) {
                continue
            }
            bySample.getOrPut(key) { ArrayList() }.add(f)
        }
        for (sameSample in bySample.values) {
            if (sameSample.size < 2) continue
            val byHash = HashMap<String, MutableList<File>>()
            for (f in sameSample) {
                val hash = try {
                    FileOps.hash(f, "SHA-256", t)
                } catch (_: IOException) {
                    continue
                }
                byHash.getOrPut(hash) { ArrayList() }.add(f)
            }
            for (same in byHash.values) {
                if (same.size > 1) groups.add(same.sortedBy { it.lastModified() })
            }
        }
        return groups
    }

    /** A quick fingerprint: the size, then the first and the last 64 KB. Files that differ only in the middle share it. */
    fun sampleKey(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(f.length().toString().toByteArray())
        RandomAccessFile(f, "r").use { raf ->
            val len = raf.length()
            val head = ByteArray(minOf(SAMPLE, len).toInt())
            raf.readFully(head)
            md.update(head)
            if (len > SAMPLE) {
                raf.seek(len - SAMPLE)
                val tail = ByteArray(SAMPLE.toInt())
                raf.readFully(tail)
                md.update(tail)
            }
        }
        return md.digest().joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }
}
