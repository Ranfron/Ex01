// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File

enum class JunkKind { EMPTY_FOLDER, EMPTY_FILE, TEMP_FILE, THUMBNAILS, INSTALLER }

/**
 * Finds files that are safe to review for deleting: empty folders, empty files, temporary and
 * half-downloaded files, thumbnail caches and old installer files (.apk). Nothing is deleted here;
 * the user picks what goes (to the trash, when it is on).
 */
object JunkFinder {

    class Item(val file: File, val kind: JunkKind)

    private const val MAX_ITEMS = 5000

    private val tempExt = setOf("tmp", "temp", "bak", "crdownload", "part", "partial", "dmp", "chk", "log")
    private val tempNames = setOf("thumbs.db", ".ds_store", "desktop.ini")

    /** [onFound] is told everything listed so far (the list only grows) while the walk goes on. */
    fun find(root: File, showHidden: Boolean, t: FileOps.Ticker, onFound: ((List<Item>) -> Unit)? = null): List<Item> {
        val out = ArrayList<Item>()
        // the root itself is never listed, only what is below it
        visit(root, root, showHidden, t, out, IntArray(1), onFound)
        return out
    }

    /**
     * Looks at one folder. Returns true when the folder holds no file at all (only empty folders, or
     * nothing): then the caller lists this folder as one empty folder instead of listing the empty
     * folders inside it one by one.
     */
    private fun visit(
        dir: File,
        root: File,
        showHidden: Boolean,
        t: FileOps.Ticker,
        out: MutableList<Item>,
        seen: IntArray,
        onFound: ((List<Item>) -> Unit)?
    ): Boolean {
        if (seen[0]++ % 64 == 0) t.label(dir.name) // the label is shown on screen: not for every folder
        t.tick(0)
        onFound?.invoke(out)
        val children = dir.listFiles() ?: return false // cannot read it: it is not "empty"
        if (children.isEmpty()) return true

        var onlyEmptyFolders = true
        val emptyChildren = ArrayList<File>()
        for (c in children) {
            t.tick(0)
            val isDir = c.isDirectory && !FileOps.isSymlink(c)
            if (isDir) {
                val name = c.name
                // app folders and the trash are none of our business
                if (name == TRASH_FOLDER || (name == "Android" && dir == root)) {
                    onlyEmptyFolders = false
                    continue
                }
                if (name.equals(".thumbnails", ignoreCase = true)) {
                    onlyEmptyFolders = false
                    if (out.size < MAX_ITEMS) out.add(Item(c, JunkKind.THUMBNAILS))
                    continue
                }
                if (!showHidden && name.startsWith(".")) {
                    onlyEmptyFolders = false // something is in there; we just do not look
                    continue
                }
                if (visit(c, root, showHidden, t, out, seen, onFound)) emptyChildren.add(c) else onlyEmptyFolders = false
            } else {
                onlyEmptyFolders = false
                if (out.size >= MAX_ITEMS) continue
                if (!showHidden && c.name.startsWith(".")) continue
                val kind = classify(c)
                if (kind != null) out.add(Item(c, kind))
            }
        }

        if (onlyEmptyFolders) return true
        for (c in emptyChildren) {
            if (out.size < MAX_ITEMS) out.add(Item(c, JunkKind.EMPTY_FOLDER))
        }
        return false
    }

    private fun classify(f: File): JunkKind? {
        val name = f.name
        val lower = name.lowercase()
        val ext = FileKinds.ext(name)
        return when {
            lower == ".nomedia" -> null // empty on purpose
            ext == "apk" -> JunkKind.INSTALLER
            lower in tempNames || lower.endsWith("~") || ext in tempExt -> JunkKind.TEMP_FILE
            f.length() == 0L -> JunkKind.EMPTY_FILE
            else -> null
        }
    }

    private const val TRASH_FOLDER = ".ExplorerProTrash"
}
