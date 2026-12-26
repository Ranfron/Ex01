// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import android.content.Context
import com.example.explorerpro.fs.root.RootFileSource
import com.example.explorerpro.fs.root.ShizukuLauncher
import com.example.explorerpro.shizuku.ShizukuFileSource
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

/** Opens a connection for a saved profile. Every call makes a new connection: close it when done. */
object RemoteSources {

    fun open(context: Context, profile: RemoteProfile): FileSource = when (profile.protocol) {
        Protocol.SMB -> SmbFileSource(profile)
        Protocol.SFTP -> {
            SshCrypto.ensureProvider()
            SftpFileSource(profile) { fingerprint ->
                ProfileStore.pinFingerprint(context.applicationContext, profile.id, fingerprint)
            }
        }
        Protocol.WEBDAV -> WebDavFileSource(profile)
        Protocol.S3 -> S3FileSource(profile)
        Protocol.FTP, Protocol.FTPS -> FtpFileSource(profile) { fingerprint ->
            ProfileStore.pinFingerprint(context.applicationContext, profile.id, fingerprint)
        }
        Protocol.ROOT -> RootFileSource(writable = !profile.readOnly)
        Protocol.SHIZUKU -> ShizukuFileSource(context, writable = !profile.readOnly)
        Protocol.DROPBOX -> DropboxFileSource(profile)
        Protocol.GOOGLE_DRIVE -> GoogleDriveFileSource(profile) { token ->
            ProfileStore.updateSecret(context.applicationContext, profile.id, token)
        }
        Protocol.ONEDRIVE -> OneDriveFileSource(profile) { token ->
            ProfileStore.updateSecret(context.applicationContext, profile.id, token)
        }
    }
}

private object SshCrypto {
    private var done = false

    /**
     * Android ships a stripped "BC" security provider that sshj cannot use for SSH keys.
     * Swap it for the full BouncyCastle provider once per app run.
     */
    @Synchronized
    fun ensureProvider() {
        if (done) return
        done = true
        runCatching {
            Security.removeProvider("BC")
            Security.insertProviderAt(BouncyCastleProvider(), 1)
        }
    }
}
