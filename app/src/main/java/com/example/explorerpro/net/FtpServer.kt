// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * A small FTP server for file managers and PC programs (Windows Explorer, FileZilla...).
 * Passive mode only. Log in with any user name and the PIN as password.
 * Nothing outside [root] is reachable; with [allowWrite] off the server is read-only.
 */
class FtpServer(
    private val root: File,
    private val pin: String,
    private val allowWrite: Boolean,
    /** Enables encrypted FTP (AUTH TLS) when given; plain FTP keeps working either way. */
    private val tls: SSLContext? = null,
    private val onStats: (clients: Int, sent: Long, received: Long) -> Unit
) {
    private val rootPath: String = root.canonicalPath
    private val pool = Executors.newCachedThreadPool()
    private val openSockets: MutableSet<Socket> = Collections.newSetFromMap(ConcurrentHashMap<Socket, Boolean>())
    private val failures = ConcurrentHashMap<String, LongArray>()
    private val clients = AtomicInteger()
    private val sent = AtomicLong()
    private val received = AtomicLong()
    private var listener: ServerSocket? = null
    private var lastReport = 0L

    @Volatile
    private var running = false

    fun start(port: Int): Int {
        val server = open(port)
        listener = server
        running = true
        pool.execute { acceptLoop(server) }
        return server.localPort
    }

    fun stop() {
        running = false
        try {
            listener?.close()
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

    private fun acceptLoop(server: ServerSocket) {
        while (running) {
            val socket = try {
                server.accept()
            } catch (_: IOException) {
                break
            }
            openSockets.add(socket)
            clients.incrementAndGet()
            report(true)
            try {
                pool.execute {
                    try {
                        Session(socket).run()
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

    private fun same(a: String, b: String): Boolean =
        MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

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

    /** One logged-in (or not yet logged-in) client. */
    private inner class Session(private var control: Socket) {
        private var reader = BufferedReader(InputStreamReader(control.getInputStream(), Charsets.UTF_8))
        private var writer = BufferedWriter(OutputStreamWriter(control.getOutputStream(), Charsets.UTF_8))
        private var protectData = false
        private val ip = control.inetAddress?.hostAddress ?: "?"
        private var cwd = "/"
        private var user = ""
        private var loggedIn = false
        private var passive: ServerSocket? = null
        private var restart = 0L
        private var renameFrom: File? = null

        fun run() {
            try {
                control.soTimeout = 5 * 60 * 1000
                reply("220 Explorer Pro FTP ready")
                while (running) {
                    val line = reader.readLine() ?: break
                    val space = line.indexOf(' ')
                    val command = (if (space < 0) line else line.substring(0, space)).uppercase()
                    val argument = if (space < 0) "" else line.substring(space + 1).trim()
                    if (!handle(command, argument)) break
                }
            } catch (_: IOException) {
                // the client went away
            } catch (_: Exception) {
                // a broken command must never stop the server
            } finally {
                closePassive()
                try {
                    control.close()
                } catch (_: Exception) {
                    // nothing to do
                }
            }
        }

        private fun reply(text: String) {
            writer.write(text)
            writer.write("\r\n")
            writer.flush()
        }

        /** The FEAT list; the TLS lines appear only when encryption is available. */
        private fun features(): String {
            val tlsLines = if (tls != null) " AUTH TLS\r\n PBSZ\r\n PROT\r\n" else ""
            return "211-Features:\r\n UTF8\r\n SIZE\r\n MDTM\r\n REST STREAM\r\n${tlsLines}211 End\r\n"
        }

        /** AUTH TLS: from here on the control connection is encrypted. The 234 answer is sent in clear text first. */
        private fun authTls(argument: String) {
            val context = tls
            if (context == null) {
                reply("502 Encryption is not available on this server")
                return
            }
            if (control is SSLSocket) {
                reply("503 Encryption is already on")
                return
            }
            if (!argument.equals("TLS", ignoreCase = true)) {
                reply("504 Only AUTH TLS is supported")
                return
            }
            reply("234 Starting encryption")
            val raw = control
            val ssl = context.socketFactory.createSocket(raw, raw.inetAddress.hostAddress, raw.port, true) as SSLSocket
            ssl.useClientMode = false
            ssl.soTimeout = raw.soTimeout
            ssl.startHandshake()
            control = ssl
            reader = BufferedReader(InputStreamReader(ssl.getInputStream(), Charsets.UTF_8))
            writer = BufferedWriter(OutputStreamWriter(ssl.getOutputStream(), Charsets.UTF_8))
        }

        /** PROT P encrypts the file transfers too; PROT C turns that off again. */
        private fun protect(argument: String) {
            if (control !is SSLSocket) {
                reply("534 Turn on AUTH TLS first")
                return
            }
            when (argument.uppercase()) {
                "P" -> {
                    protectData = true
                    reply("200 File transfers will be encrypted")
                }
                "C" -> {
                    protectData = false
                    reply("200 File transfers will not be encrypted")
                }
                else -> reply("504 Only PROT P and PROT C are supported")
            }
        }

        /** Encrypts one data connection (server side of the TLS handshake). */
        private fun wrapData(raw: Socket): Socket {
            val context = tls ?: throw IOException("Encryption is not available")
            try {
                val ssl = context.socketFactory.createSocket(raw, raw.inetAddress.hostAddress, raw.port, true) as SSLSocket
                ssl.useClientMode = false
                ssl.soTimeout = 15_000
                ssl.startHandshake()
                return ssl
            } catch (e: IOException) {
                raw.close()
                throw e
            }
        }

        private fun closePassive() {
            try {
                passive?.close()
            } catch (_: Exception) {
                // nothing to do
            }
            passive = null
        }

        /** Returns false when the session is over. */
        private fun handle(command: String, argument: String): Boolean {
            val free = command == "USER" || command == "PASS" || command == "QUIT" || command == "FEAT" ||
                command == "SYST" || command == "OPTS" || command == "NOOP" ||
                command == "AUTH" || command == "PBSZ" || command == "PROT"
            if (!loggedIn && !free) {
                reply("530 Please log in first")
                return true
            }
            when (command) {
                "USER" -> {
                    user = argument
                    reply("331 Password required (use the PIN)")
                }

                "PASS" -> {
                    // one step, so parallel connections cannot all guess before the first failure is counted
                    val result = synchronized(failures) {
                        when {
                            blocked(ip) -> 421
                            same(argument, pin) || same(user, pin) -> {
                                failures.remove(ip)
                                230
                            }
                            else -> {
                                noteFailure(ip)
                                530
                            }
                        }
                    }
                    if (result == 421) {
                        reply("421 Too many wrong passwords, try again in a minute")
                        return false
                    }
                    if (result == 230) {
                        loggedIn = true
                        reply("230 Logged in")
                    } else {
                        reply("530 Wrong password")
                    }
                }

                "AUTH" -> authTls(argument)
                "PBSZ" -> reply("200 PBSZ=0")
                "PROT" -> protect(argument)
                "SYST" -> reply("215 UNIX Type: L8")
                "FEAT" -> {
                    writer.write(features())
                    writer.flush()
                }

                "OPTS", "NOOP" -> reply("200 OK")
                "TYPE", "MODE", "STRU" -> reply("200 OK")
                "ABOR" -> reply("226 OK")
                "QUIT" -> {
                    reply("221 Goodbye")
                    return false
                }

                "PWD", "XPWD" -> reply("257 \"" + cwd.replace("\"", "\"\"") + "\" is the current directory")
                "CWD", "XCWD", "CDUP", "XCUP" -> {
                    val target = resolve(if (command == "CDUP" || command == "XCUP") ".." else argument)
                    if (target != null && target.isDirectory) {
                        cwd = virtual(target)
                        reply("250 Directory changed")
                    } else {
                        reply("550 No such directory")
                    }
                }

                "PASV" -> startPassive(false)
                "EPSV" -> startPassive(true)
                "PORT", "EPRT" -> reply("502 Use passive mode (PASV)")
                "LIST", "NLST" -> list(argument, command == "NLST")
                "RETR" -> retrieve(argument)
                "STOR" -> store(argument, false)
                "APPE" -> store(argument, true)
                "REST" -> {
                    restart = argument.toLongOrNull() ?: 0L
                    reply("350 Restarting at $restart")
                }

                "SIZE" -> {
                    val f = resolve(argument)
                    if (f != null && f.isFile) reply("213 " + f.length()) else reply("550 No such file")
                }

                "MDTM" -> {
                    val f = resolve(argument)
                    if (f != null && f.exists()) {
                        val format = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
                        format.timeZone = TimeZone.getTimeZone("UTC")
                        reply("213 " + format.format(Date(f.lastModified())))
                    } else {
                        reply("550 No such file")
                    }
                }

                "DELE" -> resolveAndRun(argument) { f ->
                    if (f.isFile && f.delete()) reply("250 Deleted") else reply("550 Could not delete")
                }

                "RMD", "XRMD" -> resolveAndRun(argument) { f ->
                    if (f.isDirectory && f.delete()) reply("250 Folder removed") else reply("550 Could not remove (is it empty?)")
                }

                "MKD", "XMKD" -> resolveAndRun(argument) { f ->
                    if (!f.exists() && f.mkdir()) reply("257 \"" + virtual(f) + "\" created") else reply("550 Could not create")
                }

                "RNFR" -> resolveAndRun(argument) { f ->
                    if (f.exists()) {
                        renameFrom = f
                        reply("350 Send the new name (RNTO)")
                    } else {
                        reply("550 No such file")
                    }
                }

                "RNTO" -> resolveAndRun(argument) { to ->
                    val from = renameFrom
                    renameFrom = null
                    if (from != null && !to.exists() && from.renameTo(to)) reply("250 Renamed") else reply("550 Could not rename")
                }

                else -> reply("502 Command not implemented")
            }
            return true
        }

        // A command that changes files: refused when the server is read-only.
        private fun resolveAndRun(argument: String, action: (File) -> Unit) {
            if (!allowWrite) {
                reply("550 The server is read-only")
                return
            }
            val target = resolve(argument)
            if (target == null) {
                reply("550 Not allowed")
            } else {
                action(target)
            }
        }

        // ───────────── paths ─────────────

        private fun resolve(argument: String): File? {
            val base = if (argument.startsWith("/")) "" else cwd
            val parts = ArrayList<String>()
            for (p in (base + "/" + argument).split('/')) {
                if (p.isEmpty() || p == ".") continue
                if (p == "..") {
                    if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                } else {
                    parts.add(p)
                }
            }
            val canonical = try {
                File(root, parts.joinToString("/")).canonicalPath
            } catch (_: IOException) {
                return null
            }
            return if (canonical == rootPath || canonical.startsWith(rootPath + File.separator)) File(canonical) else null
        }

        private fun virtual(file: File): String {
            val rel = file.path.removePrefix(rootPath)
            return if (rel.isEmpty()) "/" else rel
        }

        // ───────────── data connection (passive mode) ─────────────

        private fun startPassive(extended: Boolean) {
            closePassive()
            try {
                val local = control.localAddress
                val server = ServerSocket(0, 1, local)
                passive = server
                val port = server.localPort
                if (extended) {
                    reply("229 Entering Extended Passive Mode (|||$port|)")
                } else {
                    val address = (local as? Inet4Address)?.hostAddress ?: ServerHub.firstIpv4() ?: "127.0.0.1"
                    reply("227 Entering Passive Mode (" + address.replace('.', ',') + "," + (port / 256) + "," + (port % 256) + ")")
                }
            } catch (_: IOException) {
                reply("425 Cannot open a data connection")
            }
        }

        private fun openData(): Socket? {
            val server = passive ?: return null
            return try {
                server.soTimeout = 15_000
                val raw = server.accept()
                if (protectData) wrapData(raw) else raw
            } catch (_: IOException) {
                null
            } finally {
                closePassive()
            }
        }

        private fun list(argument: String, namesOnly: Boolean) {
            var path = argument
            if (path.startsWith("-")) path = path.substringAfter(' ', "") // options such as "-a"
            val target = resolve(path.ifEmpty { "." })
            if (target == null || !target.exists()) {
                reply("550 No such file or directory")
                return
            }
            reply("150 Here comes the listing")
            val data = openData()
            if (data == null) {
                reply("425 Use PASV first")
                return
            }
            try {
                val out = BufferedWriter(OutputStreamWriter(data.getOutputStream(), Charsets.UTF_8))
                val files = if (target.isDirectory) (target.listFiles() ?: emptyArray<File>()).sortedBy { it.name } else listOf(target)
                val recent = SimpleDateFormat("MMM dd HH:mm", Locale.US)
                val old = SimpleDateFormat("MMM dd  yyyy", Locale.US)
                val limit = System.currentTimeMillis() - 180L * 24L * 60L * 60L * 1000L
                for (f in files) {
                    if (namesOnly) {
                        out.write(f.name)
                    } else {
                        val date = Date(f.lastModified())
                        val shown = if (f.lastModified() > limit) recent.format(date) else old.format(date)
                        val size = if (f.isDirectory) 4096L else f.length()
                        out.write((if (f.isDirectory) "drwxr-xr-x" else "-rw-r--r--") + " 1 owner group " + size + " " + shown + " " + f.name)
                    }
                    out.write("\r\n")
                }
                out.flush()
                reply("226 Listing sent")
            } catch (_: IOException) {
                reply("426 Connection closed")
            } finally {
                try {
                    data.close()
                } catch (_: Exception) {
                    // nothing to do
                }
            }
        }

        private fun retrieve(argument: String) {
            val file = resolve(argument)
            if (file == null || !file.isFile) {
                reply("550 No such file")
                return
            }
            reply("150 Opening data connection")
            val data = openData()
            if (data == null) {
                reply("425 Use PASV first")
                return
            }
            val offset = restart
            restart = 0L
            try {
                RandomAccessFile(file, "r").use { raf ->
                    raf.seek(offset)
                    val out = data.getOutputStream()
                    val buf = ByteArray(64 * 1024)
                    while (running) {
                        val n = raf.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        sent.addAndGet(n.toLong())
                        report(false)
                    }
                    out.flush()
                }
                reply("226 Transfer complete")
            } catch (_: IOException) {
                reply("426 Transfer aborted")
            } finally {
                try {
                    data.close()
                } catch (_: Exception) {
                    // nothing to do
                }
            }
        }

        private fun store(argument: String, append: Boolean) {
            if (!allowWrite) {
                reply("550 The server is read-only")
                return
            }
            val file = resolve(argument)
            if (file == null || file.isDirectory || file.parentFile?.isDirectory != true) {
                reply("550 Cannot write there")
                return
            }
            reply("150 Ready to receive")
            val data = openData()
            if (data == null) {
                reply("425 Use PASV first")
                return
            }
            restart = 0L
            try {
                FileOutputStream(file, append).use { output ->
                    val input = data.getInputStream()
                    val buf = ByteArray(64 * 1024)
                    while (running) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        received.addAndGet(n.toLong())
                        report(false)
                    }
                }
                reply("226 Transfer complete")
            } catch (_: IOException) {
                reply("426 Transfer aborted")
            } finally {
                try {
                    data.close()
                } catch (_: Exception) {
                    // nothing to do
                }
            }
        }
    }
}
