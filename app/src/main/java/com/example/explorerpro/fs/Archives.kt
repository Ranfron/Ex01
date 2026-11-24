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

    /** Archives that open as a folder when tapped (the others open in their own app first). */
    fun opensOnTap(name: String): Boolean = FileKinds.ext(name).let { it == "zip" || it == "jar" }

    fun virtualFile(archive: File, inner: String): File = File(archive.path + "!/" + inner)

    /** The path inside the archive that a row stands for. */
    fun innerOf(archivePath: String, entryPath: String): String = entryPath.removePrefix("$archivePath!/")

    private fun time(t: Long): Long = if (t < 0) 0L else t

    /** The files and folders directly inside [inner]. */
    fun list(archive: File, inner: String): List<Entry> {
        val prefix = if (inner.isEmpty()) "" else "$inner/"
        val dirs = LinkedHashMap<String, Long>()
        val files = ArrayList<Entry>()
        ZipFile(archive).use { zip ->
            val all = zip.entries()
            while (all.hasMoreElements()) {
                val e = all.nextElement()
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
    fun search(archive: File, query: String, limit: Int): List<Entry> {
        val out = ArrayList<Entry>()
        ZipFile(archive).use { zip ->
            val all = zip.entries()
            while (all.hasMoreElements() && out.size < limit) {
                val e = all.nextElement()
                val path = e.name.trimEnd('/')
                val leaf = path.substringAfterLast('/')
                if (leaf.isNotEmpty() && leaf.contains(query, ignoreCase = true)) {
                    out.add(
                        Entry(
                            file = virtualFile(archive, path),
                            dir = e.isDirectory,
                            size = maxOf(e.size, 0L),
                            modified = time(e.time),
                            kind = FileKinds.of(leaf, e.isDirectory),
                            virtual = true
                        )
                    )
                }
            }
        }
        return out
    }

    /**
     * Unpacks the chosen paths ([inners] empty = everything) into [dstDir]. Names are kept relative to
     * [baseInner], the folder that was open when the user picked them.
     */
    fun extract(archive: File, inners: List<String>, baseInner: String, dstDir: File, t: FileOps.Ticker) {
        if (!dstDir.mkdirs() && !dstDir.isDirectory) throw IOException("Cannot create ${dstDir.name}")
        val root = dstDir.canonicalPath
        val basePrefix = if (baseInner.isEmpty()) "" else "$baseInner/"
        ZipFile(archive).use { zip ->
            val all = zip.entries()
            while (all.hasMoreElements()) {
                val e = all.nextElement()
                val name = e.name
                val wanted = inners.isEmpty() || inners.any { name == it || name == "$it/" || name.startsWith("$it/") }
                if (!wanted) continue
                val rel = if (name.startsWith(basePrefix)) name.substring(basePrefix.length) else name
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

    /** One file of the archive, unpacked into the cache so another app (or a viewer) can open it. */
    fun extractToCache(context: Context, archive: File, inner: String): File {
        val folder = File(File(context.cacheDir, "preview"), System.nanoTime().toString())
        if (!folder.mkdirs()) throw IOException("Cannot create the preview folder")
        val out = File(folder, inner.substringAfterLast('/'))
        ZipFile(archive).use { zip ->
            val e = zip.getEntry(inner) ?: throw IOException("Not found: $inner")
            zip.getInputStream(e).use { input ->
                out.outputStream().use { output -> FileOps.pump(input, output, FileOps.NoTicker) }
            }
        }
        return out
    }

    /** Old previews are removed when the app starts. */
    fun clearPreviews(context: Context) {
        File(context.cacheDir, "preview").deleteRecursively()
    }
}
