// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

enum class SortBy { NAME, SIZE, DATE, TYPE }

enum class Kind { FOLDER, IMAGE, VIDEO, AUDIO, ARCHIVE, APK, PDF, DOC, TEXT, OTHER }

/** Virtual lists built from MediaStore (they are not real folders). */
enum class Category { RECENT, IMAGES, VIDEOS, AUDIO, DOCS, ARCHIVES, APKS, LARGE }

/** What a tab is showing. */
sealed interface Location {
    /** A real folder. */
    data class Dir(val path: String) : Location

    /** A MediaStore category (Images, Recent...). */
    data class Cat(val category: Category) : Location

    /** The inside of a ZIP-like archive; [inner] is the folder in it ("" = top level). */
    data class Arc(val archive: String, val inner: String) : Location

    /** Junk (empty folders, temp files, caches...) found below [root]. */
    data class Junk(val root: String) : Location

    /** Everything that was moved to the trash. */
    data object Trash : Location

    /** Duplicate files found below [root]. */
    data class Dupes(val root: String) : Location

    /**
     * A folder inside a granted folder (the system picker). [trail] lists the folders above it inside that grant, top
     * first, as (document id, name) pairs. Not saved between launches.
     */
    data class Saf(
        val treeUri: String,
        val documentId: String,
        val name: String,
        val trail: List<Pair<String, String>>
    ) : Location {
        val source: Source get() = Source.Saf(treeUri, documentId, name)
    }

    companion object {
        fun decode(text: String): Location? {
            if (text.startsWith("d:")) return Dir(text.substring(2))
            if (text.startsWith("u:")) return Dupes(text.substring(2))
            if (text.startsWith("j:")) return Junk(text.substring(2))
            if (text == "t:") return Trash
            if (text.startsWith("a:")) {
                val body = text.substring(2)
                val tab = body.indexOf('\t')
                return if (tab < 0) Arc(body, "") else Arc(body.substring(0, tab), body.substring(tab + 1))
            }
            if (text.startsWith("c:")) {
                val c = Category.entries.firstOrNull { it.name == text.substring(2) } ?: return null
                return Cat(c)
            }
            return null
        }
    }
}

fun Location.encode(): String = when (this) {
    is Location.Dir -> "d:$path"
    is Location.Cat -> "c:${category.name}"
    is Location.Arc -> "a:$archive\t$inner"
    is Location.Dupes -> "u:$root"
    is Location.Junk -> "j:$root"
    is Location.Trash -> "t:"
    is Location.Saf -> "d:" // a granted-folder tab is not saved; the app saves its home instead
}

/**
 * One row of the file list. The values are read once, so the list can be sorted and compared cheaply.
 * [virtual] rows live inside an archive (their [file] is only a name), [group] numbers a set of
 * duplicates and [note] replaces the usual second line (where the file came from...).
 */
data class Entry(
    val source: Source,
    val dir: Boolean,
    val size: Long,
    val modified: Long,
    val kind: Kind,
    val virtual: Boolean = false,
    val group: Int = 0,
    val note: String? = null
) {
    /** The local file of this entry. Only local entries have one; a granted-folder entry refuses with an error. */
    val file: File
        get() = (source as? Source.Local)?.file
            ?: throw IllegalStateException("Not a local file: ${source.key}")

    val name: String get() = source.name
    val path: String get() = source.key

    val isLocal: Boolean get() = source is Source.Local

    /** The local file, or null for a granted-folder item. */
    val localFileOrNull: File? get() = (source as? Source.Local)?.file

    /** A local entry built from a file, exactly as before the Source refactor. */
    constructor(
        file: File,
        dir: Boolean,
        size: Long,
        modified: Long,
        kind: Kind,
        virtual: Boolean = false,
        group: Int = 0,
        note: String? = null
    ) : this(Source.Local(file), dir, size, modified, kind, virtual, group, note)

    companion object {
        /**
         * One `stat` per file instead of three (`isDirectory`, `length`, `lastModified` each make their own call).
         * In a folder of thousands of files, on shared storage where every call goes through the FUSE layer, that
         * is the difference between a list that appears at once and one that lags. Symbolic links are followed,
         * as `File.isDirectory` does. If the attributes cannot be read (a broken link, no permission), the old
         * `File` calls are used, so the result is the same as before in every case.
         */
        fun of(file: File): Entry {
            val attrs: BasicFileAttributes? = try {
                Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
            } catch (e: Exception) {
                null
            }
            val isDir = attrs?.isDirectory ?: file.isDirectory
            val size = when {
                isDir -> 0L
                attrs != null -> attrs.size()
                else -> file.length()
            }
            val modified = attrs?.lastModifiedTime()?.toMillis() ?: file.lastModified()
            return Entry(
                file = file,
                dir = isDir,
                size = size,
                modified = modified,
                kind = FileKinds.of(file.name, isDir)
            )
        }
    }
}
