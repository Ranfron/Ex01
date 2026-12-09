// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.transfer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.explorerpro.R
import com.example.explorerpro.ui.TransfersActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Keeps the app alive, with a notification, while the transfer queue has work.
 * It stops itself as soon as nothing is queued or running.
 */
class TransferService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        TransferNotifications.ensureChannel(this)
        // Android requires startForeground() right after startForegroundService().
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification(TransferQueue.jobs.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        if (!watching) {
            watching = true
            scope.launch {
                TransferQueue.jobs.collect { jobs ->
                    if (jobs.none { it.active }) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        getSystemService(NotificationManager::class.java)
                            .notify(NOTIFICATION_ID, notification(jobs))
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(jobs: List<TransferJob>): Notification {
        val running = jobs.count { it.state == JobState.RUNNING }
        val waiting = jobs.count { it.state == JobState.QUEUED }
        val measured = jobs.filter { it.active && it.total > 0 }
        val total = measured.sumOf { it.total }
        val done = measured.sumOf { minOf(it.done, it.total) }
        val percent = if (total > 0) ((done * 100) / total).toInt() else 0
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, TransfersActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, TransferNotifications.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_server)
            .setContentTitle(getString(R.string.tr_notif_title))
            .setContentText(getString(R.string.tr_notif_text, running, waiting))
            .setProgress(100, percent, total <= 0)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 3001

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, TransferService::class.java))
        }
    }
}

/** The notification channel shared by transfers and backups. */
object TransferNotifications {

    const val CHANNEL = "transfers"

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.tr_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
    }
}
