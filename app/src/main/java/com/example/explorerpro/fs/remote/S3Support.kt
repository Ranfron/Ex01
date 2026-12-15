// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import com.example.explorerpro.fs.Epub
import java.time.Instant

/**
 * Where an S3 connection points, worked out from the saved profile: host = the endpoint (s3.amazonaws.com, or
 * https://minio.local:9000), user and password = access key and secret key, share = the bucket, written "bucket" or
 * "bucket@region", and basePath = a folder inside the bucket.
 */
data class S3Config(
    val scheme: String,
    val host: String,
    /** The host as it goes into the Host header: with ":port" unless the port is the default one. */
    val hostHeader: String,
    val bucket: String,
    val region: String,
    /** A folder inside the bucket, without a slash at either end, or "". */
    val prefix: String,
    /** Amazon wants bucket.endpoint; every other endpoint is addressed as endpoint/bucket. */
    val virtualHosted: Boolean
) {
    val requestHost: String get() = if (virtualHosted) "$bucket.$hostHeader" else hostHeader

    /** The path of a request, encoded as it is signed. [key] is "" for the bucket itself. */
    fun canonicalUri(key: String): String =
        if (virtualHosted) {
            "/" + S3Signer.encode(key, keepSlash = true)
        } else {
            "/" + S3Signer.encode(bucket) + (if (key.isEmpty()) "" else "/" + S3Signer.encode(key, keepSlash = true))
        }

    /** The object key for a path inside the connection ("/" is the base folder). */
    fun keyOf(path: String): String = listOf(prefix, path.trim('/')).filter { it.isNotEmpty() }.joinToString("/")

    /** The path inside the connection for an object key: the reverse of [keyOf]. */
    fun pathOf(key: String): String {
        val rest = if (prefix.isNotEmpty() && key.startsWith("$prefix/")) key.substring(prefix.length + 1) else key
        return "/$rest"
    }

    companion object {
        private val REGION = Regex("(?:^|\\.)s3[.-](?:dualstack\\.)?([a-z]{2}(?:-[a-z]+)+-\\d+)\\.")
        private val SCHEME = Regex("^https?://", RegexOption.IGNORE_CASE)

        fun from(profile: RemoteProfile): S3Config {
            val raw = profile.host.trim()
            val scheme = if (raw.startsWith("http://", ignoreCase = true)) "http" else "https"
            val hostAndPort = raw.replace(SCHEME, "").substringBefore('/').trim()
            val host = hostAndPort.substringBefore(':')
            val explicitPort = hostAndPort.substringAfter(':', "").toIntOrNull()
            val defaultPort = if (scheme == "https") 443 else 80
            // A saved port of 443 next to a plain http:// address is the form's default, not a choice.
            val port = explicitPort ?: if (scheme == "http" && profile.port == 443) 80 else profile.port
            val hostHeader = if (port <= 0 || port == defaultPort) host else "$host:$port"
            val bucket = profile.share.substringBefore('@').trim().trim('/')
            val region = profile.share.substringAfter('@', "").trim()
                .ifEmpty { REGION.find(host)?.groupValues?.get(1) ?: "us-east-1" }
            val virtualHosted = host.endsWith("amazonaws.com") && '.' !in bucket
            return S3Config(scheme, host, hostHeader, bucket, region, profile.basePath.trim().trim('/'), virtualHosted)
        }
    }
}

/** Reads the XML answers of S3 with plain text matching, so it runs in unit tests and needs no XML library. */
object S3Xml {
    class Obj(val key: String, val size: Long, val modified: Long)

    /** One page of a listing: the objects, the "folders" (common prefixes) and the token of the next page, if any. */
    class Page(val objects: List<Obj>, val prefixes: List<String>, val next: String?)

    private val OPTIONS = setOf(RegexOption.DOT_MATCHES_ALL)
    private val CONTENTS = Regex("<Contents>(.*?)</Contents>", OPTIONS)
    private val COMMON = Regex("<CommonPrefixes>\\s*<Prefix>(.*?)</Prefix>", OPTIONS)

    fun parseList(xml: String): Page {
        val objects = ArrayList<Obj>()
        for (m in CONTENTS.findAll(xml)) {
            val block = m.groupValues[1]
            val key = tag(block, "Key")?.let { Epub.decode(it) } ?: continue
            objects.add(Obj(key, tag(block, "Size")?.trim()?.toLongOrNull() ?: 0L, millis(tag(block, "LastModified"))))
        }
        val prefixes = COMMON.findAll(xml).map { Epub.decode(it.groupValues[1]) }.toList()
        val truncated = tag(xml, "IsTruncated")?.trim() == "true"
        val next = if (truncated) tag(xml, "NextContinuationToken")?.let { Epub.decode(it) } else null
        return Page(objects, prefixes, next)
    }

    /** "Code: Message" of an S3 error answer, or null when the text is not an error. */
    fun errorMessage(xml: String): String? {
        if ("<Error>" !in xml) return null
        val parts = listOfNotNull(tag(xml, "Code"), tag(xml, "Message")).map { Epub.decode(it.trim()) }
        return parts.joinToString(": ").ifEmpty { null }
    }

    private fun tag(block: String, name: String): String? =
        Regex("<$name>(.*?)</$name>", OPTIONS).find(block)?.groupValues?.get(1)

    private fun millis(text: String?): Long =
        if (text == null) 0L else runCatching { Instant.parse(text.trim()).toEpochMilli() }.getOrDefault(0L)
}
