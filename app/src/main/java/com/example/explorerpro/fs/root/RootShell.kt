// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Runs commands as root through the phone's `su`. Each call starts its own `su` process, so nothing stays
 * running in the background. The superuser app asks for permission the first time.
 */
object RootShell {

    /** True when the phone grants root to this app. */
    fun available(): Boolean = runCatching { run("id -u").trim() == "0" }.getOrDefault(false)

    /** Runs [command] as root and returns its standard output. Throws IOException with the error text on failure. */
    fun run(command: String): String {
        val process = ProcessBuilder("su", "-c", command).start()
        val output = process.inputStream.use { it.readBytes() }
        val error = process.errorStream.use { it.readBytes() }
        val code = process.waitFor()
        if (code != 0) throw IOException(error.toString(Charsets.UTF_8).trim().ifEmpty { "Command failed (exit $code)" })
        return output.toString(Charsets.UTF_8)
    }
}

/** Streams for big reads and writes, which must not go through a String. */
internal object RootStreams {

    /** Reads what [command] writes to standard output. Closing the stream stops the process. */
    fun read(command: String): InputStream {
        val process = ProcessBuilder("su", "-c", command)
            .redirectError(ProcessBuilder.Redirect.to(java.io.File("/dev/null")))
            .start()
        return object : FilterInputStream(process.inputStream) {
            override fun close() {
                try {
                    super.close()
                } finally {
                    process.destroy()
                }
            }
        }
    }

    /** Feeds [input] to [command] on standard input, and fails when the command fails. */
    fun write(command: String, input: InputStream) {
        val process = ProcessBuilder("su", "-c", command)
            .redirectOutput(ProcessBuilder.Redirect.to(java.io.File("/dev/null")))
            .start()
        process.outputStream.use { out -> input.copyTo(out, 64 * 1024) }
        val error = process.errorStream.use { it.readBytes() }
        val code = process.waitFor()
        if (code != 0) throw IOException(error.toString(Charsets.UTF_8).trim().ifEmpty { "Writing failed (exit $code)" })
    }
}
