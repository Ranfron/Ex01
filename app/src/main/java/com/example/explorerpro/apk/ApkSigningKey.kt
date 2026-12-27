// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.apk

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.X509Certificate
import java.util.Date

/** A signing key with its certificate chain. Pure JVM code: the password is passed in, so it can be unit tested. */
object ApkSigningKey {

    private const val ALIAS = "explorerpro-apk"
    private const val DAY = 86_400_000L

    class Material(val privateKey: PrivateKey, val certificates: List<X509Certificate>) {
        val fingerprint: String get() = sha256Hex(certificates.first().encoded)
    }

    /** Makes a new key and a self-signed certificate (10 years), stored in [file] under [password]. */
    fun create(file: File, password: CharArray): Material {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val now = System.currentTimeMillis()
        val name = X500Name("CN=ExplorerPro APK key, O=ExplorerPro")
        val builder = JcaX509v3CertificateBuilder(
            name, BigInteger.valueOf(now), Date(now - DAY), Date(now + 3650L * DAY), name, pair.public
        )
        val cert = JcaX509CertificateConverter().getCertificate(builder.build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private)))
        val store = KeyStore.getInstance("PKCS12")
        store.load(null, null)
        store.setKeyEntry(ALIAS, pair.private, password, arrayOf<Certificate>(cert))
        file.parentFile?.mkdirs()
        file.outputStream().use { store.store(it, password) }
        return Material(pair.private, listOf(cert))
    }

    /** The key in [file], or null when there is no such file. */
    fun load(file: File, password: CharArray): Material? {
        if (!file.isFile) return null
        val store = KeyStore.getInstance("PKCS12")
        file.inputStream().use { store.load(it, password) }
        val key = store.getKey(ALIAS, password) as? PrivateKey ?: return null
        val chain = store.getCertificateChain(ALIAS)?.map { it as X509Certificate } ?: return null
        if (chain.isEmpty()) return null
        return Material(key, chain)
    }

    /** "AB:CD:..." (SHA-256 of the certificate), the form Android and other tools show. */
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { String.format("%02X", it.toInt() and 0xFF) }
}
