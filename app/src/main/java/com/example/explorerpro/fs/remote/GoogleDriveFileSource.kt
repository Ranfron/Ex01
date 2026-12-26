// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import com.example.explorerpro.fs.MiniJson
import okhttp3.FormBody
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** An answer that asking again will not change. */
private class DriveRefused(message: String) : IOException(message)

/**
 * A Google Drive account as one more storage. Drive finds files by id, not by path, so the folders that were listed
 * are remembered and a path is followed one folder at a time. Anything that changes the drive forgets them.
 */
class GoogleDriveFileSource(
    private val profile: RemoteProfile,
    private val onNewToken: (String) -> Unit
) : FileSource {

    private class Node(val id: String, val isDir: Boolean, val size: Long, val modified: Long)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    // "308 Resume Incomplete" is an answer of an upload, not a redirect to follow
    private val uploader = client.newBuilder().followRedirects(false).build()

    private val folders = HashMap<String, Map<String, Node>>()
    private val root = Node("root", true, 0L, 0L)

    private var refreshToken = profile.password
    private var accessToken = ""
    private var accessExpiresAt = 0L

    @Synchronized
    private fun token(): String {
        if (accessToken.isNotEmpty() && System.currentTimeMillis() < accessExpiresAt) return accessToken
        val fresh = GoogleDriveAuth.refresh(client, refreshToken)
        accessToken = fresh.accessToken
        accessExpiresAt = System.currentTimeMillis() + fresh.expiresIn * 1000L - SAFETY_MS
        val next = fresh.refreshToken
        if (next != null && next != refreshToken) {
            refreshToken = next
            onNewToken(next)
        }
        return accessToken
    }

    /** The token goes to Google's Drive addresses and nowhere else. */
    private fun authed(url: String): Request.Builder {
        if (!url.startsWith(GoogleDriveApi.API + "/") && !url.startsWith(GoogleDriveApi.UPLOAD + "/")) {
            throw IOException("Google Drive sent an unexpected address")
        }
        return Request.Builder().url(url).header("Authorization", "Bearer " + token())
    }

    private fun call(build: () -> Request): Pair<Int, String> {
        var attempt = 1
        while (true) {
            var wait = 0L
            client.newCall(build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (attempt >= 3 || !OneDriveApi.isRetryable(response.code)) return response.code to text
                wait = attempt * 2L
            }
            Thread.sleep(wait * 1000L)
            attempt++
        }
    }

    private fun friendly(code: Int, body: String): String =
        if (code == 401) "Google did not accept the sign-in. Sign in to Google Drive again."
        else "Google Drive ($code): " + GoogleDriveApi.errorMessage(body)

    private fun checked(build: () -> Request): String {
        val (code, text) = call(build)
        if (code !in 200..299) throw IOException(friendly(code, text))
        return text
    }

    /** "" for the top, else "/a/b". */
    private fun full(path: String): String = OneDriveApi.drivePath(profile.basePath, path)

    private fun parentPath(full: String): String = full.substringBeforeLast('/', "")

    @Synchronized
    private fun children(folder: String, id: String): Map<String, Node> {
        folders[folder]?.let { return it }
        val found = ArrayList<GoogleDriveApi.Child>()
        var page: String? = null
        do {
            val url = GoogleDriveApi.listUrl(id, page)
            val map = MiniJson.parse(checked { authed(url).get().build() }) as? Map<*, *>
                ?: throw IOException("Google Drive sent an unreadable answer")
            (map["files"] as? List<*>)?.forEach { e ->
                (e as? Map<*, *>)?.let { GoogleDriveApi.child(it) }?.let { found.add(it) }
            }
            page = map["nextPageToken"] as? String
        } while (page != null)
        val out = LinkedHashMap<String, Node>()
        for ((name, c) in GoogleDriveApi.uniqueNames(found)) out[name] = Node(c.id, c.isDir, c.size, c.modified)
        folders[folder] = out
        return out
    }

    @Synchronized
    private fun node(full: String): Node? {
        if (full.isEmpty()) return root
        val parent = parentPath(full)
        val above = node(parent)?.takeIf { it.isDir } ?: return null
        return children(parent, above.id)[full.substringAfterLast('/')]
    }

    private fun folderNode(full: String): Node =
        node(full)?.takeIf { it.isDir } ?: throw FileNotFoundException("Folder not found: $full")

    @Synchronized
    private fun forget() = folders.clear()

    override fun list(path: String): List<FileItem> {
        forget() // a listing on screen is always fresh
        val folder = full(path)
        return children(folder, folderNode(folder).id).map { (name, n) ->
            FileItem(name, RemotePaths.childOf(path, name), n.isDir, n.size, n.modified)
        }
    }

    override fun stat(path: String): FileItem? {
        val p = full(path)
        if (p.isEmpty()) return FileItem(profile.name, "/", true, 0L, 0L)
        val n = node(p) ?: return null
        return FileItem(p.substringAfterLast('/'), RemotePaths.normalize(path), n.isDir, n.size, n.modified)
    }

    override fun openRead(path: String): InputStream = openRead(path, 0L)

    override fun openRead(path: String, offset: Long): InputStream {
        val n = node(full(path))?.takeIf { !it.isDir } ?: throw FileNotFoundException(path)
        val builder = authed("${GoogleDriveApi.API}/files/${GoogleDriveApi.enc(n.id)}?alt=media").get()
        if (offset > 0) builder.header("Range", "bytes=$offset-")
        val response = client.newCall(builder.build()).execute()
        if (!response.isSuccessful) {
            val text = response.body?.string().orEmpty()
            response.close()
            throw IOException(friendly(response.code, text))
        }
        val stream = response.body?.byteStream() ?: throw IOException("Google Drive sent no data")
        if (offset > 0 && response.code != 206) skipFully(stream, offset)
        return stream
    }

    override fun write(path: String, input: InputStream, size: Long) {
        if (size < 0) throw IOException("The size of the file is needed to send it to Google Drive")
        val p = full(path)
        if (p.isEmpty()) throw IOException("A file needs a name")
        forget() // the file may have appeared since the last listing
        val name = p.substringAfterLast('/')
        val parent = folderNode(parentPath(p))
        val existing = children(parentPath(p), parent.id)[name]
        if (existing?.isDir == true) throw IOException("A folder is already called $name")

        // an existing file gets new content (same id, sharing and history); a new one gets a name and a folder
        val request = if (existing == null) {
            val meta = DropboxApi.json(mapOf("name" to name, "parents" to listOf(parent.id)))
            authed("${GoogleDriveApi.UPLOAD}/files?uploadType=resumable").post(meta.toRequestBody(JSON))
        } else {
            authed("${GoogleDriveApi.UPLOAD}/files/${GoogleDriveApi.enc(existing.id)}?uploadType=resumable")
                .patch("{}".toRequestBody(JSON))
        }
        request.header("X-Upload-Content-Length", size.toString())
        val session = uploader.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException(friendly(response.code, response.body?.string().orEmpty()))
            response.header("Location")?.takeIf { it.startsWith("https://") }
                ?: throw IOException("Google Drive did not start the upload")
        }
        send(session, input, size)
        forget()
    }

    /** The file in pieces; after a dropped connection Drive says how far it got and the rest is sent again. */
    private fun send(session: String, input: InputStream, size: Long) {
        if (size == 0L) {
            val empty = Request.Builder().url(session).put(ByteArray(0).toRequestBody(OCTET)).build()
            uploader.newCall(empty).execute().use {
                if (!it.isSuccessful) throw IOException(friendly(it.code, it.body?.string().orEmpty()))
            }
            return
        }
        val buffer = ByteArray(minOf(size, GoogleDriveApi.CHUNK_SIZE.toLong()).toInt())
        var offset = 0L
        while (offset < size) {
            val want = minOf(buffer.size.toLong(), size - offset).toInt()
            var filled = 0
            while (filled < want) {
                val n = input.read(buffer, filled, want - filled)
                if (n < 0) throw IOException("The file changed while it was being sent to Google Drive")
                filled += n
            }
            var sent = 0
            var failures = 0
            while (sent < want) {
                val request = Request.Builder()
                    .url(session)
                    .header("Content-Range", OneDriveApi.contentRange(offset + sent, want - sent, size))
                    .put(buffer.toRequestBody(OCTET, sent, want - sent))
                    .build()
                try {
                    uploader.newCall(request).execute().use { response ->
                        val code = response.code
                        if (code == 200 || code == 201) {
                            sent = want
                        } else if (code == 308) {
                            val next = (GoogleDriveApi.received(response.header("Range")) - offset)
                                .coerceIn(0L, want.toLong()).toInt()
                            if (next <= sent) failures++
                            sent = next
                        } else if (OneDriveApi.isRetryable(code)) {
                            failures++
                        } else {
                            throw DriveRefused(friendly(code, response.body?.string().orEmpty()))
                        }
                        Unit
                    }
                } catch (e: DriveRefused) {
                    throw e
                } catch (e: IOException) {
                    failures++
                    if (failures >= 3) throw e
                }
                if (failures >= 3) throw IOException("Google Drive did not accept the upload")
                if (failures > 0 && sent < want) Thread.sleep(failures * 1500L)
            }
            offset += want
        }
    }

    override fun mkdir(path: String) {
        val p = full(path)
        if (p.isEmpty()) return
        forget()
        val name = p.substringAfterLast('/')
        val parent = folderNode(parentPath(p))
        val existing = children(parentPath(p), parent.id)[name]
        if (existing != null) {
            if (existing.isDir) return
            throw IOException("A file is already called $name")
        }
        val meta = DropboxApi.json(
            mapOf("name" to name, "mimeType" to GoogleDriveApi.FOLDER_TYPE, "parents" to listOf(parent.id))
        )
        checked { authed("${GoogleDriveApi.API}/files").post(meta.toRequestBody(JSON)).build() }
        forget()
    }

    /** Goes to the trash of the drive (with everything in it), so a mistake can be undone on the web. */
    override fun delete(path: String, recursive: Boolean) {
        val p = full(path)
        if (p.isEmpty()) throw IOException("The top of the drive cannot be deleted")
        val n = node(p) ?: throw FileNotFoundException(path)
        val body = DropboxApi.json(mapOf("trashed" to true))
        checked { authed("${GoogleDriveApi.API}/files/${GoogleDriveApi.enc(n.id)}").patch(body.toRequestBody(JSON)).build() }
        forget()
    }

    override fun rename(from: String, to: String) {
        val source = full(from)
        val target = full(to)
        if (source.isEmpty() || target.isEmpty()) throw IOException("The top of the drive cannot be moved")
        forget()
        val item = node(source) ?: throw FileNotFoundException(from)
        val oldParent = folderNode(parentPath(source))
        val newParent = folderNode(parentPath(target))
        val there = node(target)
        if (there != null && there.id != item.id) throw IOException("Something is already called that")
        var url = "${GoogleDriveApi.API}/files/${GoogleDriveApi.enc(item.id)}"
        if (newParent.id != oldParent.id) {
            url += "?addParents=" + GoogleDriveApi.enc(newParent.id) + "&removeParents=" + GoogleDriveApi.enc(oldParent.id)
        }
        val body = DropboxApi.json(mapOf("name" to target.substringAfterLast('/')))
        checked { authed(url).patch(body.toRequestBody(JSON)).build() }
        forget()
    }

    override fun close() {
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }

    private companion object {
        val JSON: MediaType = "application/json; charset=utf-8".toMediaType()
        val OCTET: MediaType = "application/octet-stream".toMediaType()
        const val SAFETY_MS = 60_000L
    }
}

