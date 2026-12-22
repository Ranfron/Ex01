// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Properties
import java.util.UUID

/** The keys of a vault: the password that locks the file contents, and a way to seal the small info files. */
interface VaultKeys {
    fun password(): CharArray
    fun seal(bytes: ByteArray): ByteArray
    fun unseal(sealed: ByteArray): ByteArray
}

/** One file in the vault. [from] is the folder it came from, so it can go back there. */
class VaultItem(val id: String, val name: String, val size: Long, val addedAt: Long, val from: String)

/**
 * A folder of encrypted files. A file is stored as two files: the content, locked with [Vault] (AES-GCM in pieces, so a big
 * file never has to fit in memory), and a small ".info" file with its name, size and date, sealed by [keys]. Nothing about
 * a file, not even its name, is readable without the keys. The info file is written last, so a file counts only when it is whole.
 */
class VaultBox(private val dir: File, private val keys: VaultKeys) {

    /** Encrypts [src] into the vault. The original is left alone; the caller decides whether to delete it. */
    fun add(src: File, t: FileOps.Ticker, now: Long = System.currentTimeMillis()): VaultItem {
        if (!src.isFile) throw IOException("${src.name} is not a file")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Cannot create the vault folder")
        val id = "$now-${UUID.randomUUID().toString().take(8)}"
        val content = File(dir, id)
        val info = File(dir, id + INFO)
        var added = false
        try {
            Vault.encrypt(src, content, keys.password(), t, Vault.KEY_ROUNDS)
            val item = VaultItem(id, src.name, src.length(), now, src.parent.orEmpty())
            info.writeBytes(keys.seal(describe(item)))
            added = true
            return item
        } finally {
            if (!added) {
                content.delete()
                info.delete()
            }
        }
    }

    /** Every file that is whole and readable, newest first. A damaged or foreign info file is skipped. */
    fun entries(): List<VaultItem> =
        dir.listFiles().orEmpty().mapNotNull { file ->
            if (!file.name.endsWith(INFO)) return@mapNotNull null
            val id = file.name.removeSuffix(INFO)
            if (!File(dir, id).isFile) return@mapNotNull null
            try {
                parse(id, keys.unseal(file.readBytes()))
            } catch (e: Exception) {
                null
            }
        }.sortedByDescending { it.addedAt }

    /** Decrypts [item] to [dst]. Throws [Vault.DamagedException] or [Vault.WrongPasswordException] when it cannot. */
    fun restore(item: VaultItem, dst: File, t: FileOps.Ticker) {
        Vault.decrypt(File(dir, item.id), dst, keys.password(), t)
    }

    fun delete(item: VaultItem) {
        File(dir, item.id).delete()
        File(dir, item.id + INFO).delete()
    }

    /** Removes what a crash can leave behind: a content file without its info, an info without content, a half-written file. */
    fun purgeOrphans(now: Long = System.currentTimeMillis()) {
        for (file in dir.listFiles().orEmpty()) {
            if (!ID.matches(file.name.substringBefore('.'))) continue // not one of ours (for example the key file)
            val id = file.name.substringBefore('.')
            val orphan = when {
                file.name.endsWith(PART) -> true
                file.name.endsWith(INFO) -> !File(dir, id).exists()
                else -> !File(dir, id + INFO).exists()
            }
            if (orphan && now - file.lastModified() > ORPHAN_AGE_MS) file.delete()
        }
    }

    private fun describe(item: VaultItem): ByteArray {
        val p = Properties()
        p.setProperty("name", item.name)
        p.setProperty("size", item.size.toString())
        p.setProperty("added", item.addedAt.toString())
        p.setProperty("from", item.from)
        val out = ByteArrayOutputStream()
        p.store(out, null)
        return out.toByteArray()
    }

    private fun parse(id: String, bytes: ByteArray): VaultItem? {
        val p = Properties()
        p.load(ByteArrayInputStream(bytes))
        val name = p.getProperty("name") ?: return null
        val size = p.getProperty("size")?.toLongOrNull() ?: return null
        val added = p.getProperty("added")?.toLongOrNull() ?: return null
        return VaultItem(id, name, size, added, p.getProperty("from").orEmpty())
    }

    companion object {
        const val INFO = ".info"
        private const val PART = ".part"
        private const val ORPHAN_AGE_MS = 24L * 60 * 60 * 1000
        private val ID = Regex("^\\d+-[0-9a-f]{8}$")

        /** A file in [dir] that does not exist yet: [name], or "name (1).ext", "name (2).ext" and so on. */
        fun uniqueFile(dir: File, name: String): File {
            var candidate = File(dir, name)
            if (!candidate.exists()) return candidate
            val dot = name.lastIndexOf('.')
            val stem = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            var n = 1
            while (candidate.exists()) {
                candidate = File(dir, "$stem ($n)$ext")
                n++
            }
            return candidate
        }
    }
}
