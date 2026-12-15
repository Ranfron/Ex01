// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.transfer

import android.content.Context
import android.net.Uri
import com.example.explorerpro.fs.remote.FileItem
import com.example.explorerpro.fs.remote.NetErrors
import com.example.explorerpro.fs.remote.RemotePaths
import com.example.explorerpro.fs.remote.RemoteProfile
import com.example.explorerpro.share.Device
import com.example.explorerpro.share.ShareSender
import com.example.explorerpro.sync.SyncPair
import com.example.explorerpro.sync.SyncRunner
import com.example.explorerpro.sync.SyncStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * The one place that runs downloads, uploads and backups in the background.
 * Two jobs run at a time. A job that loses its connection is retried after a growing pause, and a
 * download continues from the bytes already on the phone. Pause, resume and cancel work on every job.
 * The job list is a StateFlow, so the screens and the notification always show the same state.
 * (The design follows FreeFile's TransferManager, which is MIT licensed. The code here is our own.)
 */
object TransferQueue {

    private val FINISHED = setOf(JobState.DONE, JobState.FAILED, JobState.CANCELLED)

    private val pool = Executors.newFixedThreadPool(2) { r -> Thread(r, "transfer").apply { isDaemon = true } }
    private val nextId = AtomicLong(1)

    /** Guarded by `synchronized(this)`. */
    private val handles = LinkedHashMap<Long, JobHandle>()
    private val _jobs = MutableStateFlow<List<TransferJob>>(emptyList())
    val jobs: StateFlow<List<TransferJob>> = _jobs.asStateFlow()

    fun download(context: Context, profile: RemoteProfile, item: FileItem, dir: File): Long {
        dir.mkdirs()
        val target = Jobs.freeTarget(dir, item.name)
        val partial = Jobs.PartFiles(target)
        partial.part.createNewFile() // reserves the name for this download
        return add(context, JobKind.DOWNLOAD, item.name, profile.name, onCancel = { partial.discard() }) { ctl ->
            Jobs.download(context.applicationContext, profile, item.path, target, partial, ctl)
        }
    }

    fun upload(context: Context, profile: RemoteProfile, uri: Uri, name: String, size: Long, remoteDir: String): Long {
        val chosen = AtomicReference<String?>(null)
        return add(context, JobKind.UPLOAD, name, "${profile.name} · ${RemotePaths.normalize(remoteDir)}") { ctl ->
            Jobs.upload(context.applicationContext, profile, uri, name, size, remoteDir, chosen, ctl)
        }
    }

    /** Runs one backup now. The result is saved in the plan, so the list shows when it last ran. */
    fun backup(context: Context, plan: BackupPlan, profile: RemoteProfile): Long {
        val app = context.applicationContext
        return add(app, JobKind.BACKUP, plan.name, "${profile.name} · ${plan.remoteDir}") { ctl ->
            val result = Jobs.syncFolder(app, profile, File(plan.localPath), plan.remoteDir, ctl)
            BackupStore.recordRun(app, plan.id, System.currentTimeMillis(), result)
            result
        }
    }

    /** Sends one file to a nearby phone. It is retried like any other job, and a wrong PIN stops at once. */
    fun share(context: Context, device: Device, pin: String, uri: Uri, name: String, size: Long): Long {
        val app = context.applicationContext
        return add(app, JobKind.SHARE, name, "→ ${device.name}") { ctl ->
            ShareSender.send(device, pin, name, size, {
                app.contentResolver.openInputStream(uri) ?: throw IOException("Cannot read $name")
            }, ctl)
        }
    }

    /** Runs a two-way sync as one job. A retry plans again from the saved state, so it is always safe. */
    fun sync(context: Context, pair: SyncPair, profile: RemoteProfile): Long {
        val app = context.applicationContext
        return add(app, JobKind.SYNC, pair.name, "${profile.name} · ${RemotePaths.normalize(pair.remoteDir)}") { ctl ->
            val result = SyncRunner.run(app, pair, profile, ctl)
            SyncStore.recordRun(app, pair.id, System.currentTimeMillis(), result)
            result
        }
    }

    fun pause(id: Long) {
        val h = find(id) ?: return
        if (h.state == JobState.RUNNING || h.state == JobState.QUEUED) h.ctl.stop = Stop.PAUSE
        publish()
    }

    fun resume(context: Context, id: Long) {
        val h = find(id) ?: return
        when (h.state) {
            JobState.PAUSED, JobState.FAILED -> {
                h.ctl.stop = null
                setState(h, JobState.QUEUED)
                pool.execute { execute(h) }
                TransferService.start(context.applicationContext)
            }
            JobState.QUEUED, JobState.RUNNING -> h.ctl.stop = null
            else -> Unit
        }
        publish()
    }

    fun cancel(id: Long) {
        val h = find(id) ?: return
        when (h.state) {
            JobState.QUEUED, JobState.RUNNING -> h.ctl.stop = Stop.CANCEL
            JobState.PAUSED, JobState.FAILED -> {
                h.onCancel()
                setState(h, JobState.CANCELLED)
            }
            else -> Unit
        }
        publish()
    }

    fun clearFinished() {
        synchronized(this) { handles.values.removeAll { it.state in FINISHED } }
        publish()
    }

    internal fun publish() {
        _jobs.value = synchronized(this) { handles.values.map { it.snapshot() } }
    }

    private fun find(id: Long): JobHandle? = synchronized(this) { handles[id] }

    private fun add(
        context: Context,
        kind: JobKind,
        title: String,
        detail: String,
        onCancel: () -> Unit = {},
        body: (Ctl) -> String
    ): Long {
        val handle = synchronized(this) {
            JobHandle(nextId.getAndIncrement(), kind, title, detail, body, onCancel).also { handles[it.id] = it }
        }
        publish()
        TransferService.start(context.applicationContext)
        pool.execute { execute(handle) }
        return handle.id
    }

    private fun execute(h: JobHandle) {
        // Paused or cancelled while it was still waiting its turn.
        h.ctl.stop?.let {
            stopped(h, it)
            return
        }
        var attempt = 0
        while (true) {
            attempt++
            setState(h, JobState.RUNNING)
            try {
                val message = h.body(h.ctl)
                finish(h, JobState.DONE, message)
                return
            } catch (e: Stopped) {
                stopped(h, e.stop)
                return
            } catch (e: Exception) {
                if (!RetryPolicy.shouldRetry(attempt, e)) {
                    finish(h, JobState.FAILED, errorText(e))
                    return
                }
                val delay = RetryPolicy.delayBeforeRetry(attempt)
                setState(h, JobState.QUEUED, "${errorText(e)} · retry in ${delay / 1000}s")
                waitBeforeRetry(h, delay)?.let {
                    stopped(h, it)
                    return
                }
            }
        }
    }

    /** Waits before a retry but keeps answering pause and cancel. Returns the request, if any. */
    private fun waitBeforeRetry(h: JobHandle, ms: Long): Stop? {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            h.ctl.stop?.let { return it }
            Thread.sleep(200)
        }
        return h.ctl.stop
    }

    private fun stopped(h: JobHandle, stop: Stop) {
        h.ctl.stop = null
        if (stop == Stop.PAUSE) {
            setState(h, JobState.PAUSED)
        } else {
            h.onCancel()
            setState(h, JobState.CANCELLED)
        }
    }

    private fun finish(h: JobHandle, state: JobState, message: String) {
        h.ctl.stop = null
        setState(h, state, message)
    }

    private fun setState(h: JobHandle, state: JobState, message: String = "") {
        h.state = state
        h.message = message
        publish()
    }

    private fun errorText(e: Exception): String = NetErrors.english(e)
}

/** One job inside the queue. Its progress lives in [ctl]; the screens only see [snapshot]s. */
private class JobHandle(
    val id: Long,
    val kind: JobKind,
    val title: String,
    val detail: String,
    val body: (Ctl) -> String,
    val onCancel: () -> Unit
) {
    val ctl = Ctl { TransferQueue.publish() }

    @Volatile
    var state = JobState.QUEUED

    @Volatile
    var message = ""

    fun snapshot() = TransferJob(
        id, kind, title, detail, state, ctl.done, ctl.total, ctl.files, ctl.current, message
    )
}
