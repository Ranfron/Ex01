// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * ZIP, JAR, APK, DOCX, XLSX, EPUB... browsed like folders without unpacking them first.
 * A row inside an archive is a [Entry] whose file is the made-up path "archive.zip!/folder/name".
 */
object Archives {

    private val zipLike = setOf("zip", "jar", "apk", "aar", "docx", "xlsx", "pptx", "odt", "ods", "odp", "epub")

    fun isZipLike(name: String): Boolean = FileKinds.ext(name) in zipLike

    /** Everything "Browse as archive" can open: ZIP-like files, .tar, .tar.gz, .tgz and .gz. */
    fun canBrowse(name: String): Boolean = isZipLike(name) || Tar.handles(name) || SevenZip.handles(name) || Rar.handles(name)

    /** Archives that open as a folder when tapped (the others open in their own app first). */
    fun opensOnTap(name: String): Boolean =
        FileKinds.ext(name).let { it == "zip" || it == "jar" } || Tar.handles(name) || SevenZip.handles(name) || Rar.handles(name)

    /** Archives that the toolbar's Extract button unpacks. */
    fun canExtract(name: String): Boolean =
        FileKinds.ext(name) == "zip" || Tar.handles(name) || SevenZip.handles(name) || Rar.handles(name)

    /** "photos.tar.gz" -> "photos": the name of the folder an archive is unpacked into. */
    fun baseName(name: String): String {
        val lower = name.lowercase()
        for (suffix in listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tar.lz4", ".tar.zst", ".tgz", ".tbz2", ".tbz", ".txz", ".tlz4", ".tzst", ".tar", ".gz", ".bz2", ".xz", ".lz4", ".zst")) {
            if (lower.endsWith(suffix) && name.length > suffix.length) return name.substring(0, name.length - suffix.length)
        }
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) else name
    }

    fun virtualFile(archive: File, inner: String): File = File(archive.path + "!/" + inner)

    /** The path inside the archive that a row stands for. */
    fun innerOf(archivePath: String, entryPath: String): String = entryPath.removePrefix("$archivePath!/")

    private fun time(t: Long): Long = if (t < 0) 0L else t

    /** What every archive format gives us for each entry. A folder name ends with "/". */
    internal class Item(val name: String, val dir: Boolean, val size: Long, val time: Long)

    internal fun items(archive: File): List<Item> {
        if (SevenZip.handles(archive.name)) return SevenZip.index(archive).map { Item(it.name, it.dir, it.size, it.time) }
        if (Rar.handles(archive.name)) return Rar.index(archive).map { Item(it.name, it.dir, it.size, it.time) }
        if (Tar.handles(archive.name)) return Tar.index(archive).map { Item(it.name, it.dir, it.size, it.time) }
        if (EncryptedZip.isSplit(archive)) return zip4jItems(archive)
        return try {
            zipItems(archive)
        } catch (e: java.util.zip.ZipException) {
            // java.util.zip refuses a ZIP that has encrypted entries (Android and the JDK both do), even just to list it
            if (EncryptedZip.isEncrypted(archive)) zip4jItems(archive) else throw e
        }
    }

    private fun zipItems(archive: File): List<Item> {
        val out = ArrayList<Item>()
        ZipFile(archive).use { zip ->
            val all = zip.entries()
            while (all.hasMoreElements()) {
                val e = all.nextElement()
                out.add(Item(e.name, e.isDirectory, e.size, e.time))
            }
        }
        return out
    }

    private fun zip4jItems(archive: File): List<Item> =
        EncryptedZip.list(archive).map { Item(it.name, it.dir, it.size, 0L) }

    /** The files and folders directly inside [inner]. */
    fun list(archive: File, inner: String): List<Entry> {
        val prefix = if (inner.isEmpty()) "" else "$inner/"
        val dirs = LinkedHashMap<String, Long>()
        val files = ArrayList<Entry>()
        for (e in items(archive)) {
            val name = e.name
            if (!name.startsWith(prefix) || name.length == prefix.length) continue
            val rest = name.substring(prefix.length)
            val slash = rest.indexOf('/')
            if (slash > 0) {
                if (!dirs.containsKey(rest.substring(0, slash))) dirs[rest.substring(0, slash)] = time(e.time)
            } else if (slash < 0) {
                files.add(
                    Entry(
                        file = virtualFile(archive, prefix + rest),
                        dir = false,
                        size = maxOf(e.size, 0L),
                        modified = time(e.time),
                        kind = FileKinds.of(rest, false),
                        virtual = true
                    )
                )
            }
        }
        val out = ArrayList<Entry>(dirs.size + files.size)
        for ((name, modified) in dirs) {
            out.add(
                Entry(
                    file = virtualFile(archive, prefix + name),
                    dir = true,
                    size = 0L,
                    modified = modified,
                    kind = Kind.FOLDER,
                    virtual = true
                )
            )
        }
        out.addAll(files)
        return out
    }

    /** Every entry whose name contains [query], anywhere in the archive. */
    fun search(archive: File, query: String, limit: Int): List<Entry> =
        search(archive, { it.contains(query, ignoreCase = true) }, limit)

    /** Every entry whose name passes [match] (see NameMatch), anywhere in the archive. */
    fun search(archive: File, match: (String) -> Boolean, limit: Int): List<Entry> {
        val out = ArrayList<Entry>()
        for (e in items(archive)) {
            if (out.size >= limit) break
            val path = e.name.trimEnd('/')
            val leaf = path.substringAfterLast('/')
            if (leaf.isNotEmpty() && match(leaf)) {
                out.add(
                    Entry(
                        file = virtualFile(archive, path),
                        dir = e.dir,
                        size = maxOf(e.size, 0L),
                        modified = time(e.time),
                        kind = FileKinds.of(leaf, e.dir),
                        virtual = true
                    )
                )
            }
        }
        return out
    }

    /**
     * Unpacks the chosen paths ([inners] empty = everything) into [dstDir]. Names are kept relative to
     * [baseInner], the folder that was open when the user picked them.
     */
    fun extract(archive: File, inners: List<String>, baseInner: String, dstDir: File, t: FileOps.Ticker) {
        val basePrefix = if (baseInner.isEmpty()) "" else "$baseInner/"
        val wanted = { name: String ->
            inners.isEmpty() || inners.any { name == it || name == "$it/" || name.startsWith("$it/") }
        }
        val relative = { name: String -> if (name.startsWith(basePrefix)) name.substring(basePrefix.length) else name }

        checkSpace(archive, inners, dstDir)
        if (Tar.handles(archive.name)) {
            Tar.extract(archive, wanted, relative, dstDir, t)
            return
        }
        if (SevenZip.handles(archive.name)) {
            SevenZip.extract(archive, wanted, relative, dstDir, t)
            return
        }
        if (Rar.handles(archive.name)) {
            Rar.extract(archive, wanted, relative, dstDir, t)
            return
        }
        if (EncryptedZip.needsZip4j(archive)) {
            EncryptedZip.extract(archive, wanted, relative, dstDir, t)
            return
        }

        if (!dstDir.mkdirs() && !dstDir.isDirectory) throw IOException("Cannot create ${dstDir.name}")
        val root = dstDir.canonicalPath
        ZipFile(archive).use { zip ->
            val all = zip.entries()
            while (all.hasMoreElements()) {
                val e = all.nextElement()
                val name = e.name
                if (!wanted(name)) continue
                val rel = relative(name)
                if (rel.isEmpty()) continue
                t.label(rel)
                val target = File(dstDir, rel)
                val p = target.canonicalPath
                // zip-slip protection: never write outside the destination folder
                if (p != root && !p.startsWith(root + File.separator)) {
                    throw SecurityException("Blocked unsafe path: $name")
                }
                if (e.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    zip.getInputStream(e).use { input ->
                        target.outputStream().use { output -> FileOps.pump(input, output, t) }
                    }
                    if (e.time > 0) target.setLastModified(e.time)
                }
            }
        }
    }

    /**
     * Refuses to start when what is picked would not fit where it is going. A tar has no index without reading all of it,
     * so it is not measured; neither is an archive whose index cannot be read (the unpacking itself then gives the reason).
     */
    fun checkSpace(archive: File, inners: List<String>, dstDir: File) {
        if (Tar.handles(archive.name)) return
        val entries = try {
            items(archive).map { Triple(it.name.trimEnd('/'), it.dir, it.size) }
        } catch (e: IOException) {
            return
        }
        SpaceCheck.require(SpaceCheck.unpackedSize(entries, inners), dstDir)
    }

    /** One file of the archive, unpacked into the cache so another app (or a viewer) can open it. */
    fun extractToCache(context: Context, archive: File, inner: String): File {
        val folder = File(File(context.cacheDir, "preview"), System.nanoTime().toString())
        if (!folder.mkdirs()) throw IOException("Cannot create the preview folder")
        val out = File(folder, inner.substringAfterLast('/'))
        if (Tar.handles(archive.name)) {
            Tar.readTo(archive, inner, out)
            return out
        }
        if (SevenZip.handles(archive.name)) {
            SevenZip.readTo(archive, inner, out)
            return out
        }
        if (Rar.handles(archive.name)) {
            Rar.readTo(archive, inner, out)
            return out
        }
        if (EncryptedZip.needsZip4j(archive)) {
            EncryptedZip.readTo(archive, inner, out)
            return out
        }
        ZipFile(archive).use { zip ->
            val e = zip.getEntry(inner) ?: throw IOException("Not found: $inner")
            zip.getInputStream(e).use { input ->
                out.outputStream().use { output -> FileOps.pump(input, output, FileOps.NoTicker) }
            }
        }
        return out
    }

    /** Old previews, and the copies made for sharing, are removed when the app starts. */
    fun clearPreviews(context: Context) {
        File(context.cacheDir, "preview").deleteRecursively()
        File(context.cacheDir, "shared").deleteRecursively()
    }
}
