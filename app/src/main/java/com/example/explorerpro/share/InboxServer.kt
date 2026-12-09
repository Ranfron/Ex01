// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.share

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The receiving side of nearby share: a small HTTP server on this phone.
 *  GET  /check    answers 200 when the PIN in X-Share-Pin is right. The sender calls it before sending anything.
 *  POST /upload   saves the body as a file. It needs the PIN, the file name in X-File-Name (URL encoded)
 *                 and a Content-Length. The body goes to a ".part" file and is renamed only when complete.
 * Wrong PINs are counted per address; after five in a row that address is refused for five minutes.
 */
class InboxServer(
    private val inbox: File,
    private val pin: String,
    private val onReceived: (String) -> Unit,
    private val onBlocked: (String) -> Unit = {},
    private val guard: AttemptGuard = AttemptGuard()
) {
    private var server: ServerSocket? = null

    @Volatile
    private var running = false
    private val workers: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "inbox-worker").apply { isDaemon = true }
    }

    /** Starts listening on a free port and returns that port. */
    fun start(): Int {
        val socket = ServerSocket(0)
        server = socket
        running = true
        Thread({ acceptLoop(socket) }, "inbox-accept").apply { isDaemon = true }.start()
        return socket.localPort
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        workers.shutdownNow()
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                break
            }
            workers.execute { handle(client) }
        }
    }

    private fun handle(client: Socket) {
        client.use { sock ->
            sock.soTimeout = 30_000
            val address = sock.inetAddress?.hostAddress ?: "unknown"
            val input = BufferedInputStream(sock.getInputStream())
            val out = sock.getOutputStream()
            val request = readLine(input)?.split(' ') ?: return
            if (request.size < 2) return fail(out, 400, "Bad request")
            val headers = readHeaders(input)
            val path = request[1].substringBefore('?')
            when {
                request[0] == "GET" && path == "/check" -> {
                    if (authorize(out, headers, address)) respond(out, 200, "{\"ok\":true}")
                }
                request[0] == "POST" && path == "/upload" -> receive(input, out, headers, address)
                else -> fail(out, 404, "Not found")
            }
        }
    }

    /** Answers true when the PIN is right. Otherwise it writes the refusal and answers false. */
    private fun authorize(out: OutputStream, headers: Map<String, String>, address: String): Boolean {
        if (guard.lockedFor(address) > 0) {
            fail(out, 429, "Too many wrong PINs. Try again in a few minutes.")
            return false
        }
        val given = headers["x-share-pin"].orEmpty()
        // Compare in constant time, so the answer does not reveal how many digits were right.
        val right = MessageDigest.isEqual(given.toByteArray(Charsets.UTF_8), pin.toByteArray(Charsets.UTF_8))
        if (!right) {
            if (guard.failed(address)) onBlocked(address)
            fail(out, 403, "Wrong PIN")
            return false
        }
        guard.succeeded(address)
        return true
    }

    private fun receive(input: InputStream, out: OutputStream, headers: Map<String, String>, address: String) {
        if (!authorize(out, headers, address)) return
        val length = headers["content-length"]?.toLongOrNull() ?: return fail(out, 411, "Content-Length is needed")
        if (length > inbox.usableSpace) return fail(out, 507, "Not enough free space on this phone")
        val name = sanitize(URLDecoder.decode(headers["x-file-name"] ?: "file", "UTF-8"))
        inbox.mkdirs()
        val target = uniqueFile(name)
        val partial = File(target.path + ".part")
        try {
            partial.outputStream().use { copyExactly(input, it, length) }
            if (!partial.renameTo(target)) throw IOException("Could not save ${target.name}")
        } catch (e: IOException) {
            partial.delete()
            return fail(out, 500, "Could not save the file")
        }
        onReceived(target.name)
        val safeName = target.name.replace('"', '\'')
        respond(out, 200, "{\"ok\":true,\"name\":\"$safeName\"}")
    }

    private fun copyExactly(input: InputStream, out: OutputStream, length: Long) {
        val buffer = ByteArray(64 * 1024)
        var left = length
        while (left > 0) {
            val n = input.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
            if (n < 0) throw IOException("The sender stopped early")
            out.write(buffer, 0, n)
            left -= n
        }
    }

    private fun readHeaders(input: InputStream): Map<String, String> {
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        return headers
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 8192) {
            val c = input.read()
            if (c < 0) return if (sb.isEmpty()) null else sb.toString()
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
        }
        return null
    }

    private fun uniqueFile(name: String): File {
        fun taken(n: String) = File(inbox, n).exists() || File(inbox, "$n.part").exists()
        if (!taken(name)) return File(inbox, name)
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val base = name.substring(0, dot)
        val ext = name.substring(dot)
        var i = 1
        while (taken("$base ($i)$ext")) i++
        return File(inbox, "$base ($i)$ext")
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[/\\\\:*?\"<>|\\x00-\\x1f]"), "_").replace("..", "_").trim().ifEmpty { "file" }

    private fun fail(out: OutputStream, code: Int, message: String) {
        respond(out, code, "{\"ok\":false,\"error\":\"$message\"}")
    }

    private fun respond(out: OutputStream, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            404 -> "Not Found"
            411 -> "Length Required"
            429 -> "Too Many Requests"
            507 -> "Insufficient Storage"
            else -> "Internal Server Error"
        }
        out.write(
            ("HTTP/1.1 $code $reason\r\nContent-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)
        )
        out.write(bytes)
        out.flush()
    }

    companion object {
        const val PIN_DIGITS = 6

        /** A PIN from a cryptographic random source, always [PIN_DIGITS] long (leading zeros kept). */
        fun newPin(): String = "%06d".format(SecureRandom().nextInt(1_000_000))
    }
}
