// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

import com.example.explorerpro.fs.remote.FileItem
import com.example.explorerpro.fs.remote.FileSource
import com.example.explorerpro.fs.remote.RemotePaths
import java.io.IOException
import java.io.InputStream

/**
 * The whole phone, through root. Small operations (list, stat, mkdir, delete, rename) run in one persistent
 * root shell, which is reopened if it dies. Reads and writes of file contents use their own `su` process,
 * because raw bytes must not pass through a text shell. Writes are refused unless the connection was opened
 * with changes allowed, and system partitions are never touched.
 */
class RootFileSource(private val writable: Boolean, private val launcher: ShellLauncher = SuLauncher) : FileSource {

    private var session: RootSession? = null

    /** The shell for this source. It is opened on first use, and opened again when the old one has died. */
    @Synchronized
    private fun shell(): RootSession {
        session?.takeIf { it.alive }?.let { return it }
        val fresh = RootSession.open(launcher) ?: throw IOException(launcher.unavailableMessage)
        session = fresh
        return fresh
    }

    /** Runs a command and returns its output. A command that fails throws with its error text. */
    private fun exec(command: String): String {
        val outcome = shell().run(command)
        if (outcome.exitCode != 0) {
            throw IOException(outcome.output.trim().ifEmpty { "Command failed (exit ${outcome.exitCode})" })
        }
        return outcome.output
    }

    override fun list(path: String): List<FileItem> {
        val output = exec(
            "find ${RootPaths.quote(path)} -mindepth 1 -maxdepth 1 -exec stat -c ${RootPaths.quote(STAT_FORMAT)} {} +"
        )
        return output.lineSequence()
            .mapNotNull { RootListing.parse(it) }
            .map { line ->
                val name = line.path.substringAfterLast('/')
                FileItem(name, RemotePaths.childOf(path, name), line.isDir, line.size, line.modified)
            }
            .filter { it.name.isNotEmpty() }
            .toList()
    }

    /** Null when nothing is there. A dead shell throws instead, so "missing" and "could not ask" never mix up. */
    override fun stat(path: String): FileItem? {
        val target = RemotePaths.normalize(path)
        if (target == "/") return FileItem("/", "/", true, 0L, 0L)
        val outcome = shell().run("stat -c ${RootPaths.quote(STAT_FORMAT)} ${RootPaths.quote(target)}")
        if (outcome.exitCode != 0) return null
        val line = outcome.output.lineSequence().firstOrNull()?.let { RootListing.parse(it) } ?: return null
        return FileItem(target.substringAfterLast('/'), target, line.isDir, line.size, line.modified)
    }

    override fun openRead(path: String): InputStream = openRead(path, 0L)

    override fun openRead(path: String, offset: Long): InputStream {
        val command = if (offset > 0) {
            "tail -c +${offset + 1} ${RootPaths.quote(path)}"
        } else {
            "cat ${RootPaths.quote(path)}"
        }
        return RootStreams.read(command, launcher)
    }

    /** Writes to a ".part" file first and renames it, so a broken copy never replaces the real file. */
    override fun write(path: String, input: InputStream, size: Long) {
        requireWritable(path)
        val part = RootPaths.quote("$path.part")
        RootStreams.write("cat > $part && mv -f $part ${RootPaths.quote(path)}", input, launcher)
    }

    override fun mkdir(path: String) {
        requireWritable(path)
        exec("mkdir -p ${RootPaths.quote(path)}")
    }

    override fun delete(path: String, recursive: Boolean) {
        requireWritable(path)
        if (RemotePaths.normalize(path) == "/") throw IOException("Cannot delete the top folder")
        exec((if (recursive) "rm -rf " else "rm -f ") + RootPaths.quote(path))
    }

    override fun rename(from: String, to: String) {
        requireWritable(from)
        requireWritable(to)
        exec("mv -f ${RootPaths.quote(from)} ${RootPaths.quote(to)}")
    }

    @Synchronized
    override fun close() {
        session?.close()
        session = null
    }

    private fun requireWritable(path: String) {
        if (!writable) throw IOException("Read-only: changes are off for this root connection")
        if (RootPaths.isProtected(path)) {
            throw IOException("Changing files in ${RemotePaths.normalize(path)} is blocked to protect the system")
        }
    }

    private companion object {
        const val STAT_FORMAT = "%F|%s|%Y|%n"
    }
}
