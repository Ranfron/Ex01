// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.SecurityUtils
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.PublicKey
import java.util.EnumSet

/**
 * SFTP over SSH: Linux servers, Raspberry Pi, many NAS boxes.
 * The server's host key is remembered on the first connection. If it changes later, the connection is refused.
 */
class SftpFileSource(
    private val profile: RemoteProfile,
    onNewHostKey: (String) -> Unit
) : FileSource {

    private val ssh = SSHClient()
    private val verifier = PinnedHostKey(profile.fingerprint, onNewHostKey)

    private val sftp: SFTPClient = try {
        ssh.setConnectTimeout(15_000)
        ssh.setTimeout(30_000)
        ssh.addHostKeyVerifier(verifier)
        ssh.connect(profile.host, profile.port)
        ssh.authPassword(profile.user, profile.password)
        ssh.newSFTPClient()
    } catch (e: Exception) {
        runCatching { ssh.disconnect() }
        if (verifier.changed) throw IOException(HOST_CHANGED, e)
        throw e
    }

    override fun list(path: String): List<FileItem> = sftp.ls(RemotePaths.normalize(path))
        .filter { it.name != "." && it.name != ".." }
        .map { info ->
            FileItem(
                name = info.name,
                path = RemotePaths.childOf(path, info.name),
                isDir = info.isDirectory,
                size = info.attributes.size,
                modified = info.attributes.mtime * 1000L
            )
        }

    override fun stat(path: String): FileItem? {
        val target = RemotePaths.normalize(path)
        if (target == "/") return FileItem("/", "/", true, 0L, 0L)
        val attrs = sftp.statExistence(target) ?: return null
        return FileItem(
            name = target.substringAfterLast('/'),
            path = target,
            isDir = attrs.type == FileMode.Type.DIRECTORY,
            size = attrs.size,
            modified = attrs.mtime * 1000L
        )
    }

    override fun openRead(path: String): InputStream {
        val remote = sftp.open(RemotePaths.normalize(path), EnumSet.of(OpenMode.READ))
        return object : FilterInputStream(remote.RemoteFileInputStream()) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    remote.close()
                }
            }
        }
    }

    override fun openRead(path: String, offset: Long): InputStream {
        val remote = sftp.open(RemotePaths.normalize(path), EnumSet.of(OpenMode.READ))
        return object : FilterInputStream(remote.RemoteFileInputStream(offset)) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    remote.close()
                }
            }
        }
    }

    override fun write(path: String, input: InputStream, size: Long) {
        val remote = sftp.open(
            RemotePaths.normalize(path),
            EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)
        )
        try {
            remote.RemoteFileOutputStream().use { out -> input.copyTo(out, Transfer.BUFFER) }
        } finally {
            remote.close()
        }
    }

    override fun mkdir(path: String) {
        val target = RemotePaths.normalize(path)
        if (target != "/" && stat(target) == null) sftp.mkdir(target)
    }

    override fun delete(path: String, recursive: Boolean) {
        val target = RemotePaths.normalize(path)
        if (target == "/") throw IOException("Cannot delete the top folder")
        val item = stat(target) ?: return
        if (item.isDir) {
            if (recursive) list(target).forEach { delete(it.path, true) }
            sftp.rmdir(target)
        } else {
            sftp.rm(target)
        }
    }

    override fun rename(from: String, to: String) {
        sftp.rename(RemotePaths.normalize(from), RemotePaths.normalize(to))
    }

    override fun close() {
        runCatching { sftp.close() }
        runCatching { ssh.disconnect() }
    }

    /** Accepts the stored key, or stores it when the connection has none yet. Refuses a different key. */
    private class PinnedHostKey(
        private val pinned: String,
        private val onNew: (String) -> Unit
    ) : HostKeyVerifier {

        @Volatile
        var changed = false
            private set

        // We pin keys ourselves, so there is no preferred-algorithm list to offer the server.
        override fun findExistingAlgorithms(hostname: String, port: Int): MutableList<String> = mutableListOf()

        override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
            val fingerprint = SecurityUtils.getFingerprint(key)
            if (pinned.isEmpty()) {
                onNew(fingerprint)
                return true
            }
            if (pinned == fingerprint) return true
            changed = true
            return false
        }
    }

    private companion object {
        const val HOST_CHANGED =
            "The server's host key has changed, so the connection was refused. If you trust the change, remove this connection and add it again."
    }
}
