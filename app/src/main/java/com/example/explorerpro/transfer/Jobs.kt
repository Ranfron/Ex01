// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.transfer

import android.content.Context
import android.net.Uri
import com.example.explorerpro.fs.remote.FileItem
import com.example.explorerpro.fs.remote.FileSource
import com.example.explorerpro.fs.remote.RemotePaths
import com.example.explorerpro.fs.remote.RemoteProfile
import com.example.explorerpro.fs.remote.Names
import com.example.explorerpro.fs.remote.RemoteSources
import com.example.explorerpro.fs.remote.Verify
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

/** The work itself: download, upload and folder sync. Used by the queue and by the scheduled backups. */
object Jobs {

    private const val BUFFER = 64 * 1024

    /** The two files of a download in progress: "name.part" (the data) and "name.part.meta" (remote size and time). */
    class PartFiles(target: File) {
        val part = File(target.path + ".part")
        val meta = File(target.path + ".part.meta")

        fun discard() {
            part.delete()
            meta.delete()
        }
    }

    /** A name in [dir] that no finished file and no download in progress is using. */
    fun freeTarget(dir: File, name: String): File =
        File(dir, Names.firstFree(name) { n -> File(dir, n).exists() || File(dir, "$n.part").exists() })

    fun download(
        context: Context,
        profile: RemoteProfile,
        remotePath: String,
        target: File,
        partial: PartFiles,
        ctl: Ctl
    ): String {
        RemoteSources.open(context, profile).use { remote ->
            ctl.checkStop()
            val item = remote.stat(remotePath) ?: throw FileNotFoundException(remotePath)
            if (item.isDir) throw IOException("${item.name} is a folder")
            ctl.file(item.name)
            ctl.setTotal(item.size)

            // Continue only when the remote file is still the one the partial data came from.
            val stamp = "${item.size} ${item.modified}"
            val resume = partial.part.exists() && partial.meta.exists() && partial.meta.readText() == stamp
            val offset = if (resume) partial.part.length().coerceIn(0L, maxOf(item.size, 0L)) else 0L
            if (!resume) {
                partial.part.delete()
                partial.meta.writeText(stamp)
            }
            ctl.setDone(offset)

            remote.openRead(remotePath, offset).use { input ->
                FileOutputStream(partial.part, offset > 0).use { out ->
                    CountingInput(input, ctl).copyTo(out, BUFFER)
                }
            }
            if (item.size > 0 && partial.part.length() != item.size) {
                throw IOException("Connection dropped at ${partial.part.length() / 1024} KB, will continue from there")
            }
            if (!partial.part.renameTo(target)) throw IOException("Could not save ${target.name}")
            partial.meta.delete()
        }
        ctl.fileDone()
        return "Saved to ${target.path}"
    }

    fun upload(
        context: Context,
        profile: RemoteProfile,
        uri: Uri,
        name: String,
        size: Long,
        remoteDir: String,
        chosenName: AtomicReference<String?>,
        ctl: Ctl
    ): String {
        ctl.restart()
        ctl.file(name)
        ctl.setTotal(size)
        var uploadedAs = name
        RemoteSources.open(context, profile).use { remote ->
            mkdirs(remote, remoteDir)
            // The name is chosen once, so a retry does not turn "a.jpg" into "a (1).jpg".
            val target = chosenName.get() ?: uniqueRemoteName(remote, remoteDir, name).also { chosenName.set(it) }
            uploadedAs = target
            ctl.checkStop()
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot read $name")
            input.use { stream ->
                remote.write(RemotePaths.childOf(remoteDir, target), CountingInput(stream, ctl), size)
            }
            Verify.written(remote, RemotePaths.childOf(remoteDir, target), size)
        }
        ctl.fileDone()
        return "Uploaded $uploadedAs"
    }

    /**
     * Makes the folder [remoteRoot]/<name of localRoot> on the connection match [localRoot]:
     * new and changed files are copied, unchanged ones are skipped, and nothing is ever deleted.
     * Safe to run again and again, so a backup that was interrupted just continues.
     */
    fun syncFolder(context: Context, profile: RemoteProfile, localRoot: File, remoteRoot: String, ctl: Ctl): String {
        require(localRoot.isDirectory) { "${localRoot.path} is not a folder" }
        val dirs = localRoot.walkTopDown().filter { it.isDirectory }.toList()
        val files = localRoot.walkTopDown().filter { it.isFile }.toList()
        ctl.restart()
        ctl.setTotal(files.sumOf { it.length() })
        val remoteBase = RemotePaths.normalize(RemotePaths.childOf(remoteRoot, localRoot.name))
        var copied = 0
        var unchanged = 0
        RemoteSources.open(context, profile).use { remote ->
            mkdirs(remote, remoteBase)
            for (dir in dirs) {
                ctl.checkStop()
                val remoteDir = remoteFor(localRoot, remoteBase, dir)
                remote.mkdir(remoteDir)
                val existing = remote.list(remoteDir).associateBy { it.name }
                for (file in dir.listFiles().orEmpty().filter { it.isFile }) {
                    ctl.checkStop()
                    ctl.file(file.name)
                    if (isUnchanged(file, existing[file.name])) {
                        ctl.addBytes(file.length())
                        unchanged++
                    } else {
                        file.inputStream().use { input ->
                            remote.write(RemotePaths.childOf(remoteDir, file.name), CountingInput(input, ctl), file.length())
                        }
                        Verify.written(remote, RemotePaths.childOf(remoteDir, file.name), file.length())
                        copied++
                    }
                    ctl.fileDone()
                }
            }
        }
        return "Copied $copied, unchanged $unchanged"
    }

    private fun remoteFor(localRoot: File, remoteBase: String, local: File): String {
        val rel = local.relativeTo(localRoot).invariantSeparatorsPath
        return if (rel.isEmpty() || rel == ".") remoteBase else RemotePaths.normalize("$remoteBase/$rel")
    }

    /** Same size, and not older than the local copy (two seconds of slack for coarse server clocks). */
    private fun isUnchanged(local: File, remote: FileItem?): Boolean =
        remote != null && !remote.isDir && remote.size == local.length() &&
            (remote.modified == 0L || remote.modified + 2_000L >= local.lastModified())

    private fun mkdirs(remote: FileSource, path: String) {
        var current = ""
        for (part in path.trim('/').split('/').filter { it.isNotEmpty() }) {
            current += "/$part"
            remote.mkdir(current)
        }
    }

    private fun uniqueRemoteName(remote: FileSource, dir: String, name: String): String {
        if (remote.stat(RemotePaths.childOf(dir, name)) == null) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val base = name.substring(0, dot)
        val ext = name.substring(dot)
        var i = 1
        while (remote.stat(RemotePaths.childOf(dir, "$base ($i)$ext")) != null) i++
        return "$base ($i)$ext"
    }
}
