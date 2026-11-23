package com.example.explorerpro.fs

import java.io.File

enum class SortBy { NAME, SIZE, DATE, TYPE }

enum class Kind { FOLDER, IMAGE, VIDEO, AUDIO, ARCHIVE, APK, PDF, DOC, TEXT, OTHER }

/** Virtual lists built from MediaStore (they are not real folders). */
enum class Category { RECENT, IMAGES, VIDEOS, AUDIO, DOCS, ARCHIVES, APKS, LARGE }

/** What a tab is showing: a real folder, or a category list. */
sealed interface Location {
    data class Dir(val path: String) : Location
    data class Cat(val category: Category) : Location

    companion object {
        fun decode(text: String): Location? {
            if (text.startsWith("d:")) return Dir(text.substring(2))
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
}

/** One row of the file list. The values are read once, so the list can be sorted and compared cheaply. */
data class Entry(
    val file: File,
    val dir: Boolean,
    val size: Long,
    val modified: Long,
    val kind: Kind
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
