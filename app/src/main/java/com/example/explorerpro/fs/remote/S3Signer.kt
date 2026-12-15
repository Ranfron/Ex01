// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * AWS Signature Version 4 for S3 and the many storages that speak the same protocol (Cloudflare R2, MinIO, Wasabi,
 * Backblaze B2, DigitalOcean Spaces). Only the signing: no network, so it is checked against the examples AWS publishes.
 */
object S3Signer {

    const val EMPTY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    const val UNSIGNED_PAYLOAD = "UNSIGNED-PAYLOAD"

    private const val HEX_LOWER = "0123456789abcdef"
    private const val HEX_UPPER = "0123456789ABCDEF"

    fun sha256Hex(bytes: ByteArray): String = hex(MessageDigest.getInstance("SHA-256").digest(bytes))

    /** SigV4 percent-encoding: only A-Z a-z 0-9 - _ . ~ stay as they are; every other byte of the UTF-8 text becomes %XX. */
    fun encode(text: String, keepSlash: Boolean = false): String {
        val out = StringBuilder()
        for (b in text.toByteArray(Charsets.UTF_8)) {
            val v = b.toInt() and 0xff
            val c = v.toChar()
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_' || c == '.' || c == '~' || (keepSlash && c == '/')) {
                out.append(c)
            } else {
                out.append('%').append(HEX_UPPER[v ushr 4]).append(HEX_UPPER[v and 15])
            }
        }
        return out.toString()
    }

    /** The query as SigV4 wants it: names and values encoded, sorted by name, then by value. */
    fun canonicalQuery(query: Map<String, String>): String =
        query.entries
            .map { encode(it.key) to encode(it.value) }
            .sortedWith(compareBy({ it.first }, { it.second }))
            .joinToString("&") { it.first + "=" + it.second }

    /**
     * The value of the Authorization header. [headers] holds every header that is signed (at least host, x-amz-content-sha256
     * and x-amz-date). [canonicalUri] is already encoded. [amzDate] looks like 20130524T000000Z.
     */
    fun authorization(
        method: String,
        canonicalUri: String,
        query: Map<String, String>,
        headers: Map<String, String>,
        payloadHash: String,
        accessKey: String,
        secretKey: String,
        region: String,
        amzDate: String
    ): String {
        val date = amzDate.substring(0, 8)
        val byName = headers.mapKeys { it.key.lowercase() }
        val names = byName.keys.sorted()
        val canonicalHeaders = names.joinToString("") { n -> n + ":" + byName.getValue(n).trim() + "\n" }
        val signedHeaders = names.joinToString(";")
        val request = listOf(method, canonicalUri, canonicalQuery(query), canonicalHeaders, signedHeaders, payloadHash)
            .joinToString("\n")
        val scope = "$date/$region/s3/aws4_request"
        val toSign = listOf("AWS4-HMAC-SHA256", amzDate, scope, sha256Hex(request.toByteArray(Charsets.UTF_8)))
            .joinToString("\n")
        val signingKey = hmac(hmac(hmac(hmac(("AWS4" + secretKey).toByteArray(Charsets.UTF_8), date), region), "s3"), "aws4_request")
        val signature = hex(hmac(signingKey, toSign))
        return "AWS4-HMAC-SHA256 Credential=$accessKey/$scope,SignedHeaders=$signedHeaders,Signature=$signature"
    }

    private fun hmac(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun hex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            out.append(HEX_LOWER[v ushr 4]).append(HEX_LOWER[v and 15])
        }
        return out.toString()
    }
}