/** The sign-in calls: the code for tokens, a new access token, and the account name. */
object GoogleDriveAuth {

    class Tokens(val accessToken: String, val refreshToken: String?, val expiresIn: Long)

    class Account(val refreshToken: String, val name: String)

    fun exchange(client: OkHttpClient, code: String, verifier: String): Account {
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("client_id", GoogleDriveApi.CLIENT_ID)
            .add("redirect_uri", GoogleDriveApi.REDIRECT_URI)
            .add("code_verifier", verifier)
            .build()
        val tokens = tokens(client, form)
        val refresh = tokens.refreshToken ?: throw IOException("Google did not give a refresh token")
        return Account(refresh, accountName(client, tokens.accessToken))
    }

    fun refresh(client: OkHttpClient, refreshToken: String): Tokens {
        if (refreshToken.isEmpty()) throw IOException("Sign in to Google Drive again")
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", GoogleDriveApi.CLIENT_ID)
            .build()
        return tokens(client, form)
    }

    private fun tokens(client: OkHttpClient, form: FormBody): Tokens {
        client.newCall(Request.Builder().url(GoogleDriveApi.TOKEN).post(form).build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Google (${response.code}): " + GoogleDriveApi.errorMessage(text))
            val map = MiniJson.parse(text) as? Map<*, *> ?: throw IOException("Google sent an unreadable answer")
            val access = map["access_token"] as? String ?: throw IOException("Google did not give an access token")
            return Tokens(access, map["refresh_token"] as? String, (map["expires_in"] as? Number)?.toLong() ?: 3600L)
        }
    }

    private fun accountName(client: OkHttpClient, accessToken: String): String {
        val request = Request.Builder()
            .url("${GoogleDriveApi.API}/about?fields=user(displayName,emailAddress)")
            .header("Authorization", "Bearer $accessToken")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                val map = MiniJson.parse(response.body?.string().orEmpty()) as? Map<*, *>
                val user = map?.get("user") as? Map<*, *>
                user?.get("emailAddress") as? String ?: user?.get("displayName") as? String
            }
        }.getOrNull() ?: "account"
    }
}
