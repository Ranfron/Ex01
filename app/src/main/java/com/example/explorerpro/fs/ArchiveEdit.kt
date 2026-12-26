// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.io.IOException

/**
 * Adding to and removing from an archive, for every format that can be written: ZIP (zip4j, see [ZipEdit]), the tar
 * family and 7z. A tar or 7z cannot be changed in the middle, so it is written again beside the old one and swapped in
 * at the end: a failure or Cancel leaves the original as it was. RAR and a lone .gz stay read-only.
 */
object ArchiveEdit {

    private enum class Kind { ZIP, TAR, SEVEN_ZIP }

    private fun kind(name: String): Kind? = when {
        name.endsWith(".zip", ignoreCase = true) -> Kind.ZIP
        Tar.isTar(name) -> Kind.TAR
        SevenZip.handles(name) -> Kind.SEVEN_ZIP
        else -> null
    }

    fun canRemove(archive: File): Boolean = kind(archive.name) != null && archive.isFile && archive.canWrite()

    /** A password-protected ZIP can lose entries but not gain them. A protected 7z is refused when it is read. */
    fun canAdd(archive: File): Boolean =
        if (kind(archive.name) == Kind.ZIP) ZipEdit.canEdit(archive) else canRemove(archive)

    /** Adds [files] (folders with everything in them) into the folder [inner] of [archive]; same names are replaced. */
    fun add(archive: File, files: List<File>, inner: String, t: FileOps.Ticker) {
        val target = archive.canonicalPath
        // packing an archive into itself, then removing the "moved" originals, would delete the archive
        val holdsItself = files.any {
            val p = it.canonicalPath
            target == p || target.startsWith(p + File.separator)
        }
        if (holdsItself) throw IOException("${archive.name} cannot be added to itself")
        if (!canAdd(archive)) throw IOException("${archive.name} cannot be changed")
        if (kind(archive.name) == Kind.ZIP) ZipEdit.add(archive, files, inner, t)
        else rewrite(archive, emptyList(), plan(files, inner.trim('/')), t)
    }

    /** Takes [inners] (names inside the archive; a folder takes everything in it) out of [archive]. */
    fun remove(archive: File, inners: List<String>, t: FileOps.Ticker) {
        if (!canRemove(archive)) throw IOException("${archive.name} cannot be changed")
        if (kind(archive.name) == Kind.ZIP) ZipEdit.remove(archive, inners)
        else rewrite(archive, inners, emptyMap(), t)
    }

    /** Entry name to file, for everything that is added; folder names end with "/". */
    private fun plan(files: List<File>, root: String): Map<String, File> {
        val out = LinkedHashMap<String, File>()
        fun walk(f: File, name: String) {
            if (FileOps.isSymlink(f)) return
            if (f.isDirectory) {
                out["$name/"] = f
                val children = f.listFiles() ?: throw IOException("Could not read: ${f.name}")
                children.sortedBy { it.name }.forEach { walk(it, "$name/${it.name}") }
            } else {
                out[name] = f
            }
        }
        for (f in files) walk(f, if (root.isEmpty()) f.name else "$root/${f.name}")
        return out
    }

    private fun rewrite(archive: File, removed: List<String>, added: Map<String, File>, t: FileOps.Ticker) {
        val gone = removed.map { it.trimEnd('/') }.filter { it.isNotEmpty() }
        val replaced = added.keys.map { it.trimEnd('/') }.toHashSet()
        val keep: (String) -> Boolean = { name ->
            val n = name.trimEnd('/')
            n !in replaced && gone.none { n == it || n.startsWith("$it/") }
        }
        val fresh = File(archive.parentFile, ".ep-${System.nanoTime()}.part")
        try {
            if (kind(archive.name) == Kind.SEVEN_ZIP) {
                SevenZip.rewrite(archive, fresh, keep, added, t)
            } else {
                Tar.rewrite(archive, fresh, Tar.packingFor(archive.name) ?: Tar.Packing.NONE, keep, added, t)
            }
            if (!fresh.renameTo(archive)) throw IOException("Cannot replace ${archive.name}")
        } finally {
            fresh.delete() // nothing left after a successful rename
        }
    }
}
