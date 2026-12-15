// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Object storage that speaks the S3 protocol: Amazon S3, Cloudflare R2, MinIO, Wasabi, Backblaze B2, DigitalOcean Spaces.
 * Folders do not exist in S3; they are the "/" in object names, and an empty object named "folder/" keeps an empty folder
 * alive. Requests are signed with [S3Signer]. Leave the keys empty to read a public bucket.
 *
 * A file goes up in one request (S3 allows 5 GB that way). Downloads can continue from an offset.
 */
class S3FileSource(private val profile: RemoteProfile) : FileSource {

    private val cfg = S3Config.from(profile)

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    // ───────────────────────── requests ─────────────────────────

    /** A signed request for [key] ("" is the bucket itself). The signed headers are exactly those set here. */
    private fun signed(
        method: String,
        key: String,
        query: Map<String, String> = emptyMap(),
        body: RequestBody? = null,
        payloadHash: String = S3Signer.EMPTY_SHA256,
        extra: Map<String, String> = emptyMap(),
        range: String? = null
    ): Request {
        val amzDate = AMZ_DATE.format(Instant.now())
        val uri = cfg.canonicalUri(key)
        val headers = LinkedHashMap<String, String>()
        headers["host"] = cfg.requestHost
        headers["x-amz-content-sha256"] = payloadHash
        headers["x-amz-date"] = amzDate
        headers.putAll(extra)
        val url = cfg.scheme + "://" + cfg.requestHost + uri + (if (query.isEmpty()) "" else "?" + S3Signer.canonicalQuery(query))
        val builder = Request.Builder().url(url)
        for ((name, value) in headers) {
            if (name != "host") builder.header(name, value)
        }
        builder.header("Accept-Encoding", "identity") // the bytes of the object, never a gzip the library would unpack
        if (range != null) builder.header("Range", range)
        if (profile.user.isNotEmpty()) {
            builder.header(
                "Authorization",
                S3Signer.authorization(method, uri, query, headers, payloadHash, profile.user, profile.password, cfg.region, amzDate)
            )
        }
        val sent = body ?: if (method == "PUT") ByteArray(0).toRequestBody(null) else null
        builder.method(method, sent)
        return builder.build()
    }

    private fun call(request: Request): Response = client.newCall(request).execute()

    private fun fail(response: Response, what: String): Nothing {
        val text = runCatching { response.body?.string().orEmpty() }.getOrDefault("")
        val detail = S3Xml.errorMessage(text) ?: response.message
        response.close()
        throw IOException("$what (${response.code}): $detail")
    }

    private fun text(request: Request, what: String): String =
        call(request).use { response ->
            if (!response.isSuccessful) fail(response, what)
            response.body?.string().orEmpty()
        }

    // ───────────────────────── FileSource ─────────────────────────

    override fun list(path: String): List<FileItem> {
        val dirKey = cfg.keyOf(path)
        val prefix = if (dirKey.isEmpty()) "" else "$dirKey/"
        val out = ArrayList<FileItem>()
        var token: String? = null
        do {
            val query = linkedMapOf("list-type" to "2", "delimiter" to "/", "prefix" to prefix)
            token?.let { query["continuation-token"] = it }
            val page = S3Xml.parseList(text(signed("GET", "", query), "S3 list"))
            for (folder in page.prefixes) {
                val name = folder.removePrefix(prefix).trimEnd('/')
                if (name.isNotEmpty()) out.add(FileItem(name, cfg.pathOf(folder.trimEnd('/')), true, 0L, 0L))
            }
            for (obj in page.objects) {
                val name = obj.key.removePrefix(prefix)
                if (name.isEmpty() || '/' in name) continue // the folder's own marker object
                out.add(FileItem(name, cfg.pathOf(obj.key), false, obj.size, obj.modified))
            }
            token = page.next
        } while (token != null)
        return out
    }

    override fun stat(path: String): FileItem? {
        val key = cfg.keyOf(path)
        if (key.isEmpty()) return FileItem(profile.name, "/", true, 0L, 0L)
        val name = key.substringAfterLast('/')
        call(signed("HEAD", key)).use { response ->
            if (response.isSuccessful) {
                return FileItem(
                    name, RemotePaths.normalize(path), false,
                    response.header("Content-Length")?.toLongOrNull() ?: 0L,
                    lastModified(response.header("Last-Modified"))
                )
            }
            if (response.code != 404) throw IOException("S3 (${response.code}): ${response.message}")
        }
        // No object of that name: it may still be a folder, when something is stored under "name/".
        val query = linkedMapOf("list-type" to "2", "prefix" to "$key/", "max-keys" to "1")
        val page = S3Xml.parseList(text(signed("GET", "", query), "S3 list"))
        return if (page.objects.isNotEmpty() || page.prefixes.isNotEmpty()) {
            FileItem(name, RemotePaths.normalize(path), true, 0L, 0L)
        } else {
            null
        }
    }

