// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.transfer

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A scheduled backup: a phone folder copied to a folder on a saved connection. Nothing is ever deleted. */
data class BackupPlan(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val localPath: String,
    val profileId: String,
    val remoteDir: String,
    /** 24 for daily, 168 for weekly. */
    val intervalHours: Int,
    val wifiOnly: Boolean,
    val enabled: Boolean = true,
    val lastRunMs: Long = 0L,
    val lastResult: String = ""
)

object BackupStore {

    private const val PREFS = "backup_plans"
    private const val KEY = "plans"

    fun all(context: Context): List<BackupPlan> {
        val text = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, plan: BackupPlan) = update(context) { list ->
        val i = list.indexOfFirst { it.id == plan.id }
        if (i >= 0) list.set(i, plan) else list.add(plan)
    }

    fun delete(context: Context, id: String) = update(context) { list ->
        list.removeAll { it.id == id }
    }

    fun recordRun(context: Context, id: String, time: Long, result: String) = update(context) { list ->
        val i = list.indexOfFirst { it.id == id }
        if (i >= 0) list.set(i, list[i].copy(lastRunMs = time, lastResult = result))
    }

    private fun update(context: Context, change: (MutableList<BackupPlan>) -> Unit) {
        val list = all(context).toMutableList()
        change(list)
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun toJson(p: BackupPlan): JSONObject = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("local", p.localPath)
        .put("profile", p.profileId)
        .put("remote", p.remoteDir)
        .put("interval", p.intervalHours)
        .put("wifi", p.wifiOnly)
        .put("enabled", p.enabled)
        .put("lastRun", p.lastRunMs)
        .put("lastResult", p.lastResult)

    private fun fromJson(o: JSONObject) = BackupPlan(
        id = o.getString("id"),
        name = o.getString("name"),
        localPath = o.getString("local"),
        profileId = o.getString("profile"),
        remoteDir = o.getString("remote"),
        intervalHours = o.optInt("interval", 24),
        wifiOnly = o.optBoolean("wifi", true),
        enabled = o.optBoolean("enabled", true),
        lastRunMs = o.optLong("lastRun", 0L),
        lastResult = o.optString("lastResult")
    )
}
