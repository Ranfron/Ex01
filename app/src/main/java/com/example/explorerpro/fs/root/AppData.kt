// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Backup and restore of one app's private data (/data/data/<package>) through root or Shizuku. Ported from Ghost Files.
 * An archive is a tar of `<package>/...`, gzipped on the phone. A restore first saves the current data as a copy in the
 * same folder, so a restore that goes wrong can be undone; when that copy cannot be made, nothing is changed.
 */
object AppData {

    private val PACKAGE = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")
    private const val MARK = "-data-"
    private const val SAFETY = "-before-restore"
    private const val BUFFER = 256 * 1024

    /** A failed step. [noData] is set when the app has no data folder yet (nothing to save or back up). */
    class Failure(message: String, val noData: Boolean = false, cause: Throwable? = null) : IOException(message, cause)

    fun validPackage(pkg: String): Boolean = PACKAGE.matches(pkg)

    /** Shizuku when it is ready, else root. Null when neither gives the rights. Call it off the main thread. */
    fun launcher(context: Context): ShellLauncher? = when {
        ShizukuLauncher.status(context) == ShizukuLauncher.Status.READY -> ShizukuLauncher
        RootShell.available() -> SuLauncher
        else -> null
    }

    fun archiveName(pkg: String, time: Long, safety: Boolean = false): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(time))
        return pkg + MARK + stamp + (if (safety) SAFETY else "") + ".tar.gz"
    }

    /** The archives of one app in [folder], newest first. */
    fun archivesOf(folder: File, pkg: String): List<File> =
        (folder.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.startsWith(pkg + MARK) && it.name.endsWith(".tar.gz") }
            .sortedByDescending { it.name }

    /** The uid from `pm list packages -U`: "package:com.x uid:10123" gives 10123; null when the app is not installed. */
    fun uidFrom(pmOutput: String, pkg: String): Int? =
        pmOutput.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("package:$pkg ") }
            ?.substringAfter("uid:", "")
            ?.trim()
            ?.toIntOrNull()

    /** Group id of an app's cache folders (`u<user>_a<id>_cache`), as installd sets it. */
    fun cacheGid(uid: Int): Int = (uid / 100_000) * 100_000 + 20_000 + (uid % 100_000 - 10_000)

    /** Reason from the stderr markers of a failed restore; null when there is no known reason. */
    fun explainRestore(stderr: String): String? = when {
        "NOT_INSTALLED" in stderr -> "App is not installed"
        "BAD_TAR" in stderr -> "This backup does not match this app"
        else -> null
    }

    /** Writes the data of the app as a tar to standard output. Fails with NO_DATA when the app has no data folder. */
    fun backupScript(pkg: String): String {
        require(validPackage(pkg)) { "bad package" }
        return """
            set -e
            [ -d /data/data/$pkg ] || { echo NO_DATA >&2; exit 2; }
            tar -C /data/data -cf - $pkg
        """.trimIndent()
    }

    /**
     * Reads a tar of `<pkg>/...` from standard input and puts it in /data/data/<pkg>: force-stop, clear the current data
     * (keeping the `lib` link), copy in, chown to the app's uid, cache folders to its cache group, then restorecon so
     * the SELinux labels match the app again.
     */
    fun restoreScript(pkg: String, uid: Int): String {
        require(validPackage(pkg)) { "bad package" }
        require(uid >= 10_000) { "bad uid" }
        val d = "/data/data/$pkg"
        val s = "/data/local/tmp/ep-restore-$pkg"
        val cg = cacheGid(uid)
        return """
            set -e
            am force-stop $pkg >/dev/null 2>&1 || true
            [ -d $d ] || { echo NOT_INSTALLED >&2; exit 4; }
            rm -rf $s; mkdir -p $s
            tar -C $s -xf -
            [ -d $s/$pkg ] || { rm -rf $s; echo BAD_TAR >&2; exit 3; }
            rm -rf $s/$pkg/lib
            find $d -mindepth 1 -maxdepth 1 ! -name lib -exec rm -rf {} +
            cp -a $s/$pkg/. $d/
            for f in $d/* $d/.[!.]*; do if [ -e "${'$'}f" ] && [ "${'$'}{f##*/}" != lib ]; then chown -R $uid:$uid "${'$'}f"; fi; done
            chown $uid:$uid $d
            for c in cache code_cache; do if [ -d $d/${'$'}c ]; then chown -R $uid:$cg $d/${'$'}c; fi; done
            restorecon -RF $d >/dev/null 2>&1 || restorecon -R $d >/dev/null 2>&1 || true
            rm -rf $s
            echo OK
        """.trimIndent()
    }

    /** Saves the data of [pkg] into [folder]. Returns the new archive; throws [Failure] with the reason. */
    fun backup(launcher: ShellLauncher, pkg: String, folder: File, safety: Boolean = false): File {
        require(validPackage(pkg)) { "bad package" }
        folder.mkdirs()
        val target = File(folder, archiveName(pkg, System.currentTimeMillis(), safety))
        val process = launcher.startCommand(backupScript(pkg))
        val errors = Drain(process)
        try {
            GZIPOutputStream(target.outputStream().buffered(BUFFER), BUFFER).use { out ->
                process.inputStream.use { it.copyTo(out, BUFFER) }
            }
            val code = process.waitFor()
            if (code != 0) {
                val text = errors.text()
                throw Failure(
                    if ("NO_DATA" in text) "This app has no data yet" else text.lineSequence().firstOrNull { it.isNotBlank() } ?: "exit $code",
                    noData = "NO_DATA" in text,
                )
            }
            return target
        } catch (error: Throwable) {
            target.delete()
            throw error
        } finally {
            process.destroy()
        }
    }

    /**
     * Replaces the data of [pkg] with [archive]. The current data is saved first into [folder] (the returned file), unless
     * the app has none. When that save fails, the restore does not start.
     */
    fun restore(launcher: ShellLauncher, pkg: String, archive: File, folder: File): File? {
        require(validPackage(pkg)) { "bad package" }
        if (!archive.isFile) throw Failure("Backup file not found")
        val uid = uidOf(launcher, pkg) ?: throw Failure("App is not installed")
        val saved: File? = try {
            backup(launcher, pkg, folder, safety = true)
        } catch (e: Failure) {
            if (e.noData) null else throw Failure("Could not save the current data first: ${e.message}")
        }
        val process = launcher.startCommand(restoreScript(pkg, uid))
        val errors = Drain(process)
        try {
            val copyError = runCatching {
                GZIPInputStream(archive.inputStream().buffered(BUFFER), BUFFER).use { input ->
                    process.outputStream.use { input.copyTo(it, BUFFER) }
                }
            }.exceptionOrNull()
            // a script that stops early closes its input: its exit code says why
            val code = process.waitFor()
            val text = errors.text()
            if (code != 0) throw Failure(explainRestore(text) ?: text.lineSequence().firstOrNull { it.isNotBlank() } ?: "exit $code")
            if (copyError != null) throw Failure("The backup file is damaged", cause = copyError)
            return saved
        } finally {
            process.destroy()
        }
    }

    private fun uidOf(launcher: ShellLauncher, pkg: String): Int? {
        val process = launcher.startCommand("pm list packages -U $pkg", discardErrors = true)
        val errors = Drain(process)
        val text = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor()
        errors.text()
        return uidFrom(text, pkg)?.takeIf { it >= 10_000 }
    }

    /** Reads a process's error output in the background, so the process never waits on a full pipe. */
    private class Drain(process: Process) {
        private val buffer = ByteArrayOutputStream()
        private val thread = Thread { runCatching { process.errorStream.copyTo(buffer) } }.apply {
            isDaemon = true
            start()
        }

        fun text(): String {
            thread.join(10_000)
            return buffer.toString(Charsets.UTF_8.name())
        }
    }
}
