// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.archive

import com.example.explorerpro.fs.ArchiveEdit
import com.example.explorerpro.fs.Archives
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.Rar
import com.example.explorerpro.fs.SevenZip
import com.example.explorerpro.fs.Tar
import com.example.explorerpro.fs.remote.FileItem
import com.example.explorerpro.fs.remote.FileSource
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipFile

/**
 * An archive (ZIP, TAR, 7z or RAR) seen as a folder tree through the FileSource interface, so that the same operations work
 * as on the other sources.
 *
 * Reading: a stored entry of a ZIP or an uncompressed TAR is read straight from the archive file, and a read at an offset is
 * a real seek. Other entries (compressed, 7z, RAR) are extracted once to [cacheDir] and read from there; that copy is removed
 * by [close].
 *
 * Writing: add, folder, delete and rename go through [ArchiveEdit], which rewrites the archive and reports its progress to
 * [ticker] (the job's ticker, so the job screen shows it). RAR cannot be written. A rename is an add of the new name followed
 * by the removal of the old one, so an interruption between the two leaves both names: the error says so.
 */
class ArchiveFileSource(
    private val archive: File,
    private val cacheDir: File,
    private val ticker: FileOps.Ticker = FileOps.NoTicker,
) : FileSource {

    private class Node(val name: String, val path: String, val isDir: Boolean, val size: Long, val modified: Long, val inner: String)

    private val lock = Any()
    private var stamp: Pair<Long, Long> = -1L to -1L
    private var nodes: Map<String, Node> = emptyMap()
    private var children: Map<String, List<String>> = emptyMap()
    private var slots: Map<String, ArchiveOffsets.Slot> = emptyMap()
    private val cached = ArrayList<File>()

    private fun normal(path: String): String = "/" + path.trim('/').replace("//", "/")

    private fun inner(path: String): String = normal(path).trimStart('/')

    private fun invalidate() = synchronized(lock) {
        stamp = -1L to -1L
        nodes = emptyMap()
    }

    private fun ensureIndex() {
        synchronized(lock) {
            val now = archive.lastModified() to archive.length()
            if (now == stamp && nodes.isNotEmpty()) return
            if (!archive.isFile) throw IOException("Archive not found")
            val items = Archives.items(archive)
            val nodeMap = LinkedHashMap<String, Node>()
            val kids = HashMap<String, MutableList<String>>()
            nodeMap["/"] = Node("", "/", true, 0L, 0L, "")

            fun addFolder(path: String, name: String, parent: String) {
                if (nodeMap.containsKey(path)) return
                nodeMap[path] = Node(name, path, true, 0L, 0L, path.trimStart('/'))
                kids.getOrPut(parent) { ArrayList() }.add(path)
            }

            for (item in items) {
                val path = normal(item.name)
                if (path == "/") continue
                val parts = path.split('/').filter { it.isNotEmpty() }
                var parent = "/"
                for (i in 0 until parts.size - 1) {
                    val folder = if (parent == "/") "/${parts[i]}" else "$parent/${parts[i]}"
                    addFolder(folder, parts[i], parent)
                    parent = folder
                }
                val name = parts.last()
                if (item.dir) {
                    addFolder(path, name, parent)
                } else if (!nodeMap.containsKey(path)) {
                    nodeMap[path] = Node(name, path, false, item.size.coerceAtLeast(0L), item.time.coerceAtLeast(0L), path.trimStart('/'))
                    kids.getOrPut(parent) { ArrayList() }.add(path)
                }
            }
            slots = when {
                Archives.isZipLike(archive.name) -> ArchiveOffsets.zipSlots(archive)
                else -> ArchiveOffsets.tarSlots(archive)
            } ?: emptyMap()
            nodes = nodeMap
            children = kids
            stamp = now
        }
    }

    private fun item(node: Node) = FileItem(node.name, node.path, node.isDir, node.size, node.modified)

    override fun list(path: String): List<FileItem> {
        ensureIndex()
        val folder = normal(path)
        val node = nodes[folder] ?: throw IOException("Folder not found: $folder")
        if (!node.isDir) throw IOException("Not a folder: $folder")
        return children[folder].orEmpty().mapNotNull { nodes[it]?.let(::item) }
    }

    override fun stat(path: String): FileItem? {
        ensureIndex()
        return nodes[normal(path)]?.let(::item)
    }

    override fun openRead(path: String): InputStream = openRead(path, 0L)

    /** A read from [offset]: a seek when the entry is stored in the archive, else a seek in the extracted copy. */
    override fun openRead(path: String, offset: Long): InputStream {
        ensureIndex()
        val node = nodes[normal(path)]?.takeIf { !it.isDir } ?: throw IOException("File not found: $path")
        val slot = slots[ArchiveOffsets.clean(node.inner)]
        if (slot != null) {
            if (offset < 0 || offset > slot.size) throw IOException("Offset outside the file")
            return RangeStream(archive, slot.dataOffset + offset, slot.dataOffset + slot.size)
        }
        val copy = cachedCopy(node.inner)
        return FileInputStream(copy).also { if (offset > 0) it.channel.position(offset) }
    }

    /** The entry extracted once; the extraction is kept until [close]. */
    private fun cachedCopy(entry: String): File {
        synchronized(lock) {
            cacheDir.mkdirs()
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("${archive.canonicalPath}|${archive.lastModified()}|${archive.length()}|$entry".toByteArray())
                .joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
            val target = File(cacheDir, digest.take(40))
            if (!target.isFile) {
                val part = File(cacheDir, digest.take(40) + ".part")
                try {
                    when {
                        Archives.isZipLike(archive.name) -> ZipFile(archive).use { zip ->
                            val e = zip.getEntry(entry) ?: throw IOException("File not found: $entry")
                            zip.getInputStream(e).use { ins -> part.outputStream().use { ins.copyTo(it) } }
                        }
                        Tar.handles(archive.name) -> Tar.readTo(archive, entry, part)
                        SevenZip.handles(archive.name) -> SevenZip.readTo(archive, entry, part)
                        Rar.handles(archive.name) -> Rar.readTo(archive, entry, part)
                        else -> throw IOException("This kind of archive cannot be read")
                    }
                    if (!part.renameTo(target)) throw IOException("Cannot keep the extracted file")
                } finally {
                    part.delete()
                }
                cached.add(target)
            }
            return target
        }
    }

    private fun newStage(): File = File(cacheDir, "stage-${UUID.randomUUID()}").apply { mkdirs() }

    private fun ensureWritable() {
        if (!ArchiveEdit.canAdd(archive)) throw IOException("This archive cannot be changed here (RAR is read-only)")
    }

    override fun write(path: String, input: InputStream, size: Long) {
        ensureWritable()
        val target = inner(path)
        if (target.isEmpty()) throw IOException("A file needs a name")
        val stage = newStage()
        try {
            val staged = File(stage, target.substringAfterLast('/'))
            staged.outputStream().use { input.copyTo(it) }
            ArchiveEdit.add(archive, listOf(staged), target.substringBeforeLast('/', ""), ticker)
        } finally {
            stage.deleteRecursively()
            invalidate()
        }
    }

    override fun mkdir(path: String) {
        ensureWritable()
        val target = inner(path)
        if (target.isEmpty()) return
        ensureIndex()
        if (nodes[normal(path)] != null) return
        val stage = newStage()
        try {
            val folder = File(stage, target.substringAfterLast('/')).apply { mkdirs() }
            ArchiveEdit.add(archive, listOf(folder), target.substringBeforeLast('/', ""), ticker)
        } finally {
            stage.deleteRecursively()
            invalidate()
        }
    }

    override fun delete(path: String, recursive: Boolean) {
        ensureWritable()
        ensureIndex()
        if (nodes[normal(path)] == null) return
        try {
            ArchiveEdit.remove(archive, listOf(inner(path)), ticker)
        } finally {
            invalidate()
        }
    }

    override fun rename(from: String, to: String) {
        ensureWritable()
        ensureIndex()
        val snapshot = nodes
        val source = snapshot[normal(from)] ?: throw IOException("Not found: $from")
        if (snapshot[normal(to)] != null) throw IOException("Something is already called that")
        val fromInner = inner(from)
        val toInner = inner(to)
        val stage = newStage()
        try {
            val staged = File(stage, toInner.substringAfterLast('/'))
            if (source.isDir) {
                staged.mkdirs()
                val prefix = "$fromInner/"
                for (node in snapshot.values) {
                    if (!node.inner.startsWith(prefix)) continue
                    val rel = node.inner.removePrefix(prefix)
                    val dst = File(staged, rel)
                    if (node.isDir) {
                        dst.mkdirs()
                    } else {
                        dst.parentFile?.mkdirs()
                        openRead(node.path).use { ins -> dst.outputStream().use { ins.copyTo(it) } }
                    }
                }
            } else {
                openRead(from).use { ins -> staged.outputStream().use { ins.copyTo(it) } }
            }
            ArchiveEdit.add(archive, listOf(staged), toInner.substringBeforeLast('/', ""), ticker)
            try {
                ArchiveEdit.remove(archive, listOf(fromInner), ticker)
            } catch (e: Exception) {
                throw IOException("The item is now under both names; remove ${fromInner} by hand (${e.message})", e)
            }
        } finally {
            stage.deleteRecursively()
            invalidate()
        }
    }

    override fun close() {
        synchronized(lock) {
            cached.forEach { it.delete() }
            cached.clear()
            nodes = emptyMap()
            children = emptyMap()
            slots = emptyMap()
            stamp = -1L to -1L
        }
    }

    /** Bytes [from, to) of an archive file, read with a seek; the file is closed with the stream. */
    private class RangeStream(file: File, start: Long, private val end: Long) : InputStream() {
        private val raf = RandomAccessFile(file, "r").apply { seek(start) }
        private var pos = start

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(bytes: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (pos >= end) return -1
            val n = raf.read(bytes, off, minOf(len.toLong(), end - pos).toInt())
            if (n > 0) pos += n
            return n
        }

        override fun available(): Int = (end - pos).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()

        override fun close() = raf.close()
    }
}
