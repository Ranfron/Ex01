// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.appcompat.app.AppCompatActivity
import com.example.explorerpro.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Keeps a report when the app crashes, so the next start can offer to share it. Nothing is sent anywhere by
 * itself: the person decides, and the report can be read before it is shared.
 */
object CrashReporter {

    private const val FOLDER = "crash"
    private const val MAX_SCREEN_CHARS = 40_000 // what fits safely through an Intent
    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    private var lastScreenAt = 0L

    /** True in the extra process (":crash") that only shows the crash screen. The app must not start up normally there. */
    fun isCrashProcess(): Boolean = try {
        File("/proc/self/cmdline").readText().substringBefore('\u0000').endsWith(":crash")
    } catch (_: Exception) {
        false
    }

    /**
     * Chains onto the existing handler, so the normal crash behaviour still happens. A crash is saved to a file
     * (the next start offers it) and also shown at once on the crash screen. Install it as early as possible:
     * the earlier it is in place, the more kinds of failure it can report.
     */
    fun install(context: Context) {
        val app = context.applicationContext ?: context
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val report = runCatching { buildReport(app, thread, error, null) }.getOrNull()
            if (report != null) {
                runCatching { write(app, report) }
                runCatching { showScreen(app, report) }
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** Keeps the report of a problem that was caught and survived (the app went on), so it can still be shared. */
    fun keep(context: Context, what: String, error: Throwable) {
        runCatching { write(context, buildReport(context, Thread.currentThread(), error, "Caught while starting: $what")) }
    }

    private fun buildReport(context: Context, thread: Thread, error: Throwable, note: String?): String {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).let {
                // longVersionCode exists from Android 9; older phones have the plain number
                @Suppress("DEPRECATION")
                val code = if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()
                "${it.versionName} ($code)"
            }
        }.getOrDefault("?")
        return buildString {
            appendLine("ExplorerPro crash report")
            if (note != null) appendLine(note)
            appendLine("Version: $version")
            appendLine("Time: ${LocalDateTime.now()}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(trace)
        }
    }

    private fun write(context: Context, text: String) {
        val folder = File(context.filesDir, FOLDER).apply { mkdirs() }
        File(folder, "crash-${LocalDateTime.now().format(STAMP)}.txt").writeText(text)
    }

    /** Opens the crash screen (its own process). Not twice within a few seconds, so it can never turn into a loop. */
    private fun showScreen(context: Context, report: String) {
        val now = SystemClock.elapsedRealtime()
        if (lastScreenAt != 0L && now - lastScreenAt < 5_000L) return
        lastScreenAt = now
        context.startActivity(
            Intent(context, CrashActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(CrashActivity.EXTRA_TEXT, report.take(MAX_SCREEN_CHARS))
        )
    }

    /** Reports from earlier crashes that are still waiting, newest first. */
    fun pending(context: Context): List<File> =
        File(context.filesDir, FOLDER).listFiles()?.filter { it.isFile }?.sortedByDescending { it.name } ?: emptyList()

    /** Offers the waiting reports once, on start. */
    fun offerReport(activity: AppCompatActivity) {
        val reports = pending(activity)
        if (reports.isEmpty()) return
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.crash_title)
            .setMessage(R.string.crash_message)
            .setPositiveButton(R.string.crash_share) { _, _ ->
                val text = reports.joinToString("\n\n----\n\n") { it.readText() }
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                activity.startActivity(Intent.createChooser(send, activity.getString(R.string.crash_chooser)))
                File(activity.filesDir, FOLDER).deleteRecursively()
            }
            .setNegativeButton(R.string.crash_dismiss) { _, _ -> File(activity.filesDir, FOLDER).deleteRecursively() }
            .setCancelable(false)
            .show()
    }
}
