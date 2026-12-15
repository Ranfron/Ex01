// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID

/** Reads the output of one command that ran in a [RootSession]. Pure, so it can be unit tested. */
object SessionFrames {

    /** The line that ends a command's output. It carries a random nonce, so no file name can fake it. */
    fun endMarker(nonce: String): String = "__EP_${nonce}__"

    /** The output before the end marker and the exit code. Null while the marker has not arrived. */
    fun parse(lines: List<String>, nonce: String): Pair<String, Int>? {
        val marker = endMarker(nonce)
        val index = lines.indexOfFirst { it.startsWith(marker) }
        if (index < 0) return null
        val code = lines[index].substring(marker.length).trim().toIntOrNull() ?: return null
        // The shell prints a newline before the marker, so an empty last line is not real output.
        var body = lines.subList(0, index)
        if (body.isNotEmpty() && body.last().isEmpty()) body = body.dropLast(1)
        return body.joinToString("\n") to code
    }
}

/**
 * One `su` shell that stays open for many commands, instead of starting a new process each time.
 * Each command is written to the shell's input and ends with a marker line that carries its exit code, so the
 * output of one command is never mixed into the next. Only one command runs at a time (calls are synchronized).
 * When the shell itself dies, [alive] becomes false and the owner opens a new session.
 */
class RootSession private constructor(private val process: Process) : Closeable {

    /** The result of one command: what it printed, and how it ended. */
    data class Outcome(val output: String, val exitCode: Int)

    private val writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8))
    private val reader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8))

    @Volatile
    var alive = true
        private set

    /**
     * Runs [command] and returns what it printed and its exit code. A failing command is NOT an exception here;
     * only a shell that has died throws, because that is a different problem with a different fix.
     */
    @Synchronized
    fun run(command: String): Outcome {
        if (!alive) throw IOException("The root shell is closed")
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val marker = SessionFrames.endMarker(nonce)
        try {
            // </dev/null: a command must never read the shell's own input. 2>&1: errors come back in the output.
            writer.write("{ $command ; } </dev/null 2>&1; printf '\\n${marker}%d\\n' \$?\n")
            writer.flush()
            val lines = ArrayList<String>()
            while (true) {
                val line = reader.readLine() ?: throw IOException("The root shell stopped")
                lines += line
                if (line.startsWith(marker)) break
            }
            val (output, code) = SessionFrames.parse(lines, nonce)
                ?: throw IOException("The root shell answered in an unexpected way")
            return Outcome(output, code)
        } catch (e: IOException) {
            alive = false
            throw e
        }
    }

    override fun close() {
        alive = false
        runCatching {
            writer.write("exit\n")
            writer.flush()
        }
        process.destroy()
    }

    companion object {
        /** Starts a shell with [launcher] (`su` by default) and checks that it runs with the rights the launcher stands for. Null when not. */
        fun open(launcher: ShellLauncher = SuLauncher): RootSession? = runCatching {
            val process = launcher.startShell()
            val session = RootSession(process)
            val uid = session.run("id -u").output.trim().toIntOrNull()
            if (uid != null && launcher.acceptsUid(uid)) {
                session
            } else {
                session.close()
                null
            }
        }.getOrNull()
    }
}
