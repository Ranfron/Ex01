// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.io.FileNotFoundException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/** Copies files and whole folders between any two [FileSource]s, with progress and cancel. */
object Transfer {

    const val BUFFER = 64 * 1024

    class Cancelled : IOException("Cancelled")

    /**
     * Reports the file being copied and counts the bytes so far.
     * Once [cancelled] is set, the next read throws [Cancelled] and the copy stops.
     */
    class Progress(private val onFile: (String) -> Unit) {
        @Volatile
        var cancelled = false

        @Volatile
        var bytes = 0L
            private set

        fun file(name: String) = onFile(name)

        fun add(n: Long) {
            bytes += n
            if (cancelled) throw Cancelled()
        }
    }

    fun copy(src: FileSource, from: String, dst: FileSource, to: String, progress: Progress) {
        val item = src.stat(from) ?: throw FileNotFoundException(from)
        if (item.isDir) {
            dst.mkdir(to)
            for (child in src.list(from)) {
                copy(src, child.path, dst, RemotePaths.childOf(to, child.name), progress)
            }
        } else {
            progress.file(item.name)
            src.openRead(from).use { raw ->
                dst.write(to, counting(raw, progress), item.size)
            }
        }
    }

    /** Wraps a stream so every byte read is counted (and a cancel is noticed). */
    fun counting(input: InputStream, progress: Progress): InputStream = object : FilterInputStream(input) {
        override fun read(): Int {
            val c = super.read()
            if (c >= 0) progress.add(1)
            return c
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) progress.add(n.toLong())
            return n
        }
    }
}
