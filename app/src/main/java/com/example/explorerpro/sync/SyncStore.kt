// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.sync

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A two-way sync setup: a phone folder kept in step with a folder on a saved connection. */
data class SyncPair(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val localPath: String,
    val profileId: String,
    val remoteDir: String,
    val propagateDeletes: Boolean,
    val conflictRule: ConflictRule,
    val lastRunMs: Long = 0L,
    val lastResult: String = ""
)

/**
 * Saves the sync setups, and for each one what both sides looked like after its last run. Everything lives in
 * the app's private storage. Files are written under a temporary name first, so a crash cannot leave half of one.
 */
object SyncStore {

    private const val PAIRS_FILE = "pairs.json"

    private fun folder(context: Context): File = File(context.filesDir, "sync").apply { mkdirs() }

    private fun recordsFile(context: Context, pairId: String): File = File(folder(context), "$pairId.records.json")

    fun pairs(context: Context): List<SyncPair> {
        val text = read(File(folder(context), PAIRS_FILE)) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).map { pairFromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun savePair(context: Context, pair: SyncPair) {
        val list = pairs(context).toMutableList()
        val index = list.indexOfFirst { it.id == pair.id }
        if (index >= 0) list[index] = pair else list.add(pair)
        writePairs(context, list)
    }

    fun deletePair(context: Context, id: String) {
        writePairs(context, pairs(context).filterNot { it.id == id })
        recordsFile(context, id).delete()
    }

    fun recordRun(context: Context, id: String, time: Long, result: String) {
        val list = pairs(context).toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) list[index] = list[index].copy(lastRunMs = time, lastResult = result)
        writePairs(context, list)
    }

    /** The state after the last run, keyed by path inside the synced folder. Empty before the first run. */
    fun records(context: Context, pairId: String): Map<String, SyncRecord> {
        val text = read(recordsFile(context, pairId)) ?: return emptyMap()
        return runCatching {
            val json = JSONObject(text)
            val out = HashMap<String, SyncRecord>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = json.getJSONObject(key)
                out[key] = SyncRecord(entry(item.optJSONObject("l")), entry(item.optJSONObject("r")))
            }
            out
        }.getOrDefault(emptyMap())
    }

    fun saveRecords(context: Context, pairId: String, records: Map<String, SyncRecord>) {
        val json = JSONObject()
        for ((rel, record) in records) {
            val item = JSONObject()
            record.local?.let { item.put("l", it.toJson()) }
            record.remote?.let { item.put("r", it.toJson()) }
            json.put(rel, item)
        }
        write(recordsFile(context, pairId), json.toString())
    }

    private fun writePairs(context: Context, list: List<SyncPair>) {
        val arr = JSONArray()
        list.forEach { arr.put(pairToJson(it)) }
        write(File(folder(context), PAIRS_FILE), arr.toString())
    }

    private fun SyncEntry.toJson(): JSONObject = JSONObject().put("d", isDir).put("s", size).put("m", modified)

    private fun entry(o: JSONObject?): SyncEntry? =
        o?.let { SyncEntry(it.optBoolean("d"), it.optLong("s"), it.optLong("m")) }

    private fun pairToJson(p: SyncPair): JSONObject = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("local", p.localPath)
        .put("profile", p.profileId)
        .put("remote", p.remoteDir)
        .put("propagate", p.propagateDeletes)
        .put("rule", p.conflictRule.name)
        .put("lastRun", p.lastRunMs)
        .put("lastResult", p.lastResult)

    private fun pairFromJson(o: JSONObject): SyncPair = SyncPair(
        id = o.getString("id"),
        name = o.getString("name"),
        localPath = o.getString("local"),
        profileId = o.getString("profile"),
        remoteDir = o.getString("remote"),
        propagateDeletes = o.optBoolean("propagate", false),
        conflictRule = runCatching { ConflictRule.valueOf(o.optString("rule")) }.getOrDefault(ConflictRule.NEWER_WINS),
        lastRunMs = o.optLong("lastRun", 0L),
        lastResult = o.optString("lastResult")
    )

    private fun read(file: File): String? = if (file.exists()) file.readText(Charsets.UTF_8) else null

    private fun write(file: File, text: String) {
        val temp = File(file.path + ".tmp")
        temp.writeText(text, Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            file.delete()
            temp.renameTo(file)
        }
    }
}
