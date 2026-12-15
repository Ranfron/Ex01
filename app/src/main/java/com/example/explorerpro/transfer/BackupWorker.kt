// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.transfer

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.ListenableWorker.Result
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.explorerpro.R
import com.example.explorerpro.fs.remote.NetErrors
import com.example.explorerpro.fs.remote.ProfileStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs every backup that is due. WorkManager wakes it every few hours; it runs as a foreground
 * worker with a notification, so Android does not stop a long copy in the middle.
 */
class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext
        setForeground(foregroundInfo(app))
        val now = System.currentTimeMillis()
        val metered = app.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered ?: false

        for (plan in BackupStore.all(app)) {
            if (!plan.enabled || now - plan.lastRunMs < plan.intervalHours * HOUR_MS) continue
            if (plan.wifiOnly && metered) continue
            val profile = ProfileStore.all(app).firstOrNull { it.id == plan.profileId }
            val result = if (profile == null) {
                "Connection was removed"
            } else {
                runCatching {
                    withContext(Dispatchers.IO) {
                        Jobs.syncFolder(app, profile, File(plan.localPath), plan.remoteDir, Ctl())
                    }
                }.getOrElse { "Failed: ${NetErrors.english(it)}" }
            }
            BackupStore.recordRun(app, plan.id, System.currentTimeMillis(), result)
        }
        return Result.success()
    }

    private fun foregroundInfo(context: Context): ForegroundInfo {
        TransferNotifications.ensureChannel(context)
        val notification = NotificationCompat.Builder(context, TransferNotifications.CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_server)
            .setContentTitle(context.getString(R.string.bk_notif_title))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private companion object {
        const val NOTIFICATION_ID = 3002
        const val HOUR_MS = 3_600_000L
    }
}

/** Keeps exactly one periodic backup check scheduled while at least one backup is enabled. */
object BackupScheduler {

    private const val WORK_NAME = "explorerpro-backups"

    fun refresh(context: Context) {
        val work = WorkManager.getInstance(context)
        if (BackupStore.all(context).none { it.enabled }) {
            work.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<BackupWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        work.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
