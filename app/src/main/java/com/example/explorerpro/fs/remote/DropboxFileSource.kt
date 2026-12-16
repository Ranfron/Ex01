// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import com.example.explorerpro.fs.MiniJson
import okhttp3.FormBody
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import okio.source
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * A Dropbox account as a folder of this app. Files are addressed by their path, as Dropbox does, so a folder of the account
 * is simply a path prefix. The account is reached with the refresh token of the sign-in (kept encrypted in the profile); an
 * access token is asked for again when it runs out. Downloads can continue from an offset (HTTP Range).
 */
class DropboxFileSource(private val profile: RemoteProfile) : FileSource {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    private var accessToken = ""
    private var accessExpiresAt = 0L

    @Synchronized
    private fun token(): String {
        if (accessToken.isNotEmpty() && System.currentTimeMillis() < accessExpiresAt) return accessToken
        val fresh = DropboxAuth.refresh(client, DropboxApi.APP_KEY, profile.password)
        accessToken = fresh.accessToken
        accessExpiresAt = System.currentTimeMillis() + fresh.expiresIn * 1000L - SAFETY_MS
        return accessToken
    }

    private fun authed(url: String, body: RequestBody): Request.Builder =
        Request.Builder().url(url).header("Authorization", "Bearer " + token()).post(body)

    /** Runs a request and returns the status with the text of the answer. */
    private fun call(builder: Request.Builder): Pair<Int, String> =
        client.newCall(builder.build()).execute().use { it.code to it.body?.string().orEmpty() }

    /** A JSON call of the RPC kind (the arguments in the body). Any failed answer becomes an IOException with Dropbox's reason. */
    private fun rpc(endpoint: String, args: String): String {
        val (code, text) = call(authed(DropboxApi.API + endpoint, args.toRequestBody(JSON)))
        if (code !in 200..299) throw IOException(friendly(code, text))
        return text
    }

    private fun friendly(code: Int, body: String): String =
        if (code == 401) "Dropbox did not accept the sign-in. Sign in to Dropbox again."
        else "Dropbox ($code): " + DropboxApi.errorSummary(body)

    private fun dbPath(path: String): String = DropboxApi.dropboxPath(profile.basePath, path)

    override fun list(path: String): List<FileItem> {
        val out = ArrayList<FileItem>()
        var reply = rpc(
            "/2/files/list_folder",
            DropboxApi.json(mapOf("path" to dbPath(path), "recursive" to false, "include_deleted" to false, "limit" to 2000))
        )
        while (true) {
            val page = MiniJson.parse(reply) as? Map<*, *> ?: throw IOException("Dropbox sent an unreadable listing")
            (page["entries"] as? List<*>)?.forEach { e ->
                (e as? Map<*, *>)?.let { m -> DropboxApi.item(m, profile.basePath)?.let { out.add(it) } }
            }
            val cursor = page["cursor"] as? String
            if (page["has_more"] != true || cursor == null) break
            reply = rpc("/2/files/list_folder/continue", DropboxApi.json(mapOf("cursor" to cursor)))
        }
        return out
    }

    override fun stat(path: String): FileItem? {
        val p = dbPath(path)
        if (p.isEmpty()) return FileItem(profile.name, "/", true, 0L, 0L)
        val (code, text) = call(authed(DropboxApi.API + "/2/files/get_metadata", DropboxApi.json(mapOf("path" to p)).toRequestBody(JSON)))
        if (code == 409 && DropboxApi.errorSummary(text).contains("not_found")) return null
        if (code !in 200..299) throw IOException(friendly(code, text))
        return (MiniJson.parse(text) as? Map<*, *>)?.let { DropboxApi.item(it, profile.basePath) }
    }

    override fun openRead(path: String): InputStream = openRead(path, 0L)

    override fun openRead(path: String, offset: Long): InputStream {
        val arg = DropboxApi.json(mapOf("path" to dbPath(path)))
        val builder = authed(DropboxApi.CONTENT + "/2/files/download", ByteArray(0).toRequestBody(null))
            .header("Dropbox-API-Arg", arg)
        if (offset > 0) builder.header("Range", "bytes=$offset-")
        val response = client.newCall(builder.build()).execute()
        if (!response.isSuccessful) {
            val text = response.body?.string().orEmpty()
            response.close()
            throw IOException(friendly(response.code, text))
        }
        return response.body?.byteStream() ?: throw IOException("Dropbox sent no data")
    }

    override fun write(path: String, input: InputStream, size: Long) {
        if (size < 0) throw IOException("The size of the file is needed to send it to Dropbox")
        if (size > DropboxApi.SIMPLE_UPLOAD_LIMIT) {
            writeInPieces(path, input, size)
            return
        }
        val arg = DropboxApi.json(mapOf("path" to dbPath(path), "mode" to "overwrite", "autorename" to false, "mute" to true))
        val body = object : RequestBody() {
            override fun contentType(): MediaType = OCTET
            override fun contentLength(): Long = size
            override fun isOneShot(): Boolean = true
            override fun writeTo(sink: BufferedSink) {
                sink.writeAll(input.source())
            }
        }
        val (code, text) = call(authed(DropboxApi.CONTENT + "/2/files/upload", body).header("Dropbox-API-Arg", arg))
        if (code !in 200..299) throw IOException(friendly(code, text))
    }

