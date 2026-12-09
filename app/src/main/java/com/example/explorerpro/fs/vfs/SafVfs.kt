// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.vfs

import com.example.explorerpro.fs.DocEntry
import com.example.explorerpro.fs.DocStore
import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * Items inside folders granted with the system picker, through one DocStore per tree ([storeFor] takes the tree URI).
 * Writing overwrites an existing document; creating new files is done by SafWriter, which is atomic. Local sources
 * are refused here. The rename relies on the provider refusing a name that already exists.
 */
class SafVfs(
    private val storeFor: (String) -> DocStore,
    private val kindOf: (String, Boolean) -> Kind = { name, isDir -> FileKinds.of(name, isDir) }
) : Vfs {

    companion object {
        private const val BUFFER = 64 * 1024
    }

    private fun saf(source: Source): Source.Saf = when (source) {
        is Source.Saf -> source
        is Source.Local -> throw IllegalArgumentException("SafVfs handles granted-folder items only")
    }

    override suspend fun list(folder: Source): List<Entry> = withContext(Dispatchers.IO) {
        val dir = saf(folder)
        storeFor(dir.treeUri).children(dir.documentId)
            .sortedWith(compareBy<DocEntry>({ !it.isDir }, { it.name.lowercase() }))
            .map { child ->
                Entry(
                    Source.Saf(dir.treeUri, child.id, child.name),
                    child.isDir,
                    if (child.isDir) 0L else child.size ?: 0L,
                    child.modified,
                    kindOf(child.name, child.isDir)
                )
            }
    }

    override suspend fun stat(source: Source): EntryMeta = withContext(Dispatchers.IO) {
        val s = saf(source)
        val info = storeFor(s.treeUri).info(s.documentId)
            ?: throw FileNotFoundException("Missing: ${s.displayName}")
        EntryMeta(info.name, info.isDir, if (info.isDir) 0L else info.size ?: 0L, info.modified)
    }

    override suspend fun read(source: Source): InputStream = withContext(Dispatchers.IO) {
        val s = saf(source)
        storeFor(s.treeUri).openInput(s.documentId)
    }

    override suspend fun write(target: Source, data: InputStream): Long = withContext(Dispatchers.IO) {
        val t = saf(target)
        var total = 0L
        storeFor(t.treeUri).openOutput(t.documentId).use { out ->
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
        val s = saf(source)
        storeFor(s.treeUri).delete(s.documentId)
    }

    override suspend fun rename(source: Source, newName: String): Source = withContext(Dispatchers.IO) {
        val s = saf(source)
        require(newName.isNotBlank() && '/' !in newName && newName != "." && newName != "..") {
            "Bad name: $newName"
        }
        val newId = storeFor(s.treeUri).rename(s.documentId, newName)
        Source.Saf(s.treeUri, newId, newName)
    }
}
