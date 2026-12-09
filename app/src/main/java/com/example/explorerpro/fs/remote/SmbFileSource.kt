// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/** An SMB2/SMB3 share: Windows PCs, Samba and most NAS boxes. */
class SmbFileSource(private val profile: RemoteProfile) : FileSource {

    private val client = SMBClient(
        SmbConfig.builder()
            .withTimeout(30, TimeUnit.SECONDS)
            .withSoTimeout(30, TimeUnit.SECONDS)
            .build()
    )

    private val connection: Connection = try {
        client.connect(profile.host, profile.port)
    } catch (e: Exception) {
        client.close()
        throw e
    }

    private val session: Session = try {
        connection.authenticate(
            if (profile.user.isBlank()) AuthenticationContext.anonymous()
            else AuthenticationContext(profile.user, profile.password.toCharArray(), "")
        )
    } catch (e: Exception) {
        connection.close()
        client.close()
        throw e
    }

    private val share: DiskShare = try {
        if (profile.share.isBlank()) throw IOException("Share name is missing")
        session.connectShare(profile.share) as? DiskShare
            ?: throw IOException("\"${profile.share}\" is not a folder share")
    } catch (e: Exception) {
        session.close()
        connection.close()
        client.close()
        throw e
    }

    override fun list(path: String): List<FileItem> = share.list(winPath(path))
        .filter { it.fileName != "." && it.fileName != ".." }
        .map { info ->
            FileItem(
                name = info.fileName,
                path = RemotePaths.childOf(path, info.fileName),
                isDir = isDir(info.fileAttributes),
                size = info.endOfFile,
                modified = info.lastWriteTime.toEpochMillis()
            )
        }

    override fun stat(path: String): FileItem? {
        val target = RemotePaths.normalize(path)
        if (target == "/") return FileItem(profile.share, "/", true, 0L, 0L)
        return try {
            val info = share.getFileInformation(winPath(target))
            val basic = info.basicInformation
            FileItem(
                name = target.substringAfterLast('/'),
                path = target,
                isDir = isDir(basic.fileAttributes),
                size = info.standardInformation.endOfFile,
                modified = basic.lastWriteTime.toEpochMillis()
            )
        } catch (_: Exception) {
            null
        }
    }

    override fun openRead(path: String): InputStream {
        val file = share.openFile(
            winPath(path),
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null
        )
        return object : FilterInputStream(file.inputStream) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    file.close()
                }
            }
        }
    }

    override fun write(path: String, input: InputStream, size: Long) {
        val file = share.openFile(
            winPath(path),
            EnumSet.of(AccessMask.GENERIC_WRITE),
            setOf(FileAttributes.FILE_ATTRIBUTE_NORMAL),
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OVERWRITE_IF,
            null
        )
        try {
            file.outputStream.use { out -> input.copyTo(out, Transfer.BUFFER) }
        } finally {
            file.close()
        }
    }

    override fun mkdir(path: String) {
        val target = RemotePaths.normalize(path)
        if (target == "/" || stat(target) != null) return
        share.mkdir(winPath(target))
    }

    override fun delete(path: String, recursive: Boolean) {
        val target = RemotePaths.normalize(path)
        if (target == "/") throw IOException("Cannot delete the top of the share")
        val item = stat(target) ?: return
        if (item.isDir) {
            if (recursive) list(target).forEach { delete(it.path, true) }
            share.rmdir(winPath(target), false)
        } else {
            share.rm(winPath(target))
        }
    }

    override fun close() {
        runCatching { share.close() }
        runCatching { session.close() }
        runCatching { connection.close() }
        runCatching { client.close() }
    }

    /** SMB uses backslashes and no leading slash: "/Photos/2024" becomes "Photos\2024". */
    private fun winPath(path: String): String = path.trim('/').replace('/', '\\')

    private fun isDir(attributes: Long): Boolean =
        (attributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
}
