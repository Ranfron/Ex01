// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager

/**
 * Plain FTP (passive mode, UTF-8 names): routers with a USB disk, cameras, web hosts, old servers.
 * Lists with MLSD when the server knows it (exact sizes and times), with LIST otherwise. Downloads can continue
 * from a byte offset (REST), so an interrupted download resumes.
 *
 * Plain FTP has no encryption: the password and the files cross the network as they are. Use it only on a network you trust.
 * FTPS ([Protocol.FTPS]) is explicit TLS (AUTH TLS, RFC 4217): the control and the data connections are encrypted. The
 * server certificate is remembered on the first connection, as an SFTP host key is (see [CertificatePin]).
 * One connection does one thing at a time: a download that is still open is stopped when another call comes in.
 */
class FtpFileSource(
    private val profile: RemoteProfile,
    forceList: Boolean = false,
    /** Called once with the certificate fingerprint of a new FTPS server, so the profile can keep it. */
    private val onNewCertificate: (String) -> Unit = {}
) : FileSource {

    private class Reply(val code: Int, val text: String)

    /** The control connection. It becomes a TLS socket after AUTH TLS on an FTPS profile. */
    private var socket: Socket = Socket()
    private val secure = profile.protocol == Protocol.FTPS
    private val pin = CertificatePin(profile.fingerprint)

    /** The TLS settings, made when the first encrypted connection is opened (plain FTP never needs them). */
    private val factory: SSLSocketFactory by lazy {
        SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(pin), SecureRandom()) }.socketFactory
    }
    private lateinit var reader: BufferedReader
    private lateinit var writer: BufferedWriter

    /** The server knows MLSD / MLST (exact listings). */
    private var structured = false

    /** The download that is still open, if any. */
    private var activeRead: ReadStream? = null

    /** The conversation with the server got out of step (a cut-off transfer): this connection is not used again. */
    private var broken = false

    init {
        try {
            socket.connect(InetSocketAddress(profile.host, profile.port), CONNECT_TIMEOUT_MS)
            socket.soTimeout = READ_TIMEOUT_MS
            useControl(socket)
            expect(readReply(), 200..299, "The server did not welcome us")
            if (secure) secureControl()
            val user = profile.user.ifEmpty { "anonymous" }
            var r = command("USER " + noNewlines(user))
            if (r.code == 331 || r.code == 332) {
                r = command("PASS " + noNewlines(if (profile.user.isEmpty() && profile.password.isEmpty()) "anonymous@" else profile.password))
            }
            if (r.code !in 200..299) throw IOException("Login failed: " + r.text)
            command("TYPE I")
            command("OPTS UTF8 ON") // most servers speak UTF-8 already; the answer does not matter
            val feat = command("FEAT")
            // RFC 3659: a server that lists "MLST" also has MLSD. Many (vsftpd, ProFTPD, FileZilla) only say "MLST".
            structured = !forceList && feat.code in 200..299 &&
                feat.text.lines().any { it.trim().uppercase().let { l -> l.startsWith("MLST") || l.startsWith("MLSD") } }
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    // ───────────────────────────── the control connection ─────────────────────────────

    private fun noNewlines(s: String): String {
        if (s.contains('\r') || s.contains('\n')) throw IOException("A name must not contain a line break")
        return s
    }

    private fun target(path: String): String = noNewlines(RemotePaths.normalize(path))

    private fun readReply(): Reply {
        val first = reader.readLine() ?: throw IOException("The server closed the connection")
        if (first.length < 3 || !first.substring(0, 3).all { it.isDigit() }) throw IOException("Unexpected answer: $first")
        val code = first.substring(0, 3).toInt()
        val sb = StringBuilder(first.drop(4))
        if (first.length > 3 && first[3] == '-') { // several lines, until "<code> ..."
            while (true) {
                val line = reader.readLine() ?: throw IOException("The server closed the connection")
                sb.append('\n').append(line)
                if (line.length >= 4 && line.startsWith("$code ")) break
            }
        }
        return Reply(code, sb.toString())
    }

    private fun command(cmd: String): Reply {
        activeRead?.close() // one thing at a time
        if (broken) throw IOException("The connection was interrupted. Open the folder again.")
        writer.write(cmd)
        writer.write("\r\n")
        writer.flush()
        return readReply()
    }

    private fun expect(r: Reply, codes: IntRange, what: String): Reply {
        if (r.code !in codes) throw IOException("$what: ${r.text}")
        return r
    }

    /** Asks for a passive data port and connects to it (always to the server we already talk to, which is safe behind NAT). */
    private fun openData(): Socket {
        var port = -1
        val epsv = command("EPSV")
        if (epsv.code == 229) {
            val m = Regex("\\(\\|\\|\\|(\\d+)\\|\\)").find(epsv.text)
            if (m != null) port = m.groupValues[1].toInt()
        }
        if (port < 0) {
            val pasv = command("PASV")
            if (pasv.code != 227) throw IOException("No data connection: ${pasv.text}")
            val nums = Regex("(\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)").find(pasv.text)
                ?: throw IOException("Cannot read the data address: ${pasv.text}")
            port = nums.groupValues[5].toInt() * 256 + nums.groupValues[6].toInt()
        }
        val data = Socket()
        try {
            data.connect(InetSocketAddress(profile.host, port), CONNECT_TIMEOUT_MS)
            data.soTimeout = READ_TIMEOUT_MS
        } catch (e: Throwable) {
            data.close()
            throw e
        }
        if (!secure) return data
        try {
            return tls(data)
        } catch (e: Throwable) {
            data.close()
            throw e
        }
    }

    // ───────────────────────────── FileSource ─────────────────────────────

    private fun useControl(s: Socket) {
        reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
        writer = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8))
    }

    /** Explicit FTPS: the connection starts in clear text, AUTH TLS turns the control connection into TLS. */
    private fun secureControl() {
        expect(command("AUTH TLS"), 234..234, "The server does not offer encrypted FTP (AUTH TLS)")
        socket = tls(socket)
        useControl(socket)
        command("PBSZ 0") // required before PROT; TLS always uses 0
        expect(command("PROT P"), 200..299, "The server refused encrypted data connections")
        // Remember the certificate of a new server, and check the data connections against it from now on.
        pin.learned?.let {
            pin.pinned = it
            onNewCertificate(it)
        }
    }

    /**
     * Wraps a connected socket in TLS. The port is always the control port, so the data connections ask for the
     * same TLS session as the control one (servers such as vsftpd require that reuse).
     */
    private fun tls(plain: Socket): SSLSocket {
        val ssl = factory.createSocket(plain, profile.host, profile.port, true) as SSLSocket
        ssl.useClientMode = true
        ssl.soTimeout = READ_TIMEOUT_MS
        ssl.startHandshake()
        return ssl
    }

    override fun list(path: String): List<FileItem> {
        val dir = target(path)
        val data = openData()
        try {
            val r = command((if (structured) "MLSD " else "LIST ") + dir)
            if (r.code !in 100..199) throw IOException("Cannot open ${dir.substringAfterLast('/').ifEmpty { "/" }}: ${r.text}")
            val lines = data.getInputStream().bufferedReader(Charsets.UTF_8).readLines()
            data.close()
            expect(readReply(), 200..299, "The listing was cut off")
            val items = ArrayList<FileItem>()
            for (line in lines) {
                val item = (if (structured) FtpListing.parseMlsd(line) else FtpListing.parseList(line)) ?: continue
                if (item.name == "." || item.name == "..") continue
                items.add(item.copy(path = RemotePaths.childOf(dir, item.name)))
            }
            return items
        } finally {
            data.close()
        }
    }

    override fun stat(path: String): FileItem? {
        val t = target(path)
        if (t == "/") return FileItem("/", "/", true, 0L, 0L)
        val name = t.substringAfterLast('/')
        if (structured) {
            val r = command("MLST $t")
            if (r.code in 200..299) {
                // the facts come on the line that starts with a space
                val line = r.text.lines().firstOrNull { it.startsWith(" ") }?.trim() ?: return null
                val item = FtpListing.parseMlsd(line) ?: return null
                return item.copy(name = name, path = t)
            }
            if (r.code == 550 || r.code == 501) return null
            // any other answer: this server's MLST is not usable, ask for the folder's listing instead
        }
        return list(RemotePaths.parentOf(t)).firstOrNull { it.name == name }
    }

    override fun openRead(path: String): InputStream = openRead(path, 0L)

    override fun openRead(path: String, offset: Long): InputStream {
        val t = target(path)
        val data = openData()
        try {
            if (offset > 0) expect(command("REST $offset"), 300..399, "The server cannot continue a download")
            val r = command("RETR $t")
            if (r.code !in 100..199) throw IOException("Cannot download ${t.substringAfterLast('/')}: ${r.text}")
        } catch (e: Throwable) {
            data.close()
            throw e
        }
        return ReadStream(data).also { activeRead = it }
    }

    /** The bytes of a download. Closing it ends the transfer and reads the server's last answer (226 done / 426 stopped). */
    private inner class ReadStream(private val data: Socket) : FilterInputStream(data.getInputStream()) {
        private var closed = false

        override fun close() {
            if (closed) return
            closed = true
            if (activeRead === this) activeRead = null
            try {
                data.close()
            } catch (_: Exception) {
            }
            try {
                socket.soTimeout = 5_000
                readReply() // 226 when it was read to the end, 426 when it was stopped early
                while (reader.ready()) readReply() // some servers add a second answer
            } catch (_: Exception) {
                broken = true
            } finally {
                try {
                    socket.soTimeout = READ_TIMEOUT_MS
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun write(path: String, input: InputStream, size: Long) {
        val t = target(path)
        val data = openData()
        try {
            val r = command("STOR $t")
            if (r.code !in 100..199) throw IOException("Cannot upload ${t.substringAfterLast('/')}: ${r.text}")
            try {
                data.getOutputStream().use { out -> input.copyTo(out, Transfer.BUFFER) } // closing says "the file is complete"
            } catch (e: Throwable) {
                broken = true // cut off: the server will answer later and we are not listening
                throw e
            }
            expect(readReply(), 200..299, "The upload did not finish")
        } finally {
            data.close()
        }
    }

    override fun mkdir(path: String) {
        val t = target(path)
        if (t == "/" || stat(t) != null) return
        expect(command("MKD $t"), 200..299, "Cannot create the folder")
    }

    override fun delete(path: String, recursive: Boolean) {
        val t = target(path)
        if (t == "/") throw IOException("Cannot delete the top folder")
        val item = stat(t) ?: return
        if (item.isDir) {
            if (recursive) list(t).forEach { delete(it.path, true) } // FTP only removes empty folders by itself
            expect(command("RMD $t"), 200..299, "Cannot delete ${item.name}")
        } else {
            expect(command("DELE $t"), 200..299, "Cannot delete ${item.name}")
        }
    }

    override fun rename(from: String, to: String) {
        expect(command("RNFR " + target(from)), 300..399, "Cannot rename")
        expect(command("RNTO " + target(to)), 200..299, "Cannot rename")
    }

    override fun close() {
        try {
            if (socket.isConnected && !socket.isClosed && !broken) {
                activeRead?.close()
                writer.write("QUIT\r\n")
                writer.flush()
            }
        } catch (_: Exception) {
        }
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
    }
}
