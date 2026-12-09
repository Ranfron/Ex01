// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.vfs

import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/**
 * The phone's own storage, through java.io.File. Granted-folder sources are refused here for now; they get their
 * own implementation in Tier 0.4. [kindOf] decides the kind of a file: the app uses FileKinds, tests pass a simple rule.
 */
class FileVfs(private val kindOf: (String, Boolean) -> Kind = { name, isDir -> FileKinds.of(name, isDir) }) : Vfs {

    companion object {
        private const val BUFFER = 64 * 1024
    }

    override suspend fun list(folder: Source): List<Entry> = withContext(Dispatchers.IO) {
        val dir = local(folder)
        if (!dir.isDirectory) throw FileNotFoundException("Not a folder: ${dir.path}")
        val children = dir.listFiles() ?: throw IOException("Cannot list ${dir.path}")
        children
            .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() }))
            .map { child ->
                Entry(
                    Source.Local(child),
                    child.isDirectory,
                    if (child.isDirectory) 0L else child.length(),
                    child.lastModified(),
                    kindOf(child.name, child.isDirectory)
                )
            }
    }

    override suspend fun stat(source: Source): EntryMeta = withContext(Dispatchers.IO) {
        val f = local(source)
        if (!f.exists()) throw FileNotFoundException("Missing: ${f.path}")
        EntryMeta(f.name, f.isDirectory, if (f.isDirectory) 0L else f.length(), f.lastModified())
    }

    override suspend fun read(source: Source): InputStream = withContext(Dispatchers.IO) {
        val f = local(source)
        if (!f.isFile) throw FileNotFoundException("Not a file: ${f.path}")
        FileInputStream(f)
    }

    override suspend fun write(target: Source, data: InputStream): Long = withContext(Dispatchers.IO) {
        val f = local(target)
        f.parentFile?.mkdirs()
        var total = 0L
        f.outputStream().use { out ->
            val buffer = ByteArray(BUFFER)
            while (true) {
                val n = data.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                total += n
            }
        }
        total
    }

    override suspend fun delete(source: Source): Boolean = withContext(Dispatchers.IO) {
        val f = local(source)
        f.exists() && f.deleteRecursively()
    }

    override suspend fun rename(source: Source, newName: String): Source = withContext(Dispatchers.IO) {
        val f = local(source)
        require(newName.isNotBlank() && newName != "." && newName != ".." && '/' !in newName && '\u0000' !in newName) {
            "Bad name: $newName"
        }
        val target = File(f.parentFile, newName)
        if (target.exists()) throw IOException("Already exists: ${target.name}")
        if (!f.renameTo(target)) throw IOException("Could not rename ${f.name}")
        Source.Local(target)
    }

    private fun local(source: Source): File = when (source) {
        is Source.Local -> source.file
        is Source.Saf -> throw UnsupportedOperationException("Granted folders are not handled by FileVfs yet (Tier 0.4)")
    }
}
