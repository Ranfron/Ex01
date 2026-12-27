// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.remote.FileSource
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/** An HTTP Range request, read from its header. [Whole] means the whole file, [Span] an inclusive byte range. */
object ByteRanges {

    sealed class Parsed {
        object Whole : Parsed()
        object Unsatisfiable : Parsed()
        class Span(val start: Long, val end: Long) : Parsed()
    }

    fun parse(header: String?, size: Long): Parsed {
        if (header.isNullOrBlank() || !header.trim().lowercase().startsWith("bytes=")) return Parsed.Whole
        val spec = header.trim().substring(6).split(',').first().trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return Parsed.Whole
        val first = spec.substring(0, dash).trim()
        val last = spec.substring(dash + 1).trim()
        if (size <= 0L) return Parsed.Unsatisfiable
        if (first.isEmpty()) {
            val suffix = last.toLongOrNull() ?: return Parsed.Whole
            if (suffix <= 0L) return Parsed.Unsatisfiable
            return Parsed.Span(maxOf(0L, size - suffix), size - 1)
        }
        val start = first.toLongOrNull() ?: return Parsed.Whole
        if (start < 0L || start >= size) return Parsed.Unsatisfiable
        val end = if (last.isEmpty()) size - 1 else minOf(last.toLongOrNull() ?: return Parsed.Whole, size - 1)
        if (end < start) return Parsed.Unsatisfiable
        return Parsed.Span(start, end)
    }
}

/**
 * Plays a file that is not a plain file on the phone (an entry of an archive, or a remote source) through a tiny HTTP server
 * on 127.0.0.1 (Amaze's streaming idea, without its cloud SDK). Each stream has its own random token in the address, so no
 * other app can guess a stream. Range requests are answered, so the player can seek.
 */
object MediaStreams {

    private class Entry(val source: FileSource, val path: String, val name: String)

    private val byToken = ConcurrentHashMap<String, Entry>()
    private val tokenByKey = ConcurrentHashMap<String, String>()
    private val random = SecureRandom()
    private var server: Server? = null

    /** Makes [path] of [source] playable under [key] (the file path the player knows it by). Returns the stream address. */
    @Synchronized
    fun register(key: String, source: FileSource, path: String, name: String): String {
        val running = server ?: Server(byToken).also {
            it.start()
            server = it
        }
        val token = tokenByKey[key] ?: ByteArray(16).also { random.nextBytes(it) }
            .joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
            .also { tokenByKey[key] = it }
        byToken[token] = Entry(source, path, name)
        return url(running.port, token, name)
    }

    /** The address to play for [key], or null when [key] is an ordinary file path. */
    @Synchronized
    fun playable(key: String): String? {
        val token = tokenByKey[key] ?: return null
        val entry = byToken[token] ?: return null
        val port = server?.port ?: return null
        return url(port, token, entry.name)
    }

    fun isStreamed(key: String): Boolean = tokenByKey.containsKey(key)

    /** Ends the stream of [key]; the source is closed when no other stream uses it. */
    @Synchronized
    fun release(key: String) {
        val token = tokenByKey.remove(key) ?: return
        val entry = byToken.remove(token) ?: return
        if (byToken.values.none { it.source === entry.source }) runCatching { entry.source.close() }
    }

    private fun url(port: Int, token: String, name: String): String =
        "http://127.0.0.1:$port/$token/${URLEncoder.encode(name, "UTF-8").replace("+", "%20")}"

    private class Server(private val entries: Map<String, Entry>) {
        private val socket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = socket.localPort

        fun start() {
            Thread({
                while (!socket.isClosed) {
                    val client = try {
                        socket.accept()
                    } catch (e: IOException) {
                        return@Thread
                    }
                    Thread({ handle(client) }, "media-stream").apply {
                        isDaemon = true
                        start()
                    }
                }
            }, "media-stream-accept").apply {
                isDaemon = true
                start()
            }
        }

        private fun handle(client: Socket) {
            client.use { s ->
                s.soTimeout = 20_000
                val input = BufferedInputStream(s.getInputStream())
                val out = s.getOutputStream()
                val requestLine = readLine(input) ?: return
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                }
                val parts = requestLine.split(' ')
                if (parts.size < 2 || (parts[0] != "GET" && parts[0] != "HEAD")) {
                    respond(out, 405, "Method Not Allowed", emptyMap(), 0L)
                    return
                }
                val token = parts[1].substringBefore('?').trimStart('/').substringBefore('/')
                val entry = entries[token] ?: return respond(out, 404, "Not Found", emptyMap(), 0L)
                val stat = runCatching { entry.source.stat(entry.path) }.getOrNull()
                if (stat == null || stat.isDir) return respond(out, 404, "Not Found", emptyMap(), 0L)
                val size = stat.size
                val mime = FileKinds.mime(entry.name)
                when (val range = ByteRanges.parse(headers["range"], size)) {
                    is ByteRanges.Parsed.Unsatisfiable ->
                        respond(out, 416, "Range Not Satisfiable", mapOf("Content-Range" to "bytes */$size"), 0L)
                    is ByteRanges.Parsed.Whole -> send(out, parts[0], entry, 0L, size - 1, size, mime, partial = false)
                    is ByteRanges.Parsed.Span -> send(out, parts[0], entry, range.start, range.end, size, mime, partial = true)
                }
            }
        }

        private fun send(
            out: java.io.OutputStream,
            method: String,
            entry: Entry,
            start: Long,
            end: Long,
            size: Long,
            mime: String,
            partial: Boolean,
        ) {
            val length = if (size == 0L) 0L else end - start + 1
            val extra = LinkedHashMap<String, String>()
            extra["Content-Type"] = mime
            extra["Accept-Ranges"] = "bytes"
            extra["Content-Length"] = length.toString()
            if (partial) extra["Content-Range"] = "bytes $start-$end/$size"
            respond(out, if (partial) 206 else 200, if (partial) "Partial Content" else "OK", extra, -1L)
            if (method == "HEAD" || length == 0L) return
            entry.source.openRead(entry.path, start).use { input -> copy(input, out, length) }
        }

        private fun copy(input: InputStream, out: java.io.OutputStream, length: Long) {
            var left = length
            val buffer = ByteArray(64 * 1024)
            while (left > 0) {
                val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                if (n < 0) break
                out.write(buffer, 0, n)
                left -= n
            }
            out.flush()
        }

        /** Writes the status line and headers; [bodyLength] adds a Content-Length when it is 0 or more. */
        private fun respond(out: java.io.OutputStream, code: Int, reason: String, headers: Map<String, String>, bodyLength: Long) {
            val head = StringBuilder("HTTP/1.1 $code $reason\r\n")
            for ((k, v) in headers) head.append(k).append(": ").append(v).append("\r\n")
            if (bodyLength >= 0L && !headers.containsKey("Content-Length")) head.append("Content-Length: ").append(bodyLength).append("\r\n")
            head.append("Connection: close\r\n\r\n")
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }

        private fun readLine(input: InputStream): String? {
            val sb = StringBuilder()
            while (sb.length < 8192) {
                val c = input.read()
                if (c < 0) return if (sb.isEmpty()) null else sb.toString()
                if (c == '\n'.code) return sb.toString().trimEnd('\r')
                sb.append(c.toChar())
            }
            return sb.toString()
        }
    }
}
