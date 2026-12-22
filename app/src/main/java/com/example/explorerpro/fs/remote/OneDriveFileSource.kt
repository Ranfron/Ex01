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
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** An answer of OneDrive that says no: sending the same thing again would get the same answer. */
private class OneDriveRefused(message: String) : IOException(message)

/**
 * A OneDrive as a folder of this app, through Microsoft Graph. The drive is reached with the refresh token of the sign-in
 * (kept encrypted in the profile); Microsoft hands out a new one with every refresh, which [onNewToken] saves. Downloads can
 * continue from an offset (HTTP Range).
 */
class OneDriveFileSource(
    private val profile: RemoteProfile,
    private val onNewToken: (String) -> Unit
) : FileSource {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    private var refreshToken = profile.password
    private var accessToken = ""
    private var accessExpiresAt = 0L

    @Synchronized
    private fun token(): String {
        if (accessToken.isNotEmpty() && System.currentTimeMillis() < accessExpiresAt) return accessToken
        val fresh = OneDriveAuth.refresh(client, OneDriveApi.CLIENT_ID, refreshToken)
        accessToken = fresh.accessToken
        accessExpiresAt = System.currentTimeMillis() + fresh.expiresIn * 1000L - SAFETY_MS
        val next = fresh.refreshToken
        if (next != null && next != refreshToken) {
            refreshToken = next
            onNewToken(next)
        }
        return accessToken
    }

    /** A request with the token. Only for Graph itself: the token must not travel to any other address. */
    private fun authed(url: String): Request.Builder {
        if (!url.startsWith(OneDriveApi.GRAPH + "/")) throw IOException("OneDrive sent an unexpected address")
        return Request.Builder().url(url).header("Authorization", "Bearer " + token())
    }

    /** Runs a request and returns status and text. A busy or failing service (429, 5xx) is asked again, up to three times. */
    private fun call(build: () -> Request): Pair<Int, String> {
        var attempt = 1
        while (true) {
            var wait = 0L
            client.newCall(build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (attempt >= 3 || !OneDriveApi.isRetryable(response.code)) return response.code to text
                wait = response.header("Retry-After")?.toLongOrNull()?.coerceIn(1L, 30L) ?: (attempt * 2L)
            }
            Thread.sleep(wait * 1000L)
            attempt++
        }
    }

    private fun friendly(code: Int, body: String): String =
        if (code == 401) "OneDrive did not accept the sign-in. Sign in to OneDrive again."
        else "OneDrive ($code): " + OneDriveApi.errorMessage(body)

    private fun drivePath(path: String): String = OneDriveApi.drivePath(profile.basePath, path)

    override fun list(path: String): List<FileItem> {
        val out = ArrayList<FileItem>()
        var url: String? = OneDriveApi.itemUrl(drivePath(path), "children") + "?\$top=200"
        while (url != null) {
            val page = getJson(url)
            (page["value"] as? List<*>)?.forEach { e ->
                val map = e as? Map<*, *>
                val name = map?.get("name") as? String
                if (map != null && name != null) {
                    OneDriveApi.item(map, RemotePaths.childOf(path, name))?.let { out.add(it) }
                }
            }
            url = page["@odata.nextLink"] as? String
        }
        return out
    }

    private fun getJson(url: String): Map<*, *> {
        val (code, text) = call { authed(url).get().build() }
        if (code !in 200..299) throw IOException(friendly(code, text))
        return MiniJson.parse(text) as? Map<*, *> ?: throw IOException("OneDrive sent an unreadable answer")
    }

    override fun stat(path: String): FileItem? {
        val p = drivePath(path)
        if (p.isEmpty()) return FileItem(profile.name, "/", true, 0L, 0L)
        val (code, text) = call { authed(OneDriveApi.itemUrl(p)).get().build() }
        if (code == 404) return null
        if (code !in 200..299) throw IOException(friendly(code, text))
        return (MiniJson.parse(text) as? Map<*, *>)?.let { OneDriveApi.item(it, RemotePaths.normalize(path)) }
    }

    override fun openRead(path: String): InputStream = openRead(path, 0L)

    override fun openRead(path: String, offset: Long): InputStream {
        // Graph answers with a redirect to a short-lived download address; OkHttp follows it without carrying the token there
        val builder = authed(OneDriveApi.itemUrl(drivePath(path), "content")).get()
        if (offset > 0) builder.header("Range", "bytes=$offset-")
        val response = client.newCall(builder.build()).execute()
        if (!response.isSuccessful) {
            val text = response.body?.string().orEmpty()
            response.close()
            throw IOException(friendly(response.code, text))
        }
        val stream = response.body?.byteStream() ?: throw IOException("OneDrive sent no data")
        if (offset > 0 && response.code != 206) skipFully(stream, offset) // the whole file came: move to the offset here
        return stream
    }

    override fun write(path: String, input: InputStream, size: Long) {
        if (size < 0) throw IOException("The size of the file is needed to send it to OneDrive")
        val p = drivePath(path)
        if (p.isEmpty()) throw IOException("A file needs a name")
        if (size > OneDriveApi.SIMPLE_UPLOAD_LIMIT) {
            writeInPieces(p, input, size)
            return
        }
        val bytes = ByteArray(size.toInt())
        if (readFully(input, bytes, bytes.size) != bytes.size) throw IOException("The file changed while it was being sent to OneDrive")
        val (code, text) = call { authed(OneDriveApi.itemUrl(p, "content")).put(bytes.toRequestBody(OCTET)).build() }
        if (code !in 200..299) throw IOException(friendly(code, text))
    }

    /**
     * A bigger file: an upload session, one piece of [OneDriveApi.CHUNK_SIZE] at a time. A piece that fails on the network is
     * sent again. The file appears in the drive only after the last piece; a failed upload is cancelled.
     */
    private fun writeInPieces(p: String, input: InputStream, size: Long) {
        val name = p.substringAfterLast('/')
        val (code, text) = call {
            authed(OneDriveApi.itemUrl(p, "createUploadSession")).post(OneDriveApi.sessionArg(name).toRequestBody(JSON)).build()
        }
        if (code !in 200..299) throw IOException(friendly(code, text))
        val upload = OneDriveApi.uploadUrl(text) ?: throw IOException("OneDrive did not start the upload")
        val buffer = ByteArray(OneDriveApi.CHUNK_SIZE)
        var offset = 0L
        var done = false
        try {
            while (offset < size) {
                val want = minOf(buffer.size.toLong(), size - offset).toInt()
                if (readFully(input, buffer, want) != want) throw IOException("The file changed while it was being sent to OneDrive")
                sendPiece(upload, buffer, want, offset, size)
                offset += want
            }
            done = true
        } finally {
            if (!done) runCatching { client.newCall(Request.Builder().url(upload).delete().build()).execute().close() }
        }
    }

    /** One piece of an upload session. No Authorization header: the address itself is the permission. */
    private fun sendPiece(upload: String, buffer: ByteArray, length: Int, offset: Long, total: Long) {
        var failure: IOException? = null
        for (attempt in 1..3) {
            try {
                val request = Request.Builder()
                    .url(upload)
                    .header("Content-Range", OneDriveApi.contentRange(offset, length, total))
                    .put(buffer.toRequestBody(OCTET, 0, length))
                    .build()
                val (code, text) = client.newCall(request).execute().use { it.code to it.body?.string().orEmpty() }
                if (code in 200..299) return
                if (code == 416 && attempt > 1) return // the service has this piece: the answer to the first try was lost
                if (!OneDriveApi.isRetryable(code)) throw OneDriveRefused(friendly(code, text))
                failure = IOException(friendly(code, text))
            } catch (e: OneDriveRefused) {
                throw e
            } catch (e: IOException) {
                failure = e // a slow or dropped connection: try the piece again
            }
            if (attempt < 3) Thread.sleep(attempt * 1500L)
        }
        throw failure ?: IOException("OneDrive did not accept the upload")
    }

    /** Fills the first [want] bytes of [buffer] as far as the input goes; returns how many it got. */
    private fun readFully(input: InputStream, buffer: ByteArray, want: Int): Int {
        var total = 0
        while (total < want) {
            val n = input.read(buffer, total, want - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    override fun mkdir(path: String) {
        val p = drivePath(path)
        if (p.isEmpty()) return
        val parent = p.substringBeforeLast('/', "")
        val name = p.substringAfterLast('/')
        val (code, text) = call {
            authed(OneDriveApi.itemUrl(parent, "children")).post(OneDriveApi.newFolderArg(name).toRequestBody(JSON)).build()
        }
        if (code == 409 && stat(path)?.isDir == true) return // it is there already
        if (code !in 200..299) throw IOException(friendly(code, text))
    }

    /** OneDrive removes a folder with everything in it (to its recycle bin), so [recursive] needs no separate step. */
    override fun delete(path: String, recursive: Boolean) {
        val p = drivePath(path)
        if (p.isEmpty()) throw IOException("The top of the drive cannot be deleted")
        val (code, text) = call { authed(OneDriveApi.itemUrl(p)).delete().build() }
        if (code !in 200..299) throw IOException(friendly(code, text))
    }

    override fun rename(from: String, to: String) {
        val source = drivePath(from)
        val target = drivePath(to)
        if (source.isEmpty() || target.isEmpty()) throw IOException("The top of the drive cannot be moved")
        // the new parent is named by its id, which also works for the top folder
        val parent = getJson(OneDriveApi.itemUrl(target.substringBeforeLast('/', "")))["id"] as? String
            ?: throw IOException("OneDrive sent an unreadable answer")
        val body = OneDriveApi.moveArg(target.substringAfterLast('/'), parent)
        val (code, text) = call { authed(OneDriveApi.itemUrl(source)).patch(body.toRequestBody(JSON)).build() }
        if (code !in 200..299) throw IOException(friendly(code, text))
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

/** The steps of the sign-in that talk to Microsoft: the code for tokens, the refresh of an access token, and the account name. */
object OneDriveAuth {

    class Tokens(val accessToken: String, val refreshToken: String?, val expiresIn: Long)

    class Account(val refreshToken: String, val name: String)

    fun exchange(client: OkHttpClient, clientId: String, code: String, verifier: String): Account {
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("client_id", clientId)
            .add("redirect_uri", OneDriveApi.REDIRECT_URI)
            .add("code_verifier", verifier)
            .add("scope", OneDriveApi.SCOPES)
            .build()
        val tokens = tokens(client, form)
        val refresh = tokens.refreshToken ?: throw IOException("OneDrive did not give a refresh token")
        return Account(refresh, accountName(client, tokens.accessToken))
    }

    fun refresh(client: OkHttpClient, clientId: String, refreshToken: String): Tokens {
        if (refreshToken.isEmpty()) throw IOException("Sign in to OneDrive again")
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", clientId)
            .add("scope", OneDriveApi.SCOPES)
            .build()
        return tokens(client, form)
    }

    private fun tokens(client: OkHttpClient, form: FormBody): Tokens {
        client.newCall(Request.Builder().url(OneDriveApi.TOKEN).post(form).build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(if (response.code == 400) "Sign in to OneDrive again" else "OneDrive (${response.code})")
            }
            val map = MiniJson.parse(text) as? Map<*, *> ?: throw IOException("OneDrive sent an unreadable answer")
            val access = map["access_token"] as? String ?: throw IOException("OneDrive gave no access token")
            return Tokens(access, map["refresh_token"] as? String, (map["expires_in"] as? Number)?.toLong() ?: 3_600L)
        }
    }

    private fun accountName(client: OkHttpClient, accessToken: String): String {
        val request = Request.Builder()
            .url(OneDriveApi.GRAPH + "/me")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("OneDrive (${response.code}): " + OneDriveApi.errorMessage(text))
            val map = MiniJson.parse(text) as? Map<*, *>
            return map?.get("userPrincipalName") as? String ?: map?.get("mail") as? String ?: "Microsoft account"
        }
    }
}
