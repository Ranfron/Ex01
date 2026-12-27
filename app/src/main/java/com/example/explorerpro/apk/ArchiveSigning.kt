// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.apk

import java.util.Collections
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Signs the APKs inside an app bundle archive (XAPK, APKS, APKM; all zip files) and keeps everything else byte for byte:
 * the manifest, the OBB files and the other payload. Ported from Wize's XAPK signing: every APK is re-signed, the archive is
 * rebuilt, and then checked again (every APK verifies with our key, and the non-APK payload did not change).
 */
object ArchiveSigning {

    private val extensions = setOf("xapk", "apks", "apkm")

    class ApkEntryReport(val name: String, val verified: Boolean, val signers: List<String>)

    class Report(val apks: List<ApkEntryReport>, val payloadUnchanged: Boolean)

    fun isArchive(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in extensions

    private fun isApk(name: String): Boolean = name.endsWith(".apk", ignoreCase = true)

    private fun sha256(input: java.io.InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            digest.update(buffer, 0, n)
        }
        return digest.digest().joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
    }

    /** Hash of every entry that is not an APK (manifest, OBB, assets). */
    fun payloadHashes(archive: File): Map<String, String> {
        ZipFile(archive).use { zip ->
            return Collections.list(zip.entries())
                .filter { !it.isDirectory && !isApk(it.name) }
                .associate { it.name to zip.getInputStream(it).use(::sha256) }
        }
    }

    /**
     * Copies [source] to [output]. Entries named in [replacements] get the content of that file; every other entry is copied
     * unchanged. Used by [sign] and by the tests.
     */
    fun rebuild(source: File, output: File, replacements: Map<String, File>) {
        ZipFile(source).use { zip ->
            ZipOutputStream(BufferedOutputStream(FileOutputStream(output))).use { out ->
                for (entry in Collections.list(zip.entries())) {
                    if (entry.isDirectory) continue
                    val fresh = ZipEntry(entry.name)
                    if (entry.time >= 0) fresh.time = entry.time
                    out.putNextEntry(fresh)
                    val replacement = replacements[entry.name]
                    if (replacement != null) {
                        replacement.inputStream().use { it.copyTo(out) }
                    } else {
                        zip.getInputStream(entry).use { it.copyTo(out) }
                    }
                    out.closeEntry()
                }
            }
        }
    }

    fun sign(input: File, output: File, key: ApkSigningKey.Material): Report {
        if (!input.isFile) throw ApkTools.Failure("File not found")
        if (output.exists()) throw ApkTools.Failure("${output.name} already exists")
        val staging = File.createTempFile("ep-archive", "").apply { delete(); mkdirs() }
        val replacements = LinkedHashMap<String, File>()
        val tmp = File(output.parentFile, output.name + ".part")
        try {
            ZipFile(input).use { zip ->
                Collections.list(zip.entries()).filter { !it.isDirectory && isApk(it.name) }.forEachIndexed { index, entry ->
                    val src = File(staging, "$index-in.apk")
                    val dst = File(staging, "$index-out.apk")
                    zip.getInputStream(entry).use { ins -> src.outputStream().use { ins.copyTo(it) } }
                    ApkTools.sign(src, dst, key)
                    replacements[entry.name] = dst
                    src.delete()
                }
            }
            if (replacements.isEmpty()) throw ApkTools.Failure("This archive has no APK inside")
            rebuild(input, tmp, replacements)
            val report = verify(tmp, original = input)
            val good = report.payloadUnchanged && report.apks.isNotEmpty() &&
                report.apks.all { it.verified && key.fingerprint in it.signers }
            if (!good) throw ApkTools.Failure("The signed archive did not verify")
            if (!tmp.renameTo(output)) throw ApkTools.Failure("Cannot create ${output.name}")
            return report
        } catch (e: Exception) {
            if (e is ApkTools.Failure) throw e
            throw ApkTools.Failure("Could not sign the archive: ${e.message ?: e.javaClass.simpleName}", e)
        } finally {
            tmp.delete()
            staging.deleteRecursively()
        }
    }

    /** Checks every APK inside [file]. With [original], also checks that the non-APK payload is the same as before. */
    fun verify(file: File, original: File? = null): Report {
        if (!file.isFile) throw ApkTools.Failure("File not found")
        val staging = File.createTempFile("ep-verify", "").apply { delete(); mkdirs() }
        try {
            val reports = ArrayList<ApkEntryReport>()
            ZipFile(file).use { zip ->
                Collections.list(zip.entries()).filter { !it.isDirectory && isApk(it.name) }.forEachIndexed { index, entry ->
                    val copy = File(staging, "$index.apk")
                    zip.getInputStream(entry).use { ins -> copy.outputStream().use { ins.copyTo(it) } }
                    val apk = ApkTools.verify(copy)
                    reports.add(ApkEntryReport(entry.name, apk.verified, apk.signers))
                    copy.delete()
                }
            }
            val unchanged = original == null || payloadHashes(original) == payloadHashes(file)
            return Report(reports, unchanged)
        } finally {
            staging.deleteRecursively()
        }
    }
}
