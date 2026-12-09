// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.sync

import android.content.Context
import com.example.explorerpro.fs.remote.FileSource
import com.example.explorerpro.fs.remote.RemotePaths
import com.example.explorerpro.fs.remote.RemoteProfile
import com.example.explorerpro.fs.remote.RemoteSources
import com.example.explorerpro.fs.remote.Verify
import com.example.explorerpro.transfer.CountingInput
import com.example.explorerpro.transfer.Ctl
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val BUFFER = 64 * 1024
private const val DAY_MS = 86_400_000L

/**
 * Carries out a two-way sync. It looks at both sides, asks [SyncPlanner] what to do, does it, and then saves
 * what both sides look like. The next run compares against that saved state. Running again after a failure is
 * safe: every run plans from the saved state, and each step only brings the two sides closer together.
 */
object SyncRunner {

    /** The folder on this phone that keeps the older copy of each conflict. It is never synced. */
    const val CONFLICTS_DIR = ".sync-conflicts"

    /** Conflict copies older than this are removed at the end of a run. */
    const val CONFLICT_KEEP_DAYS = 30L

    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

    /** Works out what a run would do, without changing a single file. */
    fun preview(context: Context, pair: SyncPair, profile: RemoteProfile): List<SyncAction> {
        val localRoot = File(pair.localPath)
        if (!localRoot.isDirectory) throw FileNotFoundException("The phone folder ${pair.localPath} does not exist")
        val local = snapshotLocal(localRoot)
        val remote = RemoteSources.open(context, profile).use { snapshotRemote(it, pair.remoteDir) }
        return SyncPlanner.plan(local, remote, SyncStore.records(context, pair.id), pair.propagateDeletes, pair.conflictRule)
    }

    /** Runs the sync and returns a one-line summary. Progress goes through [ctl]. */
    fun run(context: Context, pair: SyncPair, profile: RemoteProfile, ctl: Ctl): String {
        val localRoot = File(pair.localPath)
        if (!localRoot.isDirectory) throw FileNotFoundException("The phone folder ${pair.localPath} does not exist")
        val remoteRoot = RemotePaths.normalize(pair.remoteDir)
        val backups = File(localRoot, "$CONFLICTS_DIR/${LocalDateTime.now().format(STAMP)}")

        return RemoteSources.open(context, profile).use { remote ->
            ensureFolder(remote, remoteRoot)
            val local = snapshotLocal(localRoot).toMutableMap()
            val remoteState = snapshotRemote(remote, remoteRoot).toMutableMap()
            val actions = SyncPlanner.plan(
                local, remoteState, SyncStore.records(context, pair.id), pair.propagateDeletes, pair.conflictRule
            )
            ctl.restart()
            ctl.setTotal(actions.sumOf { bytesOf(it, local, remoteState) })
            val worker = Worker(localRoot, remoteRoot, remote, backups, ctl, local, remoteState)
            for (action in actions) {
                ctl.checkStop()
                ctl.file(action.rel)
                worker.perform(action)
                ctl.fileDone()
            }
            SyncStore.saveRecords(context, pair.id, recordsAfter(local, remoteState))
            pruneConflicts(localRoot, CONFLICT_KEEP_DAYS)
            summary(actions)
        }
    }

    /** Removes the conflict copies kept longer than [days]. Returns how many were removed. */
    fun pruneConflicts(localRoot: File, days: Long, now: Long = System.currentTimeMillis()): Int {
        val cutoff = now - days * DAY_MS
        var removed = 0
        File(localRoot, CONFLICTS_DIR).listFiles()?.forEach { folder ->
            if (folder.isDirectory && folder.lastModified() < cutoff && folder.deleteRecursively()) removed++
        }
        return removed
    }

    /** Everything under [root], keyed by its path relative to [root]. The conflicts folder is left out. */
    fun snapshotLocal(root: File): Map<String, SyncEntry> {
        val out = HashMap<String, SyncEntry>()
        root.walkTopDown()
            .onEnter { it == root || it.name != CONFLICTS_DIR }
            .filter { it != root && it.name != CONFLICTS_DIR }
            .forEach { file -> out[file.relativeTo(root).invariantSeparatorsPath] = statLocal(file) }
        return out
    }

    /** Everything under [root] on the connection, keyed by its path relative to [root]. */
    fun snapshotRemote(source: FileSource, root: String): Map<String, SyncEntry> {
        val base = RemotePaths.normalize(root)
        val out = HashMap<String, SyncEntry>()
        val pending = ArrayDeque<String>()
        pending.add(base)
        while (pending.isNotEmpty()) {
            val folder = pending.removeFirst()
            for (item in source.list(folder)) {
                out[item.path.removePrefix(base).trimStart('/')] = SyncEntry(item.isDir, item.size, item.modified)
                if (item.isDir) pending.add(item.path)
            }
        }
        return out
    }

    private fun statLocal(file: File): SyncEntry =
        SyncEntry(file.isDirectory, if (file.isDirectory) 0L else file.length(), file.lastModified())

