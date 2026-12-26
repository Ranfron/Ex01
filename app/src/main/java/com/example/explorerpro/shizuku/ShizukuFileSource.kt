// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.shizuku

import android.content.Context
import android.os.Binder
import android.os.ParcelFileDescriptor
import com.example.explorerpro.fs.remote.FileItem
import com.example.explorerpro.fs.remote.FileSource
import com.example.explorerpro.fs.root.RootFileSource
import com.example.explorerpro.fs.root.ShizukuLauncher
import kotlinx.coroutines.runBlocking
import rikka.shizuku.Shizuku
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The phone's files through Shizuku's own service: listing, reading, writing and making folders go straight to the file
 * system, so no shell command has to be quoted. Deleting and renaming still use the shell launcher, which the service
 * does not offer. When Shizuku cannot be reached, the shell launcher answers everything, as it did before this service.
 * Calls block, so run them off the main thread.
 */
class ShizukuFileSource(private val context: Context, private val writable: Boolean) : FileSource {

    private val shell = RootFileSource(writable = writable, launcher = ShizukuLauncher)
    private val client = Binder() // identifies this app to the service, which drops a write when the app dies
    private val lock = Any()
    private var session: ShizukuConnection? = null

    /** The connection, opened on first use. Null when Shizuku is not ready. */
    private fun open(): ShizukuConnection? = synchronized(lock) {
        session ?: runCatching { runBlocking { ShizukuConnection.connect(context.applicationContext) } }
            .getOrNull()
            ?.also { session = it }
    }

    private fun drop(connection: ShizukuConnection) {
        synchronized(lock) { if (session === connection) session = null }
        runCatching { connection.close() }
    }

    /** Runs [action] on the service, or [fallback] on the shell when the service cannot be reached. */
    private fun <T> service(fallback: () -> T, action: (ShizukuConnection) -> T): T {
        val connection = open() ?: return fallback()
        try {
            return action(connection)
        } catch (error: IOException) {
            if (!Shizuku.pingBinder()) drop(connection)
            throw error
        }
    }

    override fun list(path: String): List<FileItem> = service({ shell.list(path) }) { c ->
        val bytes = readAll(c, c.files { it.list(path) }, LIST_LIMIT)
        ShizukuListing.parse(bytes).map { (p, st) -> item(p, st) }
    }

    override fun stat(path: String): FileItem? = service({ shell.stat(path) }) { c ->
        if (!c.files { it.exists(path) }) {
            null
        } else {
            ShizukuListing.parse(c.files { it.stat(path) }).firstOrNull()?.let { (p, st) -> item(p, st) }
        }
    }

    override fun openRead(path: String): InputStream = service({ shell.openRead(path) }) { c ->
        ReadStream(c, c.files { it.openRead(path) })
    }

    override fun write(path: String, input: InputStream, size: Long) {
        if (!writable) throw IOException("This folder is read-only")
        service({ shell.write(path, input, size) }) { c ->
            val out = WriteStream(c, c.files { it.openWrite(path, "", client) })
            try {
                input.copyTo(out)
                out.close()
            } catch (error: Throwable) {
                out.discard()
                throw error
            }
        }
    }

    override fun mkdir(path: String) {
        service({ shell.mkdir(path) }) { c ->
            if (!c.files { it.exists(path) }) c.files { it.mkdir(path) }
            Unit
        }
    }

    override fun delete(path: String, recursive: Boolean) = shell.delete(path, recursive)

    override fun rename(from: String, to: String) = shell.rename(from, to)

    override fun close() {
        synchronized(lock) {
            session?.close()
            session = null
        }
        shell.close()
    }

    private fun item(path: String, st: ShizukuListing.Stat) = FileItem(
        name = path.substringAfterLast('/'),
        path = path,
        isDir = st.isDirectory,
        size = if (st.isDirectory) 0L else st.size,
        modified = st.mtimeSeconds * 1000L,
    )

    /** Reads a listing to its end, then asks the service how many bytes it sent, so a broken answer is never taken whole. */
    private fun readAll(connection: ShizukuConnection, read: IShizukuRead, limit: Int): ByteArray {
        val input = ParcelFileDescriptor.AutoCloseInputStream(connection.remote { read.output() })
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                if (out.size() + count > limit) {
                    runCatching { read.abort() }
                    throw IOException("The folder is too big to list here")
                }
                out.write(buffer, 0, count)
            }
            if (connection.remote { read.finish() } != out.size().toLong()) throw IOException("Shizuku read ended early")
            return out.toByteArray()
        }
    }

    private companion object {
        const val LIST_LIMIT = 8 * 1024 * 1024
    }
}

/** Parses the service's answers: each entry is its path, a zero byte, "mode size mtime uid:gid" and a newline. */
internal object ShizukuListing {

    class Stat(val mode: Int, val size: Long, val mtimeSeconds: Long) {
        val isDirectory: Boolean get() = (mode and 0xF000) == 0x4000
    }

    fun parse(bytes: ByteArray): List<Pair<String, Stat>> {
        val out = ArrayList<Pair<String, Stat>>()
        var start = 0
        while (start < bytes.size) {
            var zero = start
            while (zero < bytes.size && bytes[zero] != 0.toByte()) zero++
            if (zero >= bytes.size) break
            val path = String(bytes, start, zero - start, Charsets.UTF_8)
            var end = zero + 1
            while (end < bytes.size && bytes[end] != '\n'.code.toByte()) end++
            val fields = String(bytes, zero + 1, end - zero - 1, Charsets.UTF_8).trim().split(' ')
            if (fields.size < 3) throw IOException("Unexpected answer from Shizuku")
            out.add(path to Stat(fields[0].toInt(16), fields[1].toLong(), fields[2].toLong()))
            start = end + 1
        }
        return out
    }
}

/** Bytes of a file as the service sends them; the count is checked when the stream reaches its end. */
private class ReadStream(private val connection: ShizukuConnection, private val source: IShizukuRead) : InputStream() {
    private val input = ParcelFileDescriptor.AutoCloseInputStream(connection.remote { source.output() })
    private var count = 0L
    private var finished = false

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        val n = input.read(bytes, offset, length)
        if (n < 0) finish() else count += n
        return n
    }

    override fun available(): Int = input.available()

    override fun close() {
        runCatching { input.close() }
        if (!finished) {
            finished = true
            runCatching { source.abort() }
        }
    }

    private fun finish() {
        if (finished) return
        finished = true
        if (connection.remote { source.finish() } != count) throw IOException("Shizuku read ended early")
    }
}

/** Bytes go to a staged copy; closing commits it, [discard] throws it away. The target changes only on commit. */
private class WriteStream(private val connection: ShizukuConnection, private val target: IShizukuWrite) : OutputStream() {
    private val output = try {
        ParcelFileDescriptor.AutoCloseOutputStream(connection.remote { target.input() })
    } catch (error: Throwable) {
        runCatching { target.abort() }
        throw error
    }
    private var closed = false

    override fun write(b: Int) = output.write(b)

    override fun write(bytes: ByteArray, offset: Int, length: Int) = output.write(bytes, offset, length)

    override fun close() {
        if (closed) return
        closed = true
        try {
            output.close()
            connection.files { target.commit() }
        } catch (error: Throwable) {
            abort()
            throw error
        }
    }

    fun discard() {
        if (closed) return
        closed = true
        abort()
    }

    private fun abort() {
        runCatching { output.close() }
        runCatching { target.abort() }
    }
}
