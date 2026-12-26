// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import com.example.explorerpro.fs.MiniJson
import java.net.URLEncoder
import java.time.Instant

/**
 * Google Drive (REST API v3): the parts that do not need the network, so they can be unit tested. The calls are in
 * [GoogleDriveFileSource] and [GoogleDriveAuth].
 */
object GoogleDriveApi {

    /**
     * An OAuth client of type "Android" from https://console.cloud.google.com (enable the Google Drive API, add the
     * package name and the SHA-1 of the signing key, and switch on "Custom URI scheme" under Advanced settings). No
     * secret is needed (PKCE). While this is empty the sign-in screen says Google Drive is not set up.
     */
    const val CLIENT_ID = ""
    const val REDIRECT_URI = "com.example.explorerpro:/oauth2redirect"
    const val SCOPE = "https://www.googleapis.com/auth/drive"
    const val AUTHORIZE = "https://accounts.google.com/o/oauth2/v2/auth"
    const val TOKEN = "https://oauth2.googleapis.com/token"
    const val API = "https://www.googleapis.com/drive/v3"
    const val UPLOAD = "https://www.googleapis.com/upload/drive/v3"
    const val FOLDER_TYPE = "application/vnd.google-apps.folder"

    /** One piece of a resumable upload; Drive asks for a multiple of 256 KiB. */
    const val CHUNK_SIZE = 32 * 256 * 1024

    class Child(val id: String, val name: String, val isDir: Boolean, val size: Long, val modified: Long, val created: String)

    fun authorizeUrl(clientId: String, challenge: String, state: String): String =
        AUTHORIZE + "?client_id=" + enc(clientId) + "&response_type=code&access_type=offline&prompt=consent" +
            "&scope=" + enc(SCOPE) + "&code_challenge=" + enc(challenge) + "&code_challenge_method=S256" +
            "&redirect_uri=" + enc(REDIRECT_URI) + "&state=" + enc(state)

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** The address of one page of the files in folder [parentId]. */
    fun listUrl(parentId: String, pageToken: String?): String {
        val query = "'" + escape(parentId) + "' in parents and trashed = false"
        val fields = "nextPageToken,files(id,name,mimeType,size,modifiedTime,createdTime)"
        val page = if (pageToken == null) "" else "&pageToken=" + enc(pageToken)
        return "$API/files?pageSize=1000&q=" + enc(query) + "&fields=" + enc(fields) + page
    }

    /** A value inside a quoted string of a search query. */
    fun escape(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")

    /**
     * One entry of a list. Null for Google's own documents, sheets and shortcuts: they have no bytes to download.
     * A "/" in a name (Drive allows it) is shown as "∕", because it separates folders in a path.
     */
    fun child(map: Map<*, *>): Child? {
        val id = map["id"] as? String ?: return null
        val name = (map["name"] as? String)?.replace('/', '∕') ?: return null
        val type = map["mimeType"] as? String ?: return null
        val folder = type == FOLDER_TYPE
        if (!folder && type.startsWith("application/vnd.google-apps.")) return null
        val size = if (folder) 0L else (map["size"] as? String)?.toLongOrNull() ?: 0L
        val modified = (map["modifiedTime"] as? String)
            ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L) } ?: 0L
        return Child(id, name, folder, size, modified, map["createdTime"] as? String ?: "")
    }

    /**
     * Drive lets one folder hold several items of one name. Each gets its own name here ("a (1).txt"), in an order
     * that does not change between two listings (oldest first), so a path always means the same item.
     */
    fun uniqueNames(children: List<Child>): LinkedHashMap<String, Child> {
        val out = LinkedHashMap<String, Child>()
        for (c in children.sortedWith(compareBy<Child>({ it.name }, { it.created }, { it.id }))) {
            out[Names.firstFree(c.name) { it in out }] = c
        }
        return out
    }

    /** The first byte Drive still needs, from the "Range: bytes=0-N" header of a 308 answer. */
    fun received(range: String?): Long = range?.substringAfterLast('-')?.toLongOrNull()?.plus(1) ?: 0L

    fun errorMessage(body: String): String {
        val map = runCatching { MiniJson.parse(body) as? Map<*, *> }.getOrNull()
        val error = map?.get("error")
        return when (error) {
            is Map<*, *> -> error["message"] as? String ?: body.take(200)
            is String -> listOfNotNull(error, map["error_description"] as? String).joinToString(": ")
            else -> body.take(200)
        }
    }
}
