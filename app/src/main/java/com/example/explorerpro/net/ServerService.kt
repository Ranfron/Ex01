// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.explorerpro.R
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.ui.ServerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * Keeps the Wi-Fi file server alive (also with the screen off or the app in the background) and shows
 * a notification with a Stop button. Same foreground-service setup as the original WifiP2P sample.
 */
class ServerService : Service() {

    private var scope: CoroutineScope? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var starting = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        startInForeground(buildNotification(ServerHub.state.value))
        acquireLocks()
        val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = serviceScope
        serviceScope.launch {
            ServerHub.state.collect { state ->
                if (state.error != null) {
                    stopSelf() // the server could not start: the screen shows why
                } else {
                    try {
                        getSystemService(NotificationManager::class.java)
                            ?.notify(NOTIFICATION_ID, buildNotification(state))
                    } catch (_: Exception) {
                        // a notification problem must never take the server down
                    }
                }
                delay(400) // at most ~2 notification updates per second
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        // Every startForegroundService() call must be answered with startForeground().
        startInForeground(buildNotification(ServerHub.state.value))
        if (!ServerHub.state.value.running && !starting) {
            starting = true
            val path = intent?.getStringExtra(EXTRA_ROOT)
            val upload = intent?.getBooleanExtra(EXTRA_UPLOAD, true) ?: true
            val withFtp = intent?.getBooleanExtra(EXTRA_FTP, false) ?: false
            val withSftp = intent?.getBooleanExtra(EXTRA_SFTP, false) ?: false
            // kept between runs, so a computer recognises the phone again
            val sftpKey = if (withSftp) File(filesDir, "sftp_host.key") else null
            val chosen = File(path ?: Volumes.primaryRoot().path)
            val root = if (chosen.isDirectory && chosen.path != "/") chosen else Volumes.primaryRoot()
            Thread {
                try {
                    ServerHub.start(root, upload, withFtp, sftpKey, if (withFtp) FtpTls.context(filesDir) else null)
                } finally {
                    starting = false
                }
            }.start()
        }
        return START_NOT_STICKY
    }

    /** Android 15+ limits data-sync foreground services to ~6 hours. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        scope?.cancel()
        scope = null
        // closing the sockets happens off the main thread (StrictMode treats network work there as an error)
        Thread { ServerHub.stop() }.start()
        releaseLocks()
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------------

    private fun startInForeground(notification: Notification) {
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } catch (_: Exception) {
            // e.g. started from the background on Android 12+
            stopSelf()
        }
    }

    private fun buildNotification(state: ServerState): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, ServerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, ServerService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = if (state.running) {
            getString(R.string.server_notification_text, state.urls.firstOrNull() ?: "", state.clients)
        } else {
            getString(R.string.server_status_starting)
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_server)
            .setContentTitle(getString(R.string.server_notification_title))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.server_notification_stop), stop)
            .build()
    }

    @android.annotation.SuppressLint("WakelockTimeout")
    private fun acquireLocks() {
        try {
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ExplorerPro:server").apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
        } catch (_: Exception) {
            // the server still works, only the screen-off speed may suffer
        }
        try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val mode = if (Build.VERSION.SDK_INT >= 29) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wifi.createWifiLock(mode, "ExplorerPro:server").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            // see above
        }
    }

    private fun releaseLocks() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: Exception) {
            // nothing to release
        }
        try {
            wifiLock?.takeIf { it.isHeld }?.release()
        } catch (_: Exception) {
            // nothing to release
        }
        wakeLock = null
        wifiLock = null
    }

    companion object {
        const val ACTION_STOP = "com.example.explorerpro.action.STOP_SERVER"
        const val EXTRA_ROOT = "root"
        const val EXTRA_UPLOAD = "upload"
        const val EXTRA_FTP = "ftp"
        const val EXTRA_SFTP = "sftp"
        private const val CHANNEL_ID = "wifi_server"
        private const val NOTIFICATION_ID = 2001
        private const val WAKE_LOCK_TIMEOUT_MS = 6 * 60 * 60 * 1000L

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.server_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                )
                channel.description = context.getString(R.string.server_channel_desc)
                channel.setShowBadge(false)
                manager.createNotificationChannel(channel)
            }
        }
    }
}
