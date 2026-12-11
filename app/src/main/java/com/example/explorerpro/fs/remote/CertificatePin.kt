// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.X509TrustManager

/**
 * Trust for FTPS servers, with the same rule as an SFTP host key: the certificate seen on the first connection is
 * remembered, and a different one later is refused. No certificate authority is needed, which suits NAS boxes and
 * routers that have their own certificate. The first connection is the moment to check the fingerprint.
 */
internal class CertificatePin(var pinned: String) : X509TrustManager {

    /** The fingerprint of the certificate a connection saw while nothing was pinned yet. */
    var learned: String? = null

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("The FTPS server sent no certificate")
        val fingerprint = fingerprint(leaf)
        if (pinned.isEmpty()) {
            learned = fingerprint
        } else if (fingerprint != pinned) {
            throw CertificateException(CHANGED)
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

    companion object {
        const val CHANGED =
            "The FTPS server's certificate has changed, so the connection was refused. If you trust the change, remove this connection and add it again."

        /** Written like an SSH host key fingerprint: "SHA256:" and the base64 of the digest. */
        fun fingerprint(certificate: X509Certificate): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
        }
    }
}
