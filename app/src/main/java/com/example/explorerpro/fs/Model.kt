package com.example.explorerpro.fs

import java.io.File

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
}

/**
 * One row of the file list. The values are read once, so the list can be sorted and compared cheaply.
 * [virtual] rows live inside an archive (their [file] is only a name), [group] numbers a set of
 * duplicates and [note] replaces the usual second line (where the file came from...).
 */
data class Entry(
    val file: File,
    val dir: Boolean,
    val size: Long,
    val modified: Long,
    val kind: Kind,
    val virtual: Boolean = false,
    val group: Int = 0,
    val note: String? = null
) {
    val name: String get() = file.name
    val path: String get() = file.path

    companion object {
        fun of(file: File): Entry {
            val isDir = file.isDirectory
            return Entry(
                file = file,
                dir = isDir,
                size = if (isDir) 0L else file.length(),
                modified = file.lastModified(),
                kind = FileKinds.of(file.name, isDir)
            )
        }
    }
}
