// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * A recycle bin. Every storage volume has a hidden folder ".ExplorerProTrash", so moving a file
 * to the trash is only a rename (instant, no copy). Inside it, every trashed item gets its own
 * folder "id/original name" plus a small file "id.path" that remembers where it came from.
 */
object TrashBin {
    private const val FOLDER = ".ExplorerProTrash"
    const val KEEP_DAYS = 30
    private val counter = AtomicInteger()

    fun isInTrash(file: File): Boolean = file.path.contains("/$FOLDER/")

    private fun rootFor(volumes: List<Volume>, file: File): File {
        val volume = volumes.filter { file.isUnder(it.root) }.maxByOrNull { it.root.path.length }
        return File(volume?.root ?: Volumes.primaryRoot(), FOLDER)
    }

    /** Like [moveToTrash], but gives back the trashed item (its new place), or null when it could not be moved. */
    fun moveToTrashAt(volumes: List<Volume>, file: File): File? {
        val root = rootFor(volumes, file)
        val id = System.currentTimeMillis().toString() + "-" + counter.incrementAndGet()
        val holder = File(root, id)
        if (!holder.mkdirs()) return null
        val nomedia = File(root, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        if (!file.renameTo(File(holder, file.name))) {
            holder.delete()
            return null
        }
        return try {
            File(root, "$id.path").writeText(file.path)
            File(holder, file.name)
        } catch (_: Exception) {
            null
        }
    }

    /** Moves [file] into the trash of its own volume. Returns false when that is not possible. */
    fun moveToTrash(volumes: List<Volume>, file: File): Boolean {
        val root = rootFor(volumes, file)
        val id = System.currentTimeMillis().toString() + "-" + counter.incrementAndGet()
        val holder = File(root, id)
        if (!holder.mkdirs()) return false
        val nomedia = File(root, ".nomedia")
        if (!nomedia.exists()) runCatching { nomedia.createNewFile() }
        if (!file.renameTo(File(holder, file.name))) {
            holder.delete()
            return false
        }
        return try {
            File(root, "$id.path").writeText(file.path)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Rows for the trash list; the second line tells where each item came from. */
    fun list(volumes: List<Volume>): List<Entry> {
        val out = ArrayList<Entry>()
        for (volume in volumes) {
            val root = File(volume.root, FOLDER)
            val markers = root.listFiles { f -> f.isFile && f.name.endsWith(".path") } ?: continue
            for (marker in markers) {
                val id = marker.name.removeSuffix(".path")
                val holder = File(root, id)
                val item = holder.listFiles()?.firstOrNull()
                if (item == null) {
                    marker.delete()
                    holder.delete()
                    continue
                }
                val from = runCatching { File(marker.readText()).parent }.getOrNull()
                out.add(
                    Entry(
                        file = item,
                        dir = item.isDirectory,
                        size = if (item.isDirectory) 0L else item.length(),
                        modified = marker.lastModified(),
                        kind = FileKinds.of(item.name, item.isDirectory),
                        note = from
                    )
                )
            }
        }
        return out
    }

    private fun markerOf(item: File): File? {
        val holder = item.parentFile ?: return null
        val root = holder.parentFile ?: return null
        if (root.name != FOLDER) return null
        return File(root, holder.name + ".path")
    }

    /** Like [restore], but gives back where the item went, or null when it could not be restored. */
    fun restoreTo(item: File): File? {
        val marker = markerOf(item) ?: return null
        val original = runCatching { File(marker.readText()) }.getOrNull() ?: return null
        val folder = original.parentFile ?: return null
        if (!folder.isDirectory && !folder.mkdirs()) return null
        val target = FileOps.uniqueTarget(folder, item.name)
        if (!item.renameTo(target)) return null
        marker.delete()
        item.parentFile?.delete()
        return target
    }

    /** Puts a trashed item back where it came from (with a new name if that name is taken). */
    fun restore(item: File): Boolean {
        val marker = markerOf(item) ?: return false
        val original = runCatching { File(marker.readText()) }.getOrNull() ?: return false
        val folder = original.parentFile ?: return false
        if (!folder.isDirectory && !folder.mkdirs()) return false
        val target = FileOps.uniqueTarget(folder, item.name)
        if (!item.renameTo(target)) return false
        marker.delete()
        item.parentFile?.delete()
        return true
    }

    /** Deletes a trashed item for good. */
    fun deleteForever(item: File, t: FileOps.Ticker): Boolean {
        val marker = markerOf(item)
        val holder = item.parentFile
        val ok = FileOps.delete(item, t)
        if (holder != null && holder.name != FOLDER) holder.delete()
        marker?.delete()
        return ok
    }

    fun empty(volumes: List<Volume>, t: FileOps.Ticker) {
        for (volume in volumes) {
            val root = File(volume.root, FOLDER)
            root.listFiles()?.forEach { if (it.name != ".nomedia") FileOps.delete(it, t) }
        }
    }

    /** Items that were trashed more than [KEEP_DAYS] days ago are removed. */
    fun purgeOld(volumes: List<Volume>) {
        val limit = System.currentTimeMillis() - KEEP_DAYS * 24L * 60L * 60L * 1000L
        for (entry in list(volumes)) {
            // Trash lives on the phone's own volumes, so a trash entry is always a local file.
            val file = entry.localFileOrNull ?: continue
            val marker = markerOf(file) ?: continue
            if (marker.lastModified() in 1 until limit) deleteForever(file, FileOps.NoTicker)
        }
    }
}
