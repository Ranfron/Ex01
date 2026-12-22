// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import com.example.explorerpro.fs.MiniJson
import java.net.URLEncoder
import java.time.Instant

/**
 * OneDrive through Microsoft Graph: the parts that do not need the network (addresses, the JSON of the requests and the
 * answers), so they can be checked in unit tests. The calls themselves are in [OneDriveFileSource] and [OneDriveAuth].
 */
object OneDriveApi {

    /**
     * The "Application (client) ID" of an app registered at https://entra.microsoft.com (App registrations). Choose accounts
     * "in any organizational directory and personal Microsoft accounts", add the platform "Mobile and desktop applications"
     * with the custom redirect URI below, and paste the ID here. No secret is needed (the sign-in uses PKCE). While this is
     * empty the sign-in screen says OneDrive is not set up.
     */
    const val CLIENT_ID = ""
    const val REDIRECT_URI = "explorerpro-onedrive://auth"
    const val SCOPES = "Files.ReadWrite User.Read offline_access"
    const val AUTHORIZE = "https://login.microsoftonline.com/common/oauth2/v2.0/authorize"
    const val TOKEN = "https://login.microsoftonline.com/common/oauth2/v2.0/token"
    const val GRAPH = "https://graph.microsoft.com/v1.0"

    /** Files up to this size go up in one request; bigger ones in an upload session. */
    const val SIMPLE_UPLOAD_LIMIT = 4L * 1024 * 1024

    /** One piece of an upload session: 32 x 320 KiB (Graph asks for a multiple of 320 KiB). */
    const val CHUNK_SIZE = 32 * 320 * 1024

    fun authorizeUrl(clientId: String, redirect: String, challenge: String, state: String): String =
        AUTHORIZE + "?client_id=" + enc(clientId) + "&response_type=code&response_mode=query&prompt=select_account" +
            "&scope=" + enc(SCOPES) + "&code_challenge=" + enc(challenge) + "&code_challenge_method=S256" +
            "&redirect_uri=" + enc(redirect) + "&state=" + enc(state)

    /** Percent-encoding for an address: a space is %20 (a "+" would be a plus sign in a path). */
    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** The path on the drive of [path] inside a connection whose folder is [basePath]: "" is the top, else "/a/b". */
    fun drivePath(basePath: String, path: String): String {
        val full = "/" + (basePath.trim('/') + "/" + path.trim('/')).trim('/')
        return if (full == "/") "" else full
    }

    /** The address of the item at [drivePath] (from [drivePath]). */
    fun itemUrl(drivePath: String): String =
        if (drivePath.isEmpty()) "$GRAPH/me/drive/root" else "$GRAPH/me/drive/root:/" + encodePath(drivePath)

    /** The address of one side of an item: "children", "content" or "createUploadSession". */
    fun itemUrl(drivePath: String, part: String): String =
        if (drivePath.isEmpty()) "$GRAPH/me/drive/root/$part" else "$GRAPH/me/drive/root:/" + encodePath(drivePath) + ":/" + part

    /** Each name is encoded on its own, so "#", "?" and "%" in a file name stay part of the name. */
    fun encodePath(path: String): String = path.trim('/').split('/').joinToString("/") { enc(it) }

    fun newFolderArg(name: String): String = DropboxApi.json(
        mapOf("name" to name, "folder" to emptyMap<String, Any?>(), "@microsoft.graph.conflictBehavior" to "fail")
    )

    fun sessionArg(name: String): String =
        DropboxApi.json(mapOf("item" to mapOf("@microsoft.graph.conflictBehavior" to "replace", "name" to name)))

    fun moveArg(newName: String, parentId: String): String =
        DropboxApi.json(mapOf("name" to newName, "parentReference" to mapOf("id" to parentId)))

    /** The Content-Range header of the piece of [length] bytes that starts [offset] bytes into a file of [total] bytes. */
    fun contentRange(offset: Long, length: Int, total: Long): String = "bytes $offset-${offset + length - 1}/$total"

    /** True for answers worth repeating: the service is busy or failed on its side. A full drive (507) stays full. */
    fun isRetryable(code: Int): Boolean = code == 429 || code == 408 || (code in 500..599 && code != 507)

    private fun parse(body: String): Map<*, *>? = runCatching { MiniJson.parse(body) as? Map<*, *> }.getOrNull()

    /** The uploadUrl of a new upload session. Only an https address is accepted: the file goes there. */
    fun uploadUrl(body: String): String? = (parse(body)?.get("uploadUrl") as? String)?.takeIf { it.startsWith("https://") }

    fun id(body: String): String? = (parse(body)?.get("id") as? String)?.takeIf { it.isNotEmpty() }

    /** "code: message" of a failed answer, or the start of the text when it is not in that shape. */
    fun errorMessage(body: String): String {
        val error = parse(body)?.get("error") as? Map<*, *> ?: return body.take(200)
        return listOfNotNull(error["code"] as? String, error["message"] as? String).joinToString(": ").ifEmpty { body.take(200) }
    }

    /**
     * One driveItem as a [FileItem] at [path]. Null for what is neither a file nor a folder (a OneNote notebook, a link to
     * something shared by another person): it cannot be read as a file.
     */
    fun item(map: Map<*, *>, path: String): FileItem? {
        val name = map["name"] as? String ?: return null
        val folder = map["folder"] is Map<*, *>
        if (!folder && map["file"] !is Map<*, *>) return null
        val size = if (folder) 0L else (map["size"] as? Number)?.toLong() ?: 0L
        val modified = (map["lastModifiedDateTime"] as? String)
            ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(0L) } ?: 0L
        return FileItem(name, path, folder, size, modified)
    }
}
