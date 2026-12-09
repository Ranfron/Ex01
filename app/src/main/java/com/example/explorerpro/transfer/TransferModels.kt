// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.transfer

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

enum class JobKind { DOWNLOAD, UPLOAD, BACKUP, SHARE, SYNC }

enum class JobState { QUEUED, RUNNING, PAUSED, DONE, FAILED, CANCELLED }

/** What a job is asked to do when it is stopped. */
enum class Stop { PAUSE, CANCEL }

/** A snapshot of one job, for the screens and the notification. */
data class TransferJob(
    val id: Long,
    val kind: JobKind,
    val title: String,
    val detail: String,
    val state: JobState,
    val done: Long,
    val total: Long,
    val files: Int,
    val current: String,
    val message: String
) {
    val active: Boolean get() = state == JobState.QUEUED || state == JobState.RUNNING

    /** 0..1, or null while the total size is not known. */
    val fraction: Float? get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null
}

/** A failure that retrying will not fix (for example a wrong PIN). The job stops at once. */
class FatalJobError(message: String) : Exception(message)

/** Thrown inside a job when it is asked to pause or cancel. It is never shown as an error. */
class Stopped(val stop: Stop) : IOException(if (stop == Stop.PAUSE) "Paused" else "Cancelled")

/**
 * What a running job uses to report progress and to notice a pause or cancel.
 * Work calls [checkStop] before each chunk; the screen reads the counters.
 */
class Ctl(private val report: () -> Unit = {}) {
    @Volatile
    var stop: Stop? = null

    @Volatile
    var done = 0L
        private set

    @Volatile
    var total = -1L
        private set

    @Volatile
    var files = 0
        private set

    @Volatile
    var current = ""
        private set

    private var lastReport = 0L

    fun checkStop() {
        stop?.let { throw Stopped(it) }
    }

    fun addBytes(n: Long) {
        done += n
        val now = System.currentTimeMillis()
        if (now - lastReport >= 250) {
            lastReport = now
            report()
        }
    }

    fun setDone(bytes: Long) {
        done = bytes
        report()
    }

    fun setTotal(bytes: Long) {
        total = bytes
        report()
    }

    fun file(name: String) {
        current = name
        report()
    }

    fun fileDone() {
        files++
        report()
    }

    /** Starts the counters again. A retry begins from zero. */
    fun restart() {
        done = 0L
        files = 0
        report()
    }
}

/** Counts the bytes read through it and stops the read when the job is paused or cancelled. */
class CountingInput(input: InputStream, private val ctl: Ctl) : FilterInputStream(input) {
    override fun read(): Int {
        ctl.checkStop()
        val c = super.read()
        if (c >= 0) ctl.addBytes(1)
        return c
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        ctl.checkStop()
        val n = super.read(b, off, len)
        if (n > 0) ctl.addBytes(n.toLong())
        return n
    }
}
