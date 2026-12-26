// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.util.UUID

enum class Protocol(val label: String, val defaultPort: Int) {
    SMB("SMB · Windows PC or NAS", 445),
    SFTP("SFTP · SSH server", 22),
    WEBDAV("WebDAV · Nextcloud, ownCloud, NAS", 443),
    FTP("FTP · router, camera, web host (not encrypted)", 21),
    FTPS("FTPS · FTP with encryption (TLS)", 21),
    S3("S3 · Amazon, Cloudflare R2, MinIO, Wasabi", 443),
    ROOT("This phone, with root access", 0),
    SHIZUKU("This phone, with Shizuku (no root)", 0),
    DROPBOX("Dropbox · your account (sign in)", 443),
    ONEDRIVE("OneDrive · your Microsoft account (sign in)", 443),
    GOOGLE_DRIVE("Google Drive · your Google account (sign in)", 443)
}

/** A saved connection. [password] is stored encrypted on disk (see [ProfileStore]). */
data class RemoteProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: Protocol,
    /** SMB and SFTP: computer, NAS or server name or IP. WebDAV: the full address, e.g. https://nas.local/dav */
    val host: String,
    val port: Int,
    val user: String,
    val password: String,
    /** SMB only: the share name, e.g. "Public". */
    val share: String = "",
    /** Starting folder inside the share, the server or the WebDAV address. */
    val basePath: String = "/",
    /** SFTP only: the server's host key, remembered on the first connection. */
    val fingerprint: String = "",
    /** Root only: when true, nothing on the phone can be changed through this connection. Safe by default. */
    val readOnly: Boolean = true
) {
    /** Never print the password (logs and crash reports). */
    override fun toString(): String = "RemoteProfile(name=$name, protocol=$protocol, host=$host)"
}
