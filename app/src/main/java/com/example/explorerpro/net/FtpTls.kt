// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.Certificate
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * The certificate for encrypted FTP (FTPS, "AUTH TLS"). It is made once on the phone (BouncyCastle, already part of the
 * app) and kept in the app's private folder, so a computer that trusted it keeps trusting it. It is self-signed, so a
 * client asks once to accept it.
 */
object FtpTls {
    private const val FILE = "ftps.p12"
    private const val ALIAS = "explorerpro-ftps"
    private const val DAY = 86_400_000L

    /** Protects only the key file in the app's private folder; nothing else uses this password. */
    private val PASSWORD = "explorerpro-ftps".toCharArray()

    fun context(dir: File): SSLContext? = runCatching {
        val file = File(dir, FILE)
        val store = load(file) ?: create(file)
        val factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        factory.init(store, PASSWORD)
        SSLContext.getInstance("TLS").apply { init(factory.keyManagers, null, null) }
    }.getOrNull()

    private fun load(file: File): KeyStore? {
        if (!file.isFile) return null
        return runCatching {
            KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, PASSWORD) } }
        }.getOrNull()
    }

    private fun create(file: File): KeyStore {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val now = System.currentTimeMillis()
        val name = X500Name("CN=ExplorerPro FTPS")
        val builder = JcaX509v3CertificateBuilder(
            name, BigInteger.valueOf(now), Date(now - DAY), Date(now + 3650 * DAY), name, pair.public
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(pair.private)
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(signer))
        val store = KeyStore.getInstance("PKCS12")
        store.load(null, null)
        store.setKeyEntry(ALIAS, pair.private, PASSWORD, arrayOf<Certificate>(cert))
        file.outputStream().use { store.store(it, PASSWORD) }
        return store
    }
}
