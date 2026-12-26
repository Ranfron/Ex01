// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.naturalCompare
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Collections
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A small HTTP server: a browser on the same Wi-Fi can browse the folder, download files (also whole
 * folders as ZIP) and upload files. The same address also speaks WebDAV (see [WebDav]), so a PC or Mac can mount the phone
 * as a network drive; changing anything there needs [allowUpload], like the upload form. Every request needs the PIN as
 * the password (HTTP Basic).
 * After 5 wrong passwords an address is blocked for a minute. Nothing outside [root] is reachable.
 */
class HttpFileServer(
    private val root: File,
    private val pin: String,
    private val allowUpload: Boolean,
    private val onStats: (clients: Int, sent: Long, received: Long) -> Unit
) {
    private class Request(
        val method: String,
        val path: String,
        val query: Map<String, String>,
        val headers: Map<String, String>
    )

    private val rootPath: String = root.canonicalPath
    private val XML = "application/xml; charset=utf-8"
    private val pool = Executors.newCachedThreadPool()
    private val openSockets: MutableSet<Socket> = Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())
    private val failures = ConcurrentHashMap<String, LongArray>() // address -> [wrong passwords, window start]
    private val clients = AtomicInteger()
    private val sent = AtomicLong()
    private val received = AtomicLong()
    private var serverSocket: ServerSocket? = null
    private var lastReport = 0L

    @Volatile
    private var running = false

    // ───────────────────────────── start / stop ─────────────────────────────

    /** Listens on [port] (or the next free one). Returns the port in use. */
    fun start(port: Int): Int {
        val listener = open(port)
        serverSocket = listener
        running = true
        pool.execute { acceptLoop(listener) }
        return listener.localPort
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
            // already closed
        }
        // walked directly, not copied with toList(): a connection thread removes its socket at any moment, and toList() of a
        // one-element set throws NoSuchElementException when that happens between its size check and reading the element
        for (s in openSockets) {
            try {
                s.close()
            } catch (_: Exception) {
                // already closed
            }
        }
        pool.shutdownNow()
    }

    private fun open(port: Int): ServerSocket {
        var lastError: IOException? = null
        for (offset in 0..10) {
            try {
                val s = ServerSocket()
                s.reuseAddress = true
                s.bind(InetSocketAddress(port + offset))
                return s
            } catch (e: IOException) {
                lastError = e
            }
        }
        try {
            return ServerSocket(0)
        } catch (e: IOException) {
            throw lastError ?: e
        }
    }

    private fun acceptLoop(listener: ServerSocket) {
        while (running) {
            val socket = try {
                listener.accept()
            } catch (_: IOException) {
                break
            }
            openSockets.add(socket)
            clients.incrementAndGet()
            report(true)
            try {
                pool.execute {
                    try {
                        handle(socket)
                    } finally {
                        openSockets.remove(socket)
                        clients.decrementAndGet()
                        report(true)
                    }
                }
            } catch (_: Exception) {
                openSockets.remove(socket)
                clients.decrementAndGet()
                try {
                    socket.close()
                } catch (_: Exception) {
                    // nothing to do
                }
                break
            }
        }
    }

    private fun report(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastReport < 400L) return
        lastReport = now
        onStats(clients.get(), sent.get(), received.get())
    }

    // ───────────────────────────── one connection ─────────────────────────────

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 30_000
            val input = BufferedInputStream(socket.getInputStream(), 16 * 1024)
            val output = BufferedOutputStream(socket.getOutputStream(), 32 * 1024)
            val request = readRequest(input)
            if (request == null) {
                send(output, 400, "Bad Request", "Bad request")
            } else {
                route(request, socket, input, output)
            }
            output.flush()
            drain(socket, input)
        } catch (_: IOException) {
            // the browser went away: nothing to report
        } catch (_: Exception) {
            // a broken request must never stop the server
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
                // nothing to do
            }
        }
    }

    /**
     * An answer that was sent without reading the whole request (a refused upload, a wrong password) must not be followed
     * by an abrupt close: unread data makes the system reset the connection, and the client can lose the answer. The
     * sending side is closed first and a little of what is still coming is read, so the client sees a clean end.
     */
    private fun drain(socket: Socket, input: InputStream) {
        try {
            socket.shutdownOutput()
            socket.soTimeout = 500
            val buf = ByteArray(8192)
            var total = 0
            while (total < 256 * 1024) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
            }
        } catch (_: Exception) {
            // the client is gone or silent: closing is all that is left
        }
    }

    private fun readLine(input: InputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (bytes.size() == 0) null else String(bytes.toByteArray(), Charsets.UTF_8)
            if (b == '\n'.code) break
            if (b != '\r'.code) {
                bytes.write(b)
                if (bytes.size() > 8192) return null
            }
        }
        return String(bytes.toByteArray(), Charsets.UTF_8)
    }

    private fun readRequest(input: InputStream): Request? {
        val first = readLine(input) ?: return null
        val parts = first.split(' ')
        if (parts.size < 3) return null
        val headers = HashMap<String, String>()
        var count = 0
        while (true) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) break
            count++
            if (count > 64) return null
            val colon = line.indexOf(':')
            if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        val target = parts[1]
        val q = target.indexOf('?')
        val rawPath = if (q >= 0) target.substring(0, q) else target
        val rawQuery = if (q >= 0) target.substring(q + 1) else ""
        val path = try {
            URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8")
        } catch (_: Exception) {
            return null
        }
        val query = HashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val key = if (eq >= 0) pair.substring(0, eq) else pair
            val value = if (eq >= 0) pair.substring(eq + 1) else ""
            try {
                query[URLDecoder.decode(key, "UTF-8")] = URLDecoder.decode(value, "UTF-8")
            } catch (_: Exception) {
                // ignore a broken parameter
            }
        }
        return Request(parts[0].uppercase(), path, query, headers)
    }

    // ───────────────────────────── password ─────────────────────────────

    private fun same(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    /** The PIN may be typed as the password or (by mistake) as the user name. */
    private fun authorized(request: Request): Boolean {
        val header = request.headers["authorization"] ?: return false
        if (!header.startsWith("Basic ", ignoreCase = true)) return false
        val decoded = try {
            String(Base64.getDecoder().decode(header.substring(6).trim()), Charsets.UTF_8)
        } catch (_: Exception) {
            return false
        }
        val colon = decoded.indexOf(':')
        val user = if (colon >= 0) decoded.substring(0, colon) else decoded
        val password = if (colon >= 0) decoded.substring(colon + 1) else ""
        return same(password, pin) || same(user, pin)
    }

    private fun blocked(ip: String): Boolean {
        val f = failures[ip] ?: return false
        if (System.currentTimeMillis() - f[1] > 60_000L) {
            failures.remove(ip)
            return false
        }
        return f[0] >= 5L
    }

    private fun noteFailure(ip: String) {
        val now = System.currentTimeMillis()
        val f = failures.getOrPut(ip) { longArrayOf(0L, now) }
        if (now - f[1] > 60_000L) {
            f[0] = 0L
            f[1] = now
        }
        f[0] = f[0] + 1L
    }

    // ───────────────────────────── routing ─────────────────────────────

    private fun route(request: Request, socket: Socket, input: InputStream, out: OutputStream) {
        val ip = socket.inetAddress?.hostAddress ?: "?"
        // checked and counted in one step: many parallel requests must not all get a guess before the first is counted
        val status = synchronized(failures) {
            when {
                blocked(ip) -> 429
                !authorized(request) -> {
                    if (request.headers.containsKey("authorization")) noteFailure(ip)
                    401
                }
                else -> {
                    failures.remove(ip)
                    200
                }
            }
        }
        if (status == 429) {
            send(out, 429, "Too Many Requests", "Too many wrong passwords. Try again in a minute.")
            return
        }
        if (status == 401) {
            send(out, 401, "Unauthorized", "Password needed", mapOf("WWW-Authenticate" to "Basic realm=\"Explorer Pro\""))
            return
        }
        // a browser sends the saved password along with a form on any web page, so a POST from another site is refused
        if (request.method == "POST" && !RequestOrigin.isSameSite(request.headers["origin"], request.headers["host"])) {
            send(out, 403, "Forbidden", "Cross-site request refused")
            return
        }

        if (WebDav.isDavMethod(request.method)) {
            handleDav(request, input, out)
            return
        }
        if (request.method != "GET" && request.method != "HEAD" && request.method != "POST") {
            send(out, 405, "Method Not Allowed", "Method not allowed")
            return
        }
        val target = resolve(request.path)
        if (target == null) {
            send(out, 403, "Forbidden", "Forbidden")
            return
        }
        if (request.method == "POST") {
            handleUpload(request, target, input, out)
            return
        }
        val head = request.method == "HEAD"
        when {
            !target.exists() -> send(out, 404, "Not Found", "Not found")
            target.isDirectory ->
                if (request.query["zip"] == "1") sendZip(out, target, head) else sendListing(out, target, head)
            else -> sendFile(out, request, target, head)
        }
    }

    /** The real file for a URL path, or null when it is outside the shared folder. */
    private fun resolve(path: String): File? {
        if (path.contains('\u0000')) return null
        val canonical = try {
            File(root, path.trimStart('/')).canonicalPath
        } catch (_: IOException) {
            return null
        }
        return if (canonical == rootPath || canonical.startsWith(rootPath + File.separator)) File(canonical) else null
    }

    private fun relative(file: File): String = file.path.removePrefix(rootPath)

    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    private fun encodePath(rel: String): String =
        "/" + rel.split('/').filter { it.isNotEmpty() }.joinToString("/") { encode(it) }

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    // ───────────────────────────── responses ─────────────────────────────

    private fun writeHeaders(out: OutputStream, status: Int, reason: String, headers: Map<String, String>) {
        val sb = StringBuilder("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
        for ((key, value) in headers) sb.append(key).append(": ").append(value).append("\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    private fun sendBytes(
        out: OutputStream,
        status: Int,
        reason: String,
        type: String,
        body: ByteArray,
        head: Boolean = false,
        extra: Map<String, String> = emptyMap()
    ) {
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = type
        headers["Content-Length"] = body.size.toString()
        headers.putAll(extra)
        writeHeaders(out, status, reason, headers)
        if (!head) out.write(body)
    }

    private fun send(out: OutputStream, status: Int, reason: String, text: String, extra: Map<String, String> = emptyMap()) {
        sendBytes(out, status, reason, "text/plain; charset=utf-8", text.toByteArray(Charsets.UTF_8), false, extra)
    }

    private fun disposition(name: String, attachment: Boolean): String {
        val ascii = name.map { if (it.code in 32..126 && it != '"' && it != '\\') it else '_' }.joinToString("")
        return (if (attachment) "attachment" else "inline") + "; filename=\"" + ascii + "\"; filename*=UTF-8''" + encode(name)
    }

    private fun sendListing(out: OutputStream, dir: File, head: Boolean) {
        val here = relative(dir)
        val entries = (dir.listFiles() ?: emptyArray<File>())
            .filter { !it.name.startsWith(".") }
            .sortedWith(Comparator<File> { a, b ->
                if (a.isDirectory != b.isDirectory) (if (a.isDirectory) -1 else 1) else naturalCompare(a.name, b.name)
            })
        val day = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val title = if (here.isEmpty()) root.name.ifEmpty { "Storage" } else File(here).name
        val html = StringBuilder()
        html.append("<!doctype html><html><head><meta charset=\"utf-8\">")
        html.append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
        html.append("<title>").append(escape(title)).append("</title><style>")
        html.append(":root{color-scheme:light dark}body{font:16px system-ui,sans-serif;margin:0;padding:16px;max-width:900px;margin:auto}")
        html.append("a{color:#0b52c9;text-decoration:none}@media(prefers-color-scheme:dark){a{color:#aec6ff}}")
        html.append("table{width:100%;border-collapse:collapse}td,th{padding:10px 6px;border-bottom:1px solid #8884;text-align:left}")
        html.append("td.n{text-align:right;white-space:nowrap;opacity:.7}.up{margin:16px 0;padding:12px;border:1px dashed #8886;border-radius:12px}")
        html.append("</style></head><body><h2>").append(escape(title)).append("</h2><p>")
        html.append("<a href=\"/\">Home</a>")
        var walked = ""
        for (part in here.split('/').filter { it.isNotEmpty() }) {
            walked += "/$part"
            html.append(" / <a href=\"").append(encodePath(walked)).append("/\">").append(escape(part)).append("</a>")
        }
        html.append(" &nbsp; <a href=\"?zip=1\">Download this folder as ZIP</a></p>")
        if (allowUpload) {
            html.append("<form class=\"up\" method=\"post\" enctype=\"multipart/form-data\">")
            html.append("<input type=\"file\" name=\"files\" multiple> <button type=\"submit\">Upload</button></form>")
        }
        html.append("<table>")
        if (here.isNotEmpty()) {
            val parent = here.substringBeforeLast('/', "")
            html.append("<tr><td colspan=\"3\"><a href=\"").append(encodePath(parent)).append("/\">&larr; ..</a></td></tr>")
        }
        for (f in entries) {
            val href = encodePath("$here/${f.name}") + if (f.isDirectory) "/" else ""
            html.append("<tr><td><a href=\"").append(href).append("\">")
            html.append(if (f.isDirectory) "&#128193; " else "").append(escape(f.name)).append("</a>")
            if (f.isDirectory) html.append(" &nbsp;<a href=\"").append(href).append("?zip=1\">zip</a>")
            html.append("</td><td class=\"n\">").append(if (f.isDirectory) "" else Formatters.size(f.length()))
            html.append("</td><td class=\"n\">").append(day.format(java.util.Date(f.lastModified()))).append("</td></tr>")
        }
        if (entries.isEmpty()) html.append("<tr><td colspan=\"3\">This folder is empty</td></tr>")
        html.append("</table></body></html>")
        sendBytes(out, 200, "OK", "text/html; charset=utf-8", html.toString().toByteArray(Charsets.UTF_8), head)
    }

    private fun sendFile(out: OutputStream, request: Request, file: File, head: Boolean) {
        val length = file.length()
        var start = 0L
        var end = length - 1
        var partial = false
        val range = request.headers["range"]
        if (range != null && range.startsWith("bytes=")) {
            val spec = range.removePrefix("bytes=").substringBefore(',').trim()
            val dash = spec.indexOf('-')
            if (dash >= 0) {
                val from = spec.substring(0, dash)
                val to = spec.substring(dash + 1)
                if (from.isEmpty()) {
                    val last = to.toLongOrNull()
                    if (last != null) start = maxOf(0L, length - last)
                } else {
                    start = from.toLongOrNull() ?: 0L
                    end = if (to.isEmpty()) length - 1 else minOf(to.toLongOrNull() ?: (length - 1), length - 1)
                }
                partial = true
            }
        }
        if (partial && (start > end || start >= length)) {
            send(out, 416, "Range Not Satisfiable", "Range not satisfiable", mapOf("Content-Range" to "bytes */$length"))
            return
        }
        var type = FileKinds.mime(file.name)
        if (type == "*/*") type = "application/octet-stream"
        if (type.startsWith("text/")) type += "; charset=utf-8"
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = type
        headers["Accept-Ranges"] = "bytes"
        headers["Content-Length"] = (if (length == 0L) 0L else end - start + 1).toString()
        headers["Content-Disposition"] = disposition(file.name, request.query["download"] == "1")
        if (partial) headers["Content-Range"] = "bytes $start-$end/$length"
        writeHeaders(out, if (partial) 206 else 200, if (partial) "Partial Content" else "OK", headers)
        if (head || length == 0L) return
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(start)
            var left = end - start + 1
            val buf = ByteArray(64 * 1024)
            while (left > 0 && running) {
                val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                left -= n
                sent.addAndGet(n.toLong())
                report(false)
            }
        }
    }

    /** A whole folder as one ZIP, packed while it is sent (so nothing is stored on the phone). */
    private fun sendZip(out: OutputStream, dir: File, head: Boolean) {
        val base = dir.name.ifEmpty { "storage" }
        val headers = LinkedHashMap<String, String>()
        headers["Content-Type"] = "application/zip"
        headers["Content-Disposition"] = disposition("$base.zip", true)
        writeHeaders(out, 200, "OK", headers)
        if (head) return
        val zip = ZipOutputStream(out)
        addToZip(zip, dir, base)
        zip.finish()
        zip.flush()
    }

    private fun addToZip(zip: ZipOutputStream, f: File, entry: String) {
        if (!running || FileOps.isSymlink(f)) return
        if (entry.contains('/') && f.name.startsWith(".")) return
        if (f.isDirectory) {
            zip.putNextEntry(ZipEntry("$entry/"))
            zip.closeEntry()
            f.listFiles()?.sortedBy { it.name }?.forEach { addToZip(zip, it, "$entry/${it.name}") }
        } else {
            zip.putNextEntry(ZipEntry(entry).apply { time = f.lastModified() })
            f.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (running) {
                    val n = input.read(buf)
                    if (n < 0) break
                    zip.write(buf, 0, n)
                    sent.addAndGet(n.toLong())
                    report(false)
                }
            }
            zip.closeEntry()
        }
    }

    // ───────────────────────────── WebDAV ─────────────────────────────

    private fun isRoot(f: File): Boolean = f.path == rootPath

    private fun davHref(f: File): String {
        val path = encodePath(relative(f))
        return if (f.isDirectory && !path.endsWith("/")) "$path/" else path
    }

    private fun handleDav(request: Request, input: InputStream, out: OutputStream) {
        val method = request.method
        if (method in WebDav.writeMethods && !allowUpload) {
            send(out, 403, "Forbidden", "Read only: uploads are switched off")
            return
        }
        if (method == "OPTIONS") {
            val headers = mapOf(
                "DAV" to (if (allowUpload) "1, 2" else "1"),
                "Allow" to (if (allowUpload) WebDav.ALLOW_WRITE else WebDav.ALLOW_READ),
                "MS-Author-Via" to "DAV"
            )
            sendBytes(out, 200, "OK", "text/plain; charset=utf-8", ByteArray(0), false, headers)
            return
        }
        val target = resolve(request.path)
        if (target == null) {
            send(out, 403, "Forbidden", "Forbidden")
            return
        }
        when (method) {
            "PROPFIND" -> davPropfind(request, target, out)
            "PROPPATCH" -> sendBytes(out, 207, "Multi-Status", XML, WebDav.propPatchAnswer(davHref(target)).toByteArray(Charsets.UTF_8))
            "PUT" -> davPut(request, target, input, out)
            "MKCOL" -> davMkcol(target, out)
            "DELETE" -> davDelete(target, out)
            "MOVE", "COPY" -> davMoveCopy(request, target, method == "MOVE", out)
            "LOCK" -> {
                val token = "opaquelocktoken:" + UUID.randomUUID()
                sendBytes(out, 200, "OK", XML, WebDav.lockAnswer(token).toByteArray(Charsets.UTF_8), false, mapOf("Lock-Token" to "<$token>"))
            }
            "UNLOCK" -> sendBytes(out, 204, "No Content", "text/plain", ByteArray(0))
        }
    }

    private fun davPropfind(request: Request, target: File, out: OutputStream) {
        if (!target.exists()) {
            send(out, 404, "Not Found", "Not found")
            return
        }
        val files = ArrayList<File>()
        files.add(target)
        if (WebDav.depth(request.headers["depth"]) >= 1 && target.isDirectory) {
            target.listFiles()?.filter { !it.name.startsWith(".") }?.sortedBy { it.name }?.let { files.addAll(it) }
        }
        val items = files.map { f ->
            var mime = FileKinds.mime(f.name)
            if (mime == "*/*") mime = "application/octet-stream"
            WebDav.Resource(
                href = davHref(f),
                name = if (isRoot(f)) root.name.ifEmpty { "Storage" } else f.name,
                dir = f.isDirectory,
                size = if (f.isDirectory) 0L else f.length(),
                modified = f.lastModified(),
                mime = mime
            )
        }
        sendBytes(out, 207, "Multi-Status", XML, WebDav.multistatus(items).toByteArray(Charsets.UTF_8))
    }

    private fun davPut(request: Request, target: File, input: InputStream, out: OutputStream) {
        if (target.isDirectory || isRoot(target)) {
            send(out, 405, "Method Not Allowed", "That is a folder")
            return
        }
        val parent = target.parentFile
        if (parent == null || !parent.isDirectory) {
            send(out, 409, "Conflict", "The folder does not exist")
            return
        }
        if (request.headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
            send(out, 411, "Length Required", "Send a Content-Length")
            return
        }
        val length = request.headers["content-length"]?.toLongOrNull() ?: 0L
        if (length > parent.usableSpace) {
            send(out, 507, "Insufficient Storage", "Not enough free space on this phone")
            return
        }
        if (request.headers["expect"]?.contains("100-continue", ignoreCase = true) == true) {
            out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }
        val existed = target.exists()
        // Written beside the target and renamed when complete, so a dropped connection never leaves a half file under the real name.
        val partial = File(parent, ".${target.name}.${System.nanoTime()}.part")
        val body = LimitedInputStream(input, length)
        var copied = 0L
        try {
            partial.outputStream().buffered().use { sink ->
                val buf = ByteArray(64 * 1024)
                while (running) {
                    val n = body.read(buf)
                    if (n < 0) break
                    sink.write(buf, 0, n)
                    copied += n
                }
            }
            if (copied != length) {
                partial.delete() // cut off
                return
            }
            if (existed && !target.delete()) {
                partial.delete()
                send(out, 500, "Internal Server Error", "Cannot replace the file")
                return
            }
            if (!partial.renameTo(target)) {
                partial.delete()
                send(out, 500, "Internal Server Error", "Cannot save the file")
                return
            }
        } catch (e: IOException) {
            partial.delete()
            throw e
        }
        received.addAndGet(length)
        report(true)
        if (existed) sendBytes(out, 204, "No Content", "text/plain", ByteArray(0)) else sendBytes(out, 201, "Created", "text/plain", ByteArray(0))
    }

    private fun davMkcol(target: File, out: OutputStream) {
        val parent = target.parentFile
        when {
            target.exists() -> send(out, 405, "Method Not Allowed", "Already exists")
            parent == null || !parent.isDirectory -> send(out, 409, "Conflict", "The folder above does not exist")
            !target.mkdir() -> send(out, 500, "Internal Server Error", "Cannot create the folder")
            else -> sendBytes(out, 201, "Created", "text/plain", ByteArray(0))
        }
    }

    private fun davDelete(target: File, out: OutputStream) {
        when {
            !target.exists() -> send(out, 404, "Not Found", "Not found")
            isRoot(target) -> send(out, 403, "Forbidden", "The shared folder itself cannot be deleted")
            !FileOps.delete(target, FileOps.NoTicker) -> send(out, 500, "Internal Server Error", "Could not delete everything")
            else -> sendBytes(out, 204, "No Content", "text/plain", ByteArray(0))
        }
    }

    private fun davMoveCopy(request: Request, source: File, move: Boolean, out: OutputStream) {
        val destPath = WebDav.destinationPath(request.headers["destination"])
        val dest = destPath?.let { resolve(it) }
        when {
            destPath == null -> send(out, 400, "Bad Request", "Destination is missing")
            dest == null -> send(out, 403, "Forbidden", "That destination is outside the shared folder")
            !source.exists() -> send(out, 404, "Not Found", "Not found")
            isRoot(source) || isRoot(dest) -> send(out, 403, "Forbidden", "The shared folder itself cannot be moved or replaced")
            source.path == dest.path -> send(out, 403, "Forbidden", "Source and destination are the same")
            dest.path.startsWith(source.path + File.separator) -> send(out, 403, "Forbidden", "A folder cannot go into itself")
            // overwriting a folder that holds the source would delete the source first
            source.path.startsWith(dest.path + File.separator) -> send(out, 403, "Forbidden", "The destination holds the source")
            dest.parentFile?.isDirectory != true -> send(out, 409, "Conflict", "The destination folder does not exist")
            else -> {
                val existed = dest.exists()
                val overwrite = request.headers["overwrite"]?.trim()?.uppercase() != "F"
                if (existed && !overwrite) {
                    send(out, 412, "Precondition Failed", "The destination exists")
                    return
                }
                if (existed && !FileOps.delete(dest, FileOps.NoTicker)) {
                    send(out, 500, "Internal Server Error", "Cannot replace the destination")
                    return
                }
                if (move) {
                    if (!source.renameTo(dest)) {
                        copyAs(source, dest)
                        FileOps.delete(source, FileOps.NoTicker)
                    }
                } else {
                    copyAs(source, dest)
                }
                if (existed) sendBytes(out, 204, "No Content", "text/plain", ByteArray(0)) else sendBytes(out, 201, "Created", "text/plain", ByteArray(0))
            }
        }
    }

    /** Copies [src] to exactly [dest] ([FileOps.copy] keeps the source's name, so it is copied to a scratch folder first). */
    private fun copyAs(src: File, dest: File) {
        val scratch = File(dest.parentFile, ".dav-${System.nanoTime()}")
        if (!scratch.mkdir()) throw IOException("Cannot create a scratch folder")
        try {
            FileOps.copy(src, scratch, FileOps.NoTicker)
            if (!File(scratch, src.name).renameTo(dest)) throw IOException("Cannot place ${dest.name}")
        } finally {
            FileOps.delete(scratch, FileOps.NoTicker)
        }
    }

    // ───────────────────────────── upload (multipart/form-data) ─────────────────────────────

    private class LimitedInputStream(private val source: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int {
            if (left <= 0L) return -1
            val b = source.read()
            if (b >= 0) left--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0L) return -1
            val n = source.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n.toLong()
            return n
        }
    }

    private fun indexOf(buf: ByteArray, length: Int, pattern: ByteArray): Int {
        if (pattern.isEmpty() || length < pattern.size) return -1
        val last = length - pattern.size
        var i = 0
        while (i <= last) {
            if (buf[i] == pattern[0]) {
                var j = 1
                while (j < pattern.size && buf[i + j] == pattern[j]) j++
                if (j == pattern.size) return i
            }
            i++
        }
        return -1
    }

    /** Copies to [out] (when given) until [delimiter] is found and consumed. False if the data ends first. */
    private fun copyUntil(input: PushbackInputStream, delimiter: ByteArray, out: OutputStream?): Boolean {
        val chunk = 32 * 1024
        val buf = ByteArray(chunk + delimiter.size)
        var have = 0
        while (true) {
            val n = input.read(buf, have, chunk)
            if (n < 0) {
                out?.write(buf, 0, have)
                return false
            }
            have += n
            val at = indexOf(buf, have, delimiter)
            if (at >= 0) {
                out?.write(buf, 0, at)
                val after = at + delimiter.size
                if (have > after) input.unread(buf, after, have - after)
                return true
            }
            val keep = delimiter.size - 1
            if (have > keep) {
                out?.write(buf, 0, have - keep)
                System.arraycopy(buf, have - keep, buf, 0, keep)
                have = keep
            }
        }
    }

    private fun cleanName(raw: String): String? {
        val leaf = raw.replace("%22", "\"").substringAfterLast('/').substringAfterLast('\\').trim()
        if (leaf.isEmpty() || leaf == "." || leaf == "..") return null
        return leaf
    }

    private fun handleUpload(request: Request, dir: File, input: InputStream, out: OutputStream) {
        if (!allowUpload) {
            send(out, 403, "Forbidden", "Uploads are switched off")
            return
        }
        if (!dir.isDirectory) {
            send(out, 404, "Not Found", "Not a folder")
            return
        }
        val type = request.headers["content-type"] ?: ""
        val boundary = Regex("boundary=(?:\"([^\"]+)\"|([^;\\s]+))", RegexOption.IGNORE_CASE)
            .find(type)?.let { m -> m.groupValues[1].ifEmpty { m.groupValues[2] } }
        val length = request.headers["content-length"]?.toLongOrNull()
        if (!type.startsWith("multipart/form-data", ignoreCase = true) || boundary.isNullOrEmpty() || length == null) {
            send(out, 400, "Bad Request", "Use the upload form")
            return
        }
        if (request.headers["expect"]?.contains("100-continue", ignoreCase = true) == true) {
            out.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
            out.flush()
        }
        val body = PushbackInputStream(LimitedInputStream(input, length), 70_000)
        val firstBoundary = ("--" + boundary).toByteArray(Charsets.ISO_8859_1)
        val delimiter = ("\r\n--" + boundary).toByteArray(Charsets.ISO_8859_1)
        val filenameRule = Regex("filename=\"([^\"]*)\"", RegexOption.IGNORE_CASE)

        if (copyUntil(body, firstBoundary, null)) {
            while (true) {
                val b1 = body.read()
                val b2 = body.read()
                if (b1 < 0 || b2 < 0) break
                if (b1 == '-'.code && b2 == '-'.code) break // the closing boundary
                var filename: String? = null
                var lines = 0
                while (true) {
                    val line = readLine(body) ?: break
                    if (line.isEmpty()) break
                    lines++
                    if (lines > 32) break
                    if (line.startsWith("content-disposition", ignoreCase = true)) {
                        filename = filenameRule.find(line)?.groupValues?.get(1)
                    }
                }
                val clean = filename?.let { cleanName(it) }
                var target: File? = null
                var sink: OutputStream? = null
                if (!clean.isNullOrEmpty()) {
                    val file = FileOps.uniqueTarget(dir, clean)
                    target = file
                    sink = file.outputStream().buffered()
                }
                val found = try {
                    copyUntil(body, delimiter, sink)
                } finally {
                    sink?.close()
                }
                if (target != null) {
                    if (found) {
                        received.addAndGet(target.length())
                        report(true)
                    } else {
                        target.delete() // the upload was cut off
                    }
                }
                if (!found) break
            }
        }
        val back = encodePath(relative(dir)).let { if (it.endsWith("/")) it else "$it/" }
        sendBytes(out, 303, "See Other", "text/plain; charset=utf-8", ByteArray(0), false, mapOf("Location" to back))
    }
}
