// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.explorerpro.R
import com.example.explorerpro.fs.ApkBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Installs the parts of a split-APK bundle through one PackageInstaller session, the way Play does. The phone shows its
 * own confirmation screen. The bytes are copied into the session here, so no installer has to re-read the file.
 */
object BundleInstaller {

    /** The "install unknown apps" permission is not granted for ExplorerPro. */
    class NeedsInstallPermission : IOException("REQUEST_INSTALL_PACKAGES not granted")

    /** The installer gave a definite answer (as opposed to the session failing before it was committed). */
    class InstallerStatus(val status: Int, message: String) : IOException(message)

    fun device(ctx: Context): ApkBundle.Device {
        val locales = ctx.resources.configuration.locales
        val tags = (0 until locales.size()).map { locales[it].toLanguageTag() }
        return ApkBundle.Device(Build.SUPPORTED_ABIS.toList(), ctx.resources.displayMetrics.densityDpi, tags)
    }

    fun canRequestInstalls(ctx: Context): Boolean = ctx.packageManager.canRequestPackageInstalls()

    fun permissionIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))

    /**
     * Installs [entries] of [bundle]. [onProgress] gets (bytes done, bytes total) from a background thread.
     * Returns when the app is installed, and throws with the installer's reason when it is not.
     */
    suspend fun install(
        ctx: Context,
        bundle: ApkBundle,
        entries: List<ApkBundle.Split>,
        onProgress: (Long, Long) -> Unit
    ) {
        require(entries.any { it.kind == ApkBundle.Kind.BASE }) { "The base APK is required" }
        if (!canRequestInstalls(ctx)) throw NeedsInstallPermission()
        val installer = ctx.packageManager.packageInstaller
        val total = entries.sumOf { it.size.coerceAtLeast(0L) }.coerceAtLeast(1L)
        val sessionId = withContext(Dispatchers.IO) {
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            bundle.packageName?.let { params.setAppPackageName(it) }
            params.setSize(total)
            params.setInstallReason(PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= 31) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            try {
                installer.openSession(id).use { session ->
                    var done = 0L
                    for ((index, part) in entries.withIndex()) {
                        bundle.open(part.entry).use { input ->
                            session.openWrite("${index}_" + safeName(part.name), 0L, if (part.size > 0) part.size else -1L).use { out ->
                                copy(input, out) { n ->
                                    done += n
                                    onProgress(done, total)
                                    session.setStagingProgress(done.toFloat() / total)
                                }
                                session.fsync(out)
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                runCatching { installer.abandonSession(id) }
                throw t
            }
            id
        }
        commit(ctx, installer, sessionId)
    }

    /** Commits the session and waits for the installer's answer, which comes as a broadcast. */
    private suspend fun commit(ctx: Context, installer: PackageInstaller, sessionId: Int) =
        suspendCancellableCoroutine<Unit> { cont ->
            val action = ctx.packageName + ".INSTALL_RESULT." + sessionId
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    when (status) {
                        PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                            // the phone wants the user to confirm: show its screen
                            @Suppress("DEPRECATION")
                            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                            if (confirm != null) {
                                try {
                                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                                } catch (e: Exception) {
                                    unregister(context, this)
                                    if (cont.isActive) cont.resumeWithException(e)
                                }
                            }
                        }
                        PackageInstaller.STATUS_SUCCESS -> {
                            unregister(context, this)
                            if (cont.isActive) cont.resume(Unit)
                        }
                        else -> {
                            unregister(context, this)
                            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                            val text = statusText(ctx, status) + (message?.let { " · $it" } ?: "")
                            if (cont.isActive) cont.resumeWithException(InstallerStatus(status, text))
                        }
                    }
                }
            }
            ContextCompat.registerReceiver(
                ctx.applicationContext, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED
            )
            cont.invokeOnCancellation {
                runCatching { ctx.applicationContext.unregisterReceiver(receiver) }
                runCatching { installer.abandonSession(sessionId) }
            }
            // The installer adds its answer to this intent, so it has to be mutable. The package makes it explicit.
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(ctx, sessionId, Intent(action).setPackage(ctx.packageName), flags)
            try {
                installer.openSession(sessionId).use { it.commit(pending.intentSender) }
            } catch (e: Exception) {
                runCatching { ctx.applicationContext.unregisterReceiver(receiver) }
                if (cont.isActive) cont.resumeWithException(e)
            }
        }

    private fun unregister(ctx: Context, receiver: BroadcastReceiver) {
        runCatching { ctx.applicationContext.unregisterReceiver(receiver) }
    }

    /** A plain-words reason for an installer status code. */
    fun statusText(ctx: Context, status: Int): String = ctx.getString(
        when (status) {
            PackageInstaller.STATUS_FAILURE_ABORTED -> R.string.bundle_status_cancelled
            PackageInstaller.STATUS_FAILURE_BLOCKED -> R.string.bundle_status_blocked
            PackageInstaller.STATUS_FAILURE_CONFLICT -> R.string.bundle_status_conflict
            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> R.string.bundle_status_incompatible
            PackageInstaller.STATUS_FAILURE_INVALID -> R.string.bundle_status_invalid
            PackageInstaller.STATUS_FAILURE_STORAGE -> R.string.bundle_status_storage
            else -> R.string.bundle_status_failed
        }
    )

    private fun copy(input: InputStream, out: OutputStream, onBytes: (Int) -> Unit) {
        val buffer = ByteArray(256 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            onBytes(n)
        }
    }

    private fun safeName(name: String): String = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
}
