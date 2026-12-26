// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** True when this file is [root] itself or lives somewhere below it. */
fun File.isUnder(root: File): Boolean =
    root.path == "/" || path == root.path || path.startsWith(root.path + "/")

/** What to do when the target already exists. */
enum class Conflict { KEEP_BOTH, REPLACE, SKIP }

/**
 * All blocking file work lives here, so call it from a background thread only.
 * A [Ticker] reports progress and is also where a cancelled operation stops (it throws).
 */
object FileOps {

    interface Ticker {
        /** Called after [bytes] more bytes were handled (0 = just a checkpoint). May throw to cancel. */
        fun tick(bytes: Long)

        /** The item that is being worked on now. */
        fun label(name: String)
    }

    val NoTicker: Ticker = object : Ticker {
        override fun tick(bytes: Long) {
        }

        override fun label(name: String) {
        }
    }

    fun isSymlink(f: File): Boolean = Files.isSymbolicLink(f.toPath())

    /** "photo.jpg" becomes "photo (1).jpg" when the name is already taken. */
    fun uniqueTarget(dir: File, name: String): File {
        var target = File(dir, name)
        if (!target.exists()) return target
        // ".tar.gz" is one extension: "a.tar.gz" becomes "a (1).tar.gz", not "a.tar (1).gz"
        val dot = if (name.lowercase().endsWith(".tar.gz") && name.length > 7) name.length - 7 else name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        do {
            target = File(dir, "$base ($i)$ext")
            i++
        } while (target.exists())
        return target
    }

