package com.example.explorerpro.fs

import java.io.File
import java.io.IOException

/** Finds files with the same content: first by size, then by MD5 of the files that share a size. */
object Duplicates {

    private const val MIN_SIZE = 1024L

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
            var list = bySize[length]
            if (list == null) {
                list = ArrayList()
                bySize[length] = list
            }
            list.add(f)
        }

        val groups = ArrayList<List<File>>()
        for ((_, candidates) in bySize) {
            if (candidates.size < 2) continue
            val byHash = HashMap<String, MutableList<File>>()
            for (f in candidates) {
                t.label(f.name)
                val hash = try {
                    FileOps.hash(f, "MD5", t)
                } catch (_: IOException) {
                    continue
                }
                var same = byHash[hash]
                if (same == null) {
                    same = ArrayList()
                    byHash[hash] = same
                }
                same.add(f)
            }
            for (same in byHash.values) {
                if (same.size > 1) groups.add(same.sortedBy { it.lastModified() })
            }
        }
        return groups.sortedByDescending { it[0].length() * (it.size - 1) }
    }
}
