// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.apk

import java.util.Collections
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipFile

/**
 * Copies the expansion files (OBB: main.<version>.<package>.obb and patch.<...>) of an app bundle into
 * Android/obb/<package>. Ported from Wize's OBB install: each file is copied to a temporary name while its size and CRC are
 * checked, the old file is kept as a backup until all files are in place, and a failure puts everything back.
 * Android may refuse writing to Android/obb on newer versions; then the caller gets a message, and nothing is changed.
 */
object ObbInstaller {

    class Failure(message: String, cause: Throwable? = null) : IOException(message, cause)

    private val NAME = Regex("^(main|patch)\\.(\\d+)\\.([A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z0-9_]+)+)\\.obb$")

    class Expansion(val entry: String, val fileName: String, val packageName: String)

    /** The OBB files of [archive], by name; anything whose name is not a real expansion name is ignored. */
    fun expansionsIn(archive: File): List<Expansion> = ZipFile(archive).use { zip ->
        Collections.list(zip.entries())
            .filter { !it.isDirectory }
            .mapNotNull { entry ->
                val name = entry.name.substringAfterLast('/')
                NAME.matchEntire(name)?.let { Expansion(entry.name, name, it.groupValues[3]) }
            }
    }

    /** Copies every expansion of [archive] under [externalRoot]. Returns how many files were written (0 when there are none). */
    fun install(archive: File, externalRoot: File): Int {
        val items = expansionsIn(archive)
        if (items.isEmpty()) return 0
        val transaction = UUID.randomUUID().toString()
        val targets = LinkedHashMap<Expansion, File>()
        for (item in items) targets[item] = File(externalRoot, "Android/obb/${item.packageName}/${item.fileName}")
        val temps = LinkedHashMap<Expansion, File>()
        val backups = LinkedHashMap<File, File>()
        val created = ArrayList<File>()
        try {
            ZipFile(archive).use { zip ->
                for (item in items) {
                    val folder = targets.getValue(item).parentFile ?: throw Failure("Bad target folder")
                    if (!folder.isDirectory && !folder.mkdirs()) {
                        throw Failure("Android does not allow this app to create the OBB folder for ${item.packageName} on this device")
                    }
                    val entry = zip.getEntry(item.entry) ?: throw Failure("${item.fileName} disappeared from the archive")
                    val temp = File(folder, ".${item.fileName}.$transaction.part")
                    val crc = CRC32()
                    var written = 0L
                    FileOutputStream(temp).use { out ->
                        zip.getInputStream(entry).use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                out.write(buffer, 0, count)
                                crc.update(buffer, 0, count)
                                written += count
                            }
                        }
                        out.fd.sync()
                    }
                    if (written != entry.size || crc.value != entry.crc) {
                        temp.delete()
                        throw Failure("${item.fileName} was damaged while copying")
                    }
                    temps[item] = temp
                }
            }
            for (item in items) {
                val target = targets.getValue(item)
                if (target.exists()) {
                    val backup = File(target.parentFile, ".${item.fileName}.$transaction.bak")
                    if (!target.renameTo(backup)) throw Failure("Could not keep the existing ${item.fileName}")
                    backups[target] = backup
                }
                if (!temps.getValue(item).renameTo(target)) throw Failure("Could not save ${item.fileName}")
                created.add(target)
            }
            backups.values.forEach { it.delete() }
            return items.size
        } catch (e: Exception) {
            for (target in created) target.delete()
            for ((target, backup) in backups) {
                target.delete()
                backup.renameTo(target)
            }
            if (e is Failure) throw e
            throw Failure("The expansion files could not be installed: ${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            temps.values.forEach { it.delete() }
        }
    }
}