    fun pump(input: InputStream, output: OutputStream, t: Ticker) {
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            output.write(buf, 0, n)
            t.tick(n.toLong())
        }
    }

    private fun copyFile(src: File, dst: File, t: Ticker) {
        try {
            src.inputStream().use { input ->
                dst.outputStream().use { output -> pump(input, output, t) }
            }
            dst.setLastModified(src.lastModified())
        } catch (e: Throwable) {
            dst.delete() // never leave a half-written file behind
            throw e
        }
    }

    /**
     * Copies [src] into [dstDir]. A folder that cannot be listed does not stop the rest of the copy, but the call
     * then fails with its name, so an incomplete copy is never reported as done (and [move] keeps the original).
     */
    fun copy(src: File, dstDir: File, t: Ticker, policy: Conflict = Conflict.KEEP_BOTH) {
        val unreadable = ArrayList<String>()
        copyInto(src, dstDir, t, policy, unreadable)
        if (unreadable.isNotEmpty()) {
            val more = if (unreadable.size > 3) " (+${unreadable.size - 3})" else ""
            throw IncompleteCopy("Could not read: " + unreadable.take(3).joinToString(", ") + more)
        }
    }

    /** Some folders could not be listed; everything else was copied. */
    class IncompleteCopy(message: String) : IOException(message)

    private fun copyInto(src: File, dstDir: File, t: Ticker, policy: Conflict, unreadable: MutableList<String>) {
        if (isSymlink(src)) return // skipped on purpose: avoids symlink loops
        t.tick(0)
        val srcPath = src.canonicalPath
        val dstPath = dstDir.canonicalPath
        if (src.isDirectory && (dstPath == srcPath || dstPath.startsWith(srcPath + File.separator))) {
            throw IOException("Cannot copy a folder into itself")
        }
        var dst = File(dstDir, src.name)
        if (dst.exists()) {
            val sameFile = dst.canonicalPath == srcPath // copying a file into its own folder
            if (sameFile || policy == Conflict.KEEP_BOTH) {
                dst = uniqueTarget(dstDir, src.name)
            } else if (policy == Conflict.SKIP) {
                return
            } else {
                if (src.isDirectory && dst.isDirectory) { // two folders with one name are merged
                    val children = src.listFiles()
                    if (children == null) unreadable.add(src.name)
                    else children.forEach { copyInto(it, dst, t, policy, unreadable) }
                } else {
                    replace(src, dst, t, unreadable)
                }
                return
            }
        }
        writeNew(src, dst, t, policy, unreadable)
    }

    private fun writeNew(src: File, dst: File, t: Ticker, policy: Conflict, unreadable: MutableList<String>) {
        if (src.isDirectory) {
            if (!dst.mkdirs()) throw IOException("Cannot create ${dst.name}")
            val children = src.listFiles()
            if (children == null) unreadable.add(src.name)
            else children.forEach { copyInto(it, dst, t, policy, unreadable) }
        } else {
            copyFile(src, dst, t)
        }
    }

    /**
     * Puts a copy of [src] where [dst] is. The old item is touched only after the new one is completely written, so
     * a full disk, a read error or Cancel leaves it as it was.
     */
    private fun replace(src: File, dst: File, t: Ticker, unreadable: MutableList<String>) {
        requireNotInside(src, dst)
        val fresh = scratch(dst, "part")
        val problemsBefore = unreadable.size
        try {
            writeNew(src, fresh, t, Conflict.KEEP_BOTH, unreadable)
            // an incomplete copy never takes the place of the old item
            if (unreadable.size == problemsBefore && !swapIn(fresh, dst)) {
                throw IOException("Cannot replace ${dst.name}")
            }
        } finally {
            if (fresh.exists()) delete(fresh, NoTicker)
        }
    }

    /** Replacing a folder with something from inside it would delete the source together with the folder. */
    private fun requireNotInside(src: File, target: File) {
        if (src.canonicalPath.startsWith(target.canonicalPath + File.separator)) {
            throw IOException("Cannot replace ${target.name}: the item being moved or copied is inside it")
        }
    }

    /** A hidden, unused name next to [near], short enough for any file system. */
    private fun scratch(near: File, tag: String): File = File(near.parentFile, ".ep-${System.nanoTime()}.$tag")

    /** Renames [fresh] to [dst], which exists. False means nothing changed. */
    private fun swapIn(fresh: File, dst: File): Boolean {
        if (fresh.isFile && dst.isFile && fresh.renameTo(dst)) return true // one atomic step
        val old = scratch(dst, "old")
        if (!dst.renameTo(old)) return false
        if (fresh.renameTo(dst)) {
            delete(old, NoTicker)
            return true
        }
        old.renameTo(dst)
        return false
    }

    fun move(src: File, dstDir: File, t: Ticker, policy: Conflict = Conflict.KEEP_BOTH) {
        t.tick(0)
        if (src.parentFile?.canonicalPath == dstDir.canonicalPath) return // already there
        if (src.isDirectory) {
            val s = src.canonicalPath
            val d = dstDir.canonicalPath
            if (d == s || d.startsWith(s + File.separator)) throw IOException("Cannot move a folder into itself")
        }
        val existing = File(dstDir, src.name)
        if (existing.exists()) {
            if (policy == Conflict.SKIP) return
            if (policy == Conflict.REPLACE) {
                if (src.isDirectory && existing.isDirectory) { // merge: move the content, then drop the empty folder
                    val children = src.listFiles() ?: throw IOException("Could not read: ${src.name}")
                    children.forEach { move(it, existing, t, policy) }
                    // only an empty folder is removed: with a folder nested in one of the same name, the merged
                    // content can end up inside src, and a recursive delete would destroy it
                    src.delete()
                    return
                }
                requireNotInside(src, existing)
                if (swapIn(src, existing)) return // same volume
                copy(src, dstDir, t, Conflict.REPLACE)
                if (!delete(src, t)) throw IOException("Copied, but could not remove ${src.name}")
                return
            }
        }
        val dst = uniqueTarget(dstDir, src.name)
        if (src.renameTo(dst)) return // fast path: same volume
        copy(src, dstDir, t, Conflict.KEEP_BOTH) // slow path: another volume
        if (!delete(src, t)) throw IOException("Copied, but could not remove ${src.name}")
    }

    /** Deletes files and folders. Symlinks are removed, never followed. */
    fun delete(f: File, t: Ticker): Boolean {
        t.tick(0)
        var ok = true
        if (f.isDirectory && !isSymlink(f)) {
            f.listFiles()?.forEach { ok = delete(it, t) && ok }
        }
        return f.delete() && ok
    }

    fun zip(files: List<File>, out: File, t: Ticker) {
        val outPath = out.canonicalPath
        ZipOutputStream(out.outputStream().buffered()).use { zos ->
            fun add(f: File, entry: String) {
                if (isSymlink(f) || f.canonicalPath == outPath) return
                t.tick(0)
                if (f.isDirectory) {
                    zos.putNextEntry(ZipEntry("$entry/"))
                    zos.closeEntry()
                    f.listFiles()?.forEach { add(it, "$entry/${it.name}") }
                } else {
                    zos.putNextEntry(ZipEntry(entry).apply { time = f.lastModified() })
                    f.inputStream().use { pump(it, zos, t) }
                    zos.closeEntry()
                }
            }
            val used = HashSet<String>()
            files.forEach {
                t.label(it.name)
                add(it, freeEntryName(it.name, used))
            }
        }
    }

    /** Files picked from different folders can share a name; a ZIP cannot hold the same entry twice. */
    private fun freeEntryName(name: String, used: MutableSet<String>): String {
        if (used.add(name)) return name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (true) {
            val candidate = "$base ($i)$ext"
            if (used.add(candidate)) return candidate
            i++
        }
    }

    fun unzip(zip: File, dstDir: File, t: Ticker) {
        if (!dstDir.mkdirs() && !dstDir.isDirectory) throw IOException("Cannot create ${dstDir.name}")
        val root = dstDir.canonicalPath
        ZipInputStream(zip.inputStream().buffered()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                t.label(e.name)
                val target = File(dstDir, e.name)
                val p = target.canonicalPath
                // zip-slip protection: never write outside the destination folder
                if (p != root && !p.startsWith(root + File.separator)) {
                    throw SecurityException("Blocked unsafe path: ${e.name}")
                }
                if (e.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { pump(zis, it, t) }
                }
                zis.closeEntry()
            }
        }
    }

    fun size(f: File): Long =
        if (f.isDirectory) {
            f.walkTopDown().onEnter { !isSymlink(it) }.filter { it.isFile }.sumOf { it.length() }
        } else {
            f.length()
        }

    /** Same as [size], but it reports to [t] so it can be cancelled. */
    fun size(f: File, t: Ticker): Long {
        if (!f.isDirectory) return f.length()
        var total = 0L
        for (x in f.walkTopDown().onEnter { !isSymlink(it) }) {
            t.tick(0)
            if (x.isFile) total += x.length()
        }
        return total
    }

    /** Number of files, number of folders and total bytes below [f]. */
    fun stats(f: File): Triple<Int, Int, Long> {
        var files = 0
        var folders = 0
        var bytes = 0L
        for (x in f.walkTopDown().onEnter { !isSymlink(it) }) {
            if (x == f) continue
            if (x.isDirectory) {
                folders++
            } else {
                files++
                bytes += x.length()
            }
        }
        return Triple(files, folders, bytes)
    }

    fun hash(f: File, algorithm: String, t: Ticker = NoTicker): String {
        val md = MessageDigest.getInstance(algorithm)
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
                t.tick(n.toLong())
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
