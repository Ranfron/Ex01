// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import android.util.Xml
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import org.xmlpull.v1.XmlPullParser
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URLEncoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * WebDAV: Nextcloud, ownCloud, Synology, QNAP and most NAS boxes.
 * Plain HTTP(S) requests: PROPFIND to list, GET, PUT, MKCOL, DELETE and MOVE.
 */
class WebDavFileSource(profile: RemoteProfile) : FileSource {

    private val base: String = profile.host.trim().trimEnd('/')
    private val basePath: String = runCatching { URI(base).path.trimEnd('/') }.getOrDefault("")
    private val auth: String = Credentials.basic(profile.user, profile.password, Charsets.UTF_8)
    private val propfindBody = PROPFIND_XML.toRequestBody("application/xml; charset=utf-8".toMediaType())

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    init {
        require(base.startsWith("https://") || base.startsWith("http://")) {
            "The address must start with https:// or http://"
        }
    }

    override fun list(path: String): List<FileItem> {
        val target = RemotePaths.normalize(path)
        val items = propfind(path, collection = true, depth = "1") ?: throw IOException("Folder not found: $path")
        return items.filter { it.path != target }
    }

    override fun stat(path: String): FileItem? {
        if (RemotePaths.normalize(path) == "/") return FileItem("/", "/", true, 0L, 0L)
        return propfind(path, collection = false, depth = "0")?.firstOrNull()
    }

    override fun openRead(path: String): InputStream = openRange(path, 0L)

    override fun openRead(path: String, offset: Long): InputStream = openRange(path, offset)

    /** Asks the server for the bytes from [offset] on (HTTP Range). A server that ignores Range is skipped through by hand. */
    private fun openRange(path: String, offset: Long): InputStream {
        val builder = request(path).get()
        if (offset > 0) builder.header("Range", "bytes=$offset-")
        val response = call(builder.build())
        if (!response.isSuccessful) {
            response.close()
            throw IOException("Server replied HTTP ${response.code}")
        }
        val body = response.body ?: run {
            response.close()
            throw IOException("Empty reply from server")
        }
        val stream = body.byteStream()
        if (offset > 0 && response.code != 206) skipFully(stream, offset)
        return object : FilterInputStream(stream) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    response.close()
                }
            }
        }
    }

    override fun write(path: String, input: InputStream, size: Long) {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength(): Long = size
            override fun writeTo(sink: BufferedSink) {
                sink.writeAll(input.source())
            }
        }
        call(request(path).put(body).build()).use { r ->
            if (!r.isSuccessful) throw IOException("Upload failed: HTTP ${r.code}")
        }
    }

    override fun mkdir(path: String) {
        if (RemotePaths.normalize(path) == "/" || stat(path) != null) return
        call(request(path, collection = true).method("MKCOL", null).build()).use { r ->
            if (!r.isSuccessful) throw IOException("Could not create folder: HTTP ${r.code}")
        }
    }

    override fun delete(path: String, recursive: Boolean) {
        if (RemotePaths.normalize(path) == "/") throw IOException("Cannot delete the top folder")
        // WebDAV removes a folder with everything inside it in one request.
        val isDir = stat(path)?.isDir == true
        call(request(path, collection = isDir).delete().build()).use { r ->
            if (!r.isSuccessful && r.code != 404) throw IOException("Delete failed: HTTP ${r.code}")
        }
    }

    override fun rename(from: String, to: String) {
        val isDir = stat(from)?.isDir == true
        call(
            request(from, collection = isDir)
                .method("MOVE", null)
                .header("Destination", url(to, isDir))
                .header("Overwrite", "F")
                .build()
        ).use { r ->
            if (!r.isSuccessful) throw IOException("Rename failed: HTTP ${r.code}")
        }
    }

    override fun close() {
        client.connectionPool.evictAll()
    }

    private fun propfind(path: String, collection: Boolean, depth: String): List<FileItem>? {
        val req = request(path, collection)
            .method("PROPFIND", propfindBody)
            .header("Depth", depth)
            .build()
        call(req).use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw IOException("Server replied HTTP ${r.code}")
            val body = r.body ?: throw IOException("Empty reply from server")
            return parseMultistatus(body.byteStream())
        }
    }

    private fun parseMultistatus(stream: InputStream): List<FileItem> {
        val out = ArrayList<FileItem>()
        val parser = Xml.newPullParser()
        parser.setInput(stream, "UTF-8")
        var href: String? = null
        var isDir = false
        var size = 0L
        var modified = 0L
        var tag = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    tag = (parser.name ?: "").substringAfter(':')
                    if (tag == "response") {
                        href = null
                        isDir = false
                        size = 0L
                        modified = 0L
                    }
                    if (tag == "collection") isDir = true
                }
                XmlPullParser.TEXT -> {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        when (tag) {
                            "href" -> if (href == null) href = text
                            "getcontentlength" -> size = text.toLongOrNull() ?: 0L
                            "getlastmodified" -> modified = parseHttpDate(text)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = (parser.name ?: "").substringAfter(':')
                    if (name == "response") {
                        val h = href
                        if (h != null) out += toItem(h, isDir, size, modified)
                    }
                    tag = ""
                }
            }
            event = parser.next()
        }
        return out
    }

    /** Turns an href from the server (a percent-encoded address) into a path relative to the base address. */
    private fun toItem(href: String, isDir: Boolean, size: Long, modified: Long): FileItem {
        val decoded = runCatching { URI(href).path }.getOrNull() ?: href
        val rel = decoded.removePrefix(basePath).trim('/')
        return FileItem(
            name = rel.substringAfterLast('/'),
            path = RemotePaths.normalize(rel),
            isDir = isDir,
            size = if (isDir) 0L else size,
            modified = modified
        )
    }

    private fun parseHttpDate(text: String): Long = runCatching {
        ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    }.getOrDefault(0L)

    private fun url(path: String, collection: Boolean): String {
        val tail = path.split('/').filter { it.isNotEmpty() }.joinToString("/") { enc(it) }
        return base + "/" + tail + (if (collection && tail.isNotEmpty()) "/" else "")
    }

    private fun request(path: String, collection: Boolean = false): Request.Builder =
        Request.Builder().url(url(path, collection)).header("Authorization", auth)

    private fun call(request: Request): Response = client.newCall(request).execute()

    private fun enc(segment: String): String = URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private companion object {
        const val PROPFIND_XML = """<?xml version="1.0" encoding="utf-8"?>""" +
            """<d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/>""" +
            """<d:getlastmodified/></d:prop></d:propfind>"""
    }
}
