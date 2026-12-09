// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.terminal

import java.io.File
import java.util.Timer
import java.util.TimerTask

/**
 * Runs one command with the shell that Android ships ("sh -c") in a folder, and passes each output line to a
 * callback as it arrives. A command that runs past its time limit is stopped. This is a line-based runner, not a
 * full terminal: there are no colours, no cursor keys, and no programs that expect a real keyboard.
 */
class TerminalRunner {

    @Volatile
    private var running: Process? = null

    @Volatile
    private var stopRequested = false

    /** Returns the exit code, or -1 when the command was stopped or ran out of time. */
    fun run(command: String, folder: File, timeoutSeconds: Long, onLine: (String) -> Unit): Int {
        stopRequested = false
        val process = ProcessBuilder("sh", "-c", command)
            .directory(folder)
            .redirectErrorStream(true)
            .start()
        running = process
        val timedOut = java.util.concurrent.atomic.AtomicBoolean(false)
        val watchdog = Timer(true)
        watchdog.schedule(object : TimerTask() {
            override fun run() {
                timedOut.set(true)
                process.destroyForcibly()
            }
        }, timeoutSeconds * 1000L)
        try {
            process.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach(onLine) }
            process.waitFor()
        } finally {
            watchdog.cancel()
            running = null
        }
        return if (timedOut.get() || stopRequested) -1 else process.exitValue()
    }

    fun stop() {
        stopRequested = true
        running?.destroyForcibly()
    }
}