    private fun recordsAfter(local: Map<String, SyncEntry>, remote: Map<String, SyncEntry>): Map<String, SyncRecord> =
        (local.keys + remote.keys).distinct().associateWith { SyncRecord(local[it], remote[it]) }

    private fun bytesOf(action: SyncAction, local: Map<String, SyncEntry>, remote: Map<String, SyncEntry>): Long =
        when (action) {
            is SyncAction.Upload, is SyncAction.KeepLocal -> local[action.rel]?.size ?: 0L
            is SyncAction.Download, is SyncAction.KeepRemote -> remote[action.rel]?.size ?: 0L
            else -> 0L
        }

    private fun summary(actions: List<SyncAction>): String {
        if (actions.isEmpty()) return "Already in step"
        val sent = actions.count { it is SyncAction.Upload || it is SyncAction.KeepLocal }
        val received = actions.count { it is SyncAction.Download || it is SyncAction.KeepRemote }
        val deleted = actions.count { it is SyncAction.DeleteLocal || it is SyncAction.DeleteRemote }
        val skipped = actions.count { it is SyncAction.Skip }
        return "Sent $sent, received $received, deleted $deleted, skipped $skipped"
    }

    private fun ensureFolder(source: FileSource, path: String) {
        var current = ""
        for (part in path.trim('/').split('/').filter { it.isNotEmpty() }) {
            current += "/$part"
            source.mkdir(current)
        }
    }

    /** Applies one action to both sides and keeps the two in-memory views in step with what was done. */
    private class Worker(
        private val localRoot: File,
        private val remoteRoot: String,
        private val remote: FileSource,
        private val backups: File,
        private val ctl: Ctl,
        private val local: MutableMap<String, SyncEntry>,
        private val remoteState: MutableMap<String, SyncEntry>
    ) {
        fun perform(action: SyncAction) {
            when (action) {
                is SyncAction.Upload -> upload(action.rel)
                is SyncAction.Download -> download(action.rel)
                is SyncAction.KeepLocal -> {
                    keepRemoteCopy(action.rel)
                    upload(action.rel)
                }
                is SyncAction.KeepRemote -> {
                    moveLocalAside(action.rel)
                    download(action.rel)
                }
                is SyncAction.DeleteLocal -> deleteLocal(action.rel)
                is SyncAction.DeleteRemote -> deleteRemote(action.rel)
                is SyncAction.Skip -> Unit
            }
        }

        private fun remotePath(rel: String): String = RemotePaths.normalize("$remoteRoot/$rel")

        private fun upload(rel: String) {
            val entry = local[rel] ?: throw FileNotFoundException(rel)
            val path = remotePath(rel)
            if (entry.isDir) {
                ensureFolder(remote, path)
            } else {
                File(localRoot, rel).inputStream().use { input ->
                    remote.write(path, CountingInput(input, ctl), entry.size)
                }
                Verify.written(remote, path, entry.size)
            }
            // Store what the connection reports, not what we sent: its clock may differ from ours.
            remoteState[rel] = remote.stat(path)?.let { SyncEntry(it.isDir, it.size, it.modified) } ?: entry
        }

        private fun download(rel: String) {
            val entry = remoteState[rel] ?: throw FileNotFoundException(rel)
            val target = File(localRoot, rel)
            if (entry.isDir) {
                target.mkdirs()
            } else {
                target.parentFile?.mkdirs()
                remote.openRead(remotePath(rel)).use { input ->
                    FileOutputStream(target).use { out -> CountingInput(input, ctl).copyTo(out, BUFFER) }
                }
                // Give the copy the same time as the original, so the next run sees no change.
                if (entry.modified > 0) target.setLastModified(entry.modified)
            }
            local[rel] = SyncEntry(target.isDirectory, if (target.isDirectory) 0L else target.length(), target.lastModified())
        }

        /** Before the connection's newer-or-older copy is overwritten, a copy of it is kept on this phone. */
        private fun keepRemoteCopy(rel: String) {
            val entry = remoteState[rel] ?: return
            if (entry.isDir) return
            val target = File(backups, rel).apply { parentFile?.mkdirs() }
            remote.openRead(remotePath(rel)).use { input ->
                FileOutputStream(target).use { out -> input.copyTo(out, BUFFER) }
            }
        }

        /** Before this phone's copy is replaced, it moves into the conflicts folder. Nothing is thrown away. */
        private fun moveLocalAside(rel: String) {
            val source = File(localRoot, rel)
            val target = File(backups, rel).apply { parentFile?.mkdirs() }
            if (!source.renameTo(target)) {
                source.copyTo(target, overwrite = true)
                source.delete()
            }
            local.remove(rel)
        }

        private fun deleteLocal(rel: String) {
            File(localRoot, rel).deleteRecursively()
            local.keys.filter { it == rel || it.startsWith("$rel/") }.forEach { local.remove(it) }
        }

        private fun deleteRemote(rel: String) {
            remote.delete(remotePath(rel), recursive = true)
            remoteState.keys.filter { it == rel || it.startsWith("$rel/") }.forEach { remoteState.remove(it) }
        }
    }
}
