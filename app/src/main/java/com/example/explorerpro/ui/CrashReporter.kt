package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Build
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
    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    /** Chains onto the existing handler, so the normal crash behaviour still happens. */
    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { save(app, thread, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun save(context: Context, thread: Thread, error: Throwable) {
        val folder = File(context.filesDir, FOLDER).apply { mkdirs() }
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val now = LocalDateTime.now()
        val text = buildString {
            appendLine("ExplorerPro crash report")
            appendLine("Time: $now")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(trace)
        }
        File(folder, "crash-${now.format(STAMP)}.txt").writeText(text)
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
