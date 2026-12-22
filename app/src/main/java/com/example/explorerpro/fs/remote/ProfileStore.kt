// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import android.content.Context
import com.example.explorerpro.util.SecretBox
import org.json.JSONArray
import org.json.JSONObject

/**
 * Saved connections in private preferences. Passwords are sealed with a key from the Android Keystore,
 * so the plain text never touches the disk.
 */
object ProfileStore {

    private const val PREFS = "remote_profiles"
    private const val KEY = "profiles"

    fun all(context: Context): List<RemoteProfile> {
        val text = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).map { fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, profile: RemoteProfile) {
        val list = all(context).toMutableList()
        val index = list.indexOfFirst { it.id == profile.id }
        if (index >= 0) list[index] = profile else list += profile
        write(context, list)
    }

    fun delete(context: Context, id: String) {
        write(context, all(context).filterNot { it.id == id })
    }

    /** Remembers an SFTP host key the first time the server is seen (trust on first use). */
    fun pinFingerprint(context: Context, id: String, fingerprint: String) {
        val list = all(context).toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0 || list[index].fingerprint == fingerprint) return
        list[index] = list[index].copy(fingerprint = fingerprint)
        write(context, list)
    }

    /** Saves a new sign-in token (Microsoft replaces the refresh token with every use). */
    fun updateSecret(context: Context, id: String, secret: String) {
        val list = all(context).toMutableList()
        val index = list.indexOfFirst { it.id == id }
        if (index < 0 || list[index].password == secret) return
        list[index] = list[index].copy(password = secret)
        write(context, list)
    }

    private fun write(context: Context, list: List<RemoteProfile>) {
        val arr = JSONArray()
        list.forEach { arr.put(toJson(it)) }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun toJson(p: RemoteProfile): JSONObject = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("protocol", p.protocol.name)
        .put("host", p.host)
        .put("port", p.port)
        .put("user", p.user)
        .put("pw", if (p.password.isEmpty()) "" else SecretBox.seal(p.password))
        .put("share", p.share)
        .put("base", p.basePath)
        .put("fp", p.fingerprint)

    private fun fromJson(o: JSONObject): RemoteProfile {
        val sealed = o.optString("pw")
        return RemoteProfile(
            id = o.getString("id"),
            name = o.getString("name"),
            protocol = Protocol.valueOf(o.getString("protocol")),
            host = o.getString("host"),
            port = o.optInt("port"),
            user = o.optString("user"),
            password = if (sealed.isEmpty()) "" else runCatching { SecretBox.open(sealed) }.getOrDefault(""),
            share = o.optString("share"),
            basePath = o.optString("base", "/"),
            fingerprint = o.optString("fp")
        )
    }
}
