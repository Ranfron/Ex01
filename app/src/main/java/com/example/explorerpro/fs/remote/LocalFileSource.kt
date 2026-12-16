// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

/** The phone's own storage behind the same interface. Paths are absolute device paths. */
class LocalFileSource : FileSource {

    override fun list(path: String): List<FileItem> =
        File(path).listFiles()?.map { it.toItem() } ?: emptyList()

    override fun stat(path: String): FileItem? = File(path).takeIf { it.exists() }?.toItem()

    override fun openRead(path: String): InputStream = FileInputStream(path)

    override fun openRead(path: String, offset: Long): InputStream =
        FileInputStream(path).also { it.channel.position(offset) }

    override fun write(path: String, input: InputStream, size: Long) {
        File(path).outputStream().use { out -> input.copyTo(out, Transfer.BUFFER) }
    }

    override fun mkdir(path: String) {
        File(path).mkdirs()
    }

    override fun delete(path: String, recursive: Boolean) {
        val file = File(path)
        val ok = if (recursive) file.deleteRecursively() else file.delete()
        if (!ok && file.exists()) throw IOException("Could not delete $path")
    }

    override fun rename(from: String, to: String) {
        if (!File(from).renameTo(File(to))) throw IOException("Could not rename $from")
    }

    override fun close() {}

    /** One attribute read instead of three `File` calls (same as `Entry.of`); the old calls are the fallback. */
    private fun File.toItem(): FileItem {
        val attrs = try {
            java.nio.file.Files.readAttributes(toPath(), java.nio.file.attribute.BasicFileAttributes::class.java)
        } catch (e: Exception) {
            null
        }
        val dir = attrs?.isDirectory ?: isDirectory
        return FileItem(
            name = name,
            path = path,
            isDir = dir,
            size = when {
                dir -> 0L
                attrs != null -> attrs.size()
                else -> length()
            },
            modified = attrs?.lastModifiedTime()?.toMillis() ?: lastModified()
        )
    }
}