    /**
     * A file over 150 MB: sent as an upload session, one piece of [DropboxApi.CHUNK_SIZE] at a time. Each piece is kept in
     * memory until Dropbox has accepted it, so a piece that fails on the network or on Dropbox's side is simply sent again
     * (three tries) and the whole file does not start over. The file appears in the account only after the last piece.
     */
    private fun writeInPieces(path: String, input: InputStream, size: Long) {
        val target = dbPath(path)
        val buffer = ByteArray(DropboxApi.CHUNK_SIZE)
        var sessionId: String? = null
        var offset = 0L
        while (true) {
            val n = readFully(input, buffer)
            val last = offset + n >= size || n < buffer.size
            val piece = buffer.copyOf(n)
            val id = sessionId
            when {
                id == null -> {
                    val text = sendPiece("/2/files/upload_session/start", DropboxApi.sessionStartArg(), piece)
                    sessionId = DropboxApi.sessionId(text) ?: throw IOException("Dropbox did not start the upload")
                    offset += n
                    if (last) sendPiece("/2/files/upload_session/finish", DropboxApi.sessionFinishArg(sessionId, offset, target), ByteArray(0))
                }
                last -> {
                    sendPiece("/2/files/upload_session/finish", DropboxApi.sessionFinishArg(id, offset, target), piece)
                    offset += n
                }
                else -> {
                    sendPiece("/2/files/upload_session/append_v2", DropboxApi.sessionAppendArg(id, offset), piece)
                    offset += n
                }
            }
            if (last) break
        }
        if (offset != size) throw IOException("The file changed while it was being sent to Dropbox")
    }

    /** One request of an upload session. Repeated up to three times for a network failure or a busy / failing service. */
    private fun sendPiece(endpoint: String, arg: String, piece: ByteArray): String {
        var failure: IOException? = null
        for (attempt in 1..3) {
            try {
                val (code, text) = call(
                    authed(DropboxApi.CONTENT + endpoint, piece.toRequestBody(OCTET)).header("Dropbox-API-Arg", arg)
                )
                if (code in 200..299) return text
                if (!DropboxApi.isRetryable(code)) throw IOException(friendly(code, text))
                failure = IOException(friendly(code, text))
            } catch (e: java.net.SocketTimeoutException) {
                failure = e // a slow network: try the piece again
            } catch (e: IOException) {
                // Dropbox's own refusals (and a sign-in that no longer works) would be refused again; a dropped connection may not be.
                if (e.message?.startsWith("Dropbox") == true || e.message?.startsWith("Sign in") == true) throw e
                failure = e
            }
            if (attempt < 3) Thread.sleep(attempt * 1500L)
        }
        throw failure ?: IOException("Dropbox did not accept the upload")
    }

    /** Fills [buffer] from [input] as far as the input goes; returns how many bytes it got (less than the size at the end). */
    private fun readFully(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = input.read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    override fun mkdir(path: String) {
        val p = dbPath(path)
        if (p.isEmpty()) return
        rpc("/2/files/create_folder_v2", DropboxApi.json(mapOf("path" to p, "autorename" to false)))
    }

    /** Dropbox removes a folder together with everything in it, so [recursive] needs no separate step. */
    override fun delete(path: String, recursive: Boolean) {
        val p = dbPath(path)
        if (p.isEmpty()) throw IOException("The top of the account cannot be deleted")
        rpc("/2/files/delete_v2", DropboxApi.json(mapOf("path" to p)))
    }

    override fun rename(from: String, to: String) {
        rpc(
            "/2/files/move_v2",
            DropboxApi.json(mapOf("from_path" to dbPath(from), "to_path" to dbPath(to), "autorename" to false))
        )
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

/** The steps of the sign-in that talk to Dropbox: the code for tokens, the refresh of an access token, and the account's e-mail. */
object DropboxAuth {

    class Tokens(val accessToken: String, val refreshToken: String?, val expiresIn: Long)

    class Account(val refreshToken: String, val email: String)

    fun exchange(client: OkHttpClient, appKey: String, code: String, verifier: String): Account {
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("client_id", appKey)
            .add("redirect_uri", DropboxApi.REDIRECT_URI)
            .add("code_verifier", verifier)
            .build()
        val tokens = tokens(client, form)
        val refresh = tokens.refreshToken ?: throw IOException("Dropbox did not give a refresh token")
        return Account(refresh, accountEmail(client, tokens.accessToken))
    }

    fun refresh(client: OkHttpClient, appKey: String, refreshToken: String): Tokens {
        if (refreshToken.isEmpty()) throw IOException("Sign in to Dropbox again")
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("client_id", appKey)
            .build()
        return tokens(client, form)
    }

    private fun tokens(client: OkHttpClient, form: FormBody): Tokens {
        client.newCall(Request.Builder().url(DropboxApi.TOKEN).post(form).build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException(if (response.code == 400) "Sign in to Dropbox again" else "Dropbox (${response.code}): " + DropboxApi.errorSummary(text))
            }
            val map = MiniJson.parse(text) as? Map<*, *> ?: throw IOException("Dropbox sent an unreadable answer")
            val access = map["access_token"] as? String ?: throw IOException("Dropbox gave no access token")
            return Tokens(access, map["refresh_token"] as? String, (map["expires_in"] as? Number)?.toLong() ?: 14_400L)
        }
    }

    private fun accountEmail(client: OkHttpClient, accessToken: String): String {
        val request = Request.Builder()
            .url(DropboxApi.API + "/2/users/get_current_account")
            .header("Authorization", "Bearer $accessToken")
            .post("null".toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Dropbox (${response.code}): " + DropboxApi.errorSummary(text))
            return (MiniJson.parse(text) as? Map<*, *>)?.get("email") as? String ?: "Dropbox account"
        }
    }
}
