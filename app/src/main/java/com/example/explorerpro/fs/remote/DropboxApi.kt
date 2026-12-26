// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import com.example.explorerpro.fs.MiniJson
import java.net.URLEncoder
import java.time.Instant

/**
 * Dropbox's HTTP API: the parts that do not need the network (the sign-in address, the JSON of the requests, the paths and the
 * answers), so they can be checked in unit tests. The calls themselves are in [DropboxFileSource] and [DropboxAuth].
 */
object DropboxApi {

    /**
     * The app key of the Dropbox app. Make the app at https://www.dropbox.com/developers/apps with "Scoped access", add the
     * redirect URI below to it, and paste the app key here. While this is empty the sign-in screen says Dropbox is not set up.
     */
    const val APP_KEY = ""
    const val REDIRECT_URI = "explorerpro-dropbox://auth"
    const val API = "https://api.dropboxapi.com"
    const val CONTENT = "https://content.dropboxapi.com"
    const val AUTHORIZE = "https://www.dropbox.com/oauth2/authorize"
    const val TOKEN = "https://api.dropboxapi.com/oauth2/token"

    /** Dropbox takes at most this many bytes in one plain upload; bigger files are sent in pieces, in an upload session. */
    const val SIMPLE_UPLOAD_LIMIT = 150L * 1024 * 1024

    /** The size of one piece of an upload session. Dropbox asks for a multiple of 4 MiB; small enough to keep in memory and repeat. */
    const val CHUNK_SIZE = 8 * 1024 * 1024

    /** Ask for a session: the first piece goes in the body. */
    fun sessionStartArg(): String = json(mapOf("close" to false))

    /** A middle piece, which starts [offset] bytes into the file. */
    fun sessionAppendArg(sessionId: String, offset: Long): String =
        json(mapOf("cursor" to mapOf("session_id" to sessionId, "offset" to offset), "close" to false))

    /** The last piece (it may be empty) and the place where the finished file is put, replacing any file of that name. */
    fun sessionFinishArg(sessionId: String, offset: Long, path: String): String =
        json(
            mapOf(
                "cursor" to mapOf("session_id" to sessionId, "offset" to offset),
                "commit" to mapOf("path" to path, "mode" to "overwrite", "autorename" to false, "mute" to true)
            )
        )

    /** The session_id in the answer to a session start, or null when there is none. */
    fun sessionId(body: String): String? =
        (runCatching { MiniJson.parse(body) as? Map<*, *> }.getOrNull()?.get("session_id") as? String)?.takeIf { it.isNotEmpty() }

    /** True for answers worth repeating: the service is busy or failed on its side. */
    fun isRetryable(code: Int): Boolean = code == 429 || code == 408 || code in 500..599

    fun authorizeUrl(appKey: String, redirect: String, challenge: String, state: String): String =
        AUTHORIZE + "?client_id=" + enc(appKey) + "&response_type=code&token_access_type=offline" +
            "&code_challenge=" + enc(challenge) + "&code_challenge_method=S256" +
            "&redirect_uri=" + enc(redirect) + "&state=" + enc(state)

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /**
     * A JSON object of strings, numbers, booleans, nulls and objects of those. Every character above 0x7E is written as a \uXXXX escape,
     * which Dropbox requires in the Dropbox-API-Arg header and which is valid JSON in a body too.
     */
    fun json(fields: Map<String, Any?>): String =
        fields.entries.joinToString(",", "{", "}") { (k, v) -> quote(k) + ":" + value(v) }

    private fun nested(fields: Map<*, *>): String =
        fields.entries.joinToString(",", "{", "}") { (k, v) -> quote(k.toString()) + ":" + value(v) }

    private fun value(v: Any?): String = when (v) {
        null -> "null"
        is String -> quote(v)
        is Boolean -> v.toString()
        is Number -> v.toString()
        is Map<*, *> -> nested(v)
        is List<*> -> v.joinToString(",", "[", "]") { value(it) }
        else -> throw IllegalArgumentException("Not a JSON value: $v")
    }

    private fun quote(s: String): String {
        val out = StringBuilder("\"")
        for (c in s) {
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c.code < 0x20 || c.code > 0x7e -> out.append("\\u").append(String.format("%04x", c.code))
                else -> out.append(c)
            }
        }
        return out.append('"').toString()
    }

    /** The Dropbox path of [path] inside a connection whose folder is [basePath]. "" is the top of the account. */
    fun dropboxPath(basePath: String, path: String): String {
        val full = RemotePaths.normalize(basePath.trimEnd('/') + "/" + path.trimStart('/'))
        return if (full == "/") "" else full.trimEnd('/')
    }

    /** The path inside the connection of a Dropbox path: the reverse of [dropboxPath]. Dropbox ignores letter case, so this does too. */
    fun relativePath(basePath: String, dropboxPath: String): String {
        val full = RemotePaths.normalize(dropboxPath)
        val base = RemotePaths.normalize(basePath).trimEnd('/')
        return when {
            base.isEmpty() -> full
            full.equals(base, ignoreCase = true) -> "/"
            full.startsWith("$base/", ignoreCase = true) -> full.substring(base.length)
            else -> full
        }
    }

    /** One entry of a listing or a get_metadata answer as a [FileItem]. Null for deleted entries and anything that is not a file or folder. */
    fun item(map: Map<*, *>, basePath: String): FileItem? {
        val tag = map[".tag"] as? String ?: return null
        if (tag != "file" && tag != "folder") return null
        val name = map["name"] as? String ?: return null
        val display = map["path_display"] as? String ?: return null
        val size = (map["size"] as? Number)?.toLong() ?: 0L
        val modified = (map["server_modified"] as? String)
            ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L) } ?: 0L
        return FileItem(name, relativePath(basePath, display), tag == "folder", size, modified)
    }

    /** The error_summary of a failed answer, such as "path/not_found/..", or the start of the text when there is none. */
    fun errorSummary(body: String): String =
        (runCatching { MiniJson.parse(body) as? Map<*, *> }.getOrNull()?.get("error_summary") as? String)
            ?: body.take(200)
}