    override fun openRead(path: String): InputStream = open(path, null)

    override fun openRead(path: String, offset: Long): InputStream = open(path, if (offset > 0) "bytes=$offset-" else null)

    private fun open(path: String, range: String?): InputStream {
        val response = call(signed("GET", cfg.keyOf(path), range = range))
        if (!response.isSuccessful) fail(response, "S3 read")
        val body = response.body ?: run {
            response.close()
            throw IOException("S3 sent no data")
        }
        return body.byteStream()
    }

    override fun write(path: String, input: InputStream, size: Long) {
        val body = if (size >= 0) streamBody(input, size) else bufferedBody(input)
        call(signed("PUT", cfg.keyOf(path), body = body, payloadHash = S3Signer.UNSIGNED_PAYLOAD)).use { response ->
            if (!response.isSuccessful) fail(response, "S3 upload")
        }
    }

    override fun mkdir(path: String) {
        val key = cfg.keyOf(path)
        if (key.isEmpty()) return
        call(signed("PUT", "$key/")).use { response ->
            if (!response.isSuccessful) fail(response, "S3 new folder")
        }
    }

    override fun delete(path: String, recursive: Boolean) {
        val key = cfg.keyOf(path)
        if (key.isEmpty()) throw IOException("The bucket itself cannot be deleted here")
        if (recursive) deleteTree(key)
        deleteKey(key)
        deleteKey("$key/")
    }

    override fun rename(from: String, to: String) {
        val source = stat(from) ?: throw IOException("Not found: $from")
        if (source.isDir) {
            super<FileSource>.rename(from, to)
            return
        }
        val oldKey = cfg.keyOf(from)
        val copySource = "/" + S3Signer.encode(cfg.bucket + "/" + oldKey, keepSlash = true)
        val answer = call(
            signed("PUT", cfg.keyOf(to), extra = mapOf("x-amz-copy-source" to copySource))
        ).use { response ->
            if (!response.isSuccessful) fail(response, "S3 copy")
            response.body?.string().orEmpty()
        }
        // a copy can answer 200 and still carry an error in the body
        S3Xml.errorMessage(answer)?.let { throw IOException("S3 copy: $it") }
        deleteKey(oldKey)
    }

    override fun close() {
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }

    // ───────────────────────── helpers ─────────────────────────

    private fun deleteKey(key: String) {
        call(signed("DELETE", key)).use { response ->
            if (!response.isSuccessful && response.code != 404) fail(response, "S3 delete")
        }
    }

    /** Deletes everything stored under "key/", one page of the listing at a time. */
    private fun deleteTree(key: String) {
        var token: String? = null
        do {
            val query = linkedMapOf("list-type" to "2", "prefix" to "$key/")
            token?.let { query["continuation-token"] = it }
            val page = S3Xml.parseList(text(signed("GET", "", query), "S3 list"))
            for (obj in page.objects) deleteKey(obj.key)
            token = page.next
        } while (token != null)
    }

    private fun streamBody(input: InputStream, size: Long): RequestBody = object : RequestBody() {
        override fun contentType(): MediaType? = null
        override fun contentLength(): Long = size
        override fun isOneShot(): Boolean = true // the stream cannot be read twice, so no automatic retry
        override fun writeTo(sink: BufferedSink) {
            sink.writeAll(input.source())
        }
    }

    /** S3 needs the length before the data. When it is not known, the data is kept in memory, up to a limit. */
    private fun bufferedBody(input: InputStream): RequestBody {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            out.write(chunk, 0, n)
            if (out.size() > MAX_BUFFERED_BYTES) throw IOException("The size of this file is not known and it is too big to upload this way")
        }
        return out.toByteArray().toRequestBody(null)
    }

    private fun lastModified(header: String?): Long =
        if (header == null) 0L else runCatching {
            ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
        }.getOrDefault(0L)

    private companion object {
        val AMZ_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
        const val MAX_BUFFERED_BYTES = 64 * 1024 * 1024
    }
}
