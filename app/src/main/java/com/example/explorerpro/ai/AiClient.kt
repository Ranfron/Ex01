// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ai

import android.content.Context
import android.util.Base64
import com.example.explorerpro.fs.MiniJson
import com.example.explorerpro.fs.remote.DropboxApi
import com.example.explorerpro.util.KeystoreVaultKeys
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

class AiException(message: String) : Exception(message)

/**
 * Asks a chat model that the person chose: any service that speaks the OpenAI "chat/completions" format (OpenAI,
 * OpenRouter, or a model server at home). Nothing leaves the phone until the person presses Ask.
 */
object AiClient {
    const val DEFAULT_BASE = "https://api.openai.com/v1"
    const val DEFAULT_MODEL = "gpt-4o-mini"

    /** Characters of a file that go with a question. */
    const val MAX_FILE_CHARS = 40_000

    private const val SYSTEM =
        "You help the person with the files on their phone. Answer briefly, in the language of the question. " +
            "When a file is given, base the answer on it and say when the file does not contain the answer."

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val localAddress = Regex(
        """^http://(localhost|127\.0\.0\.1|10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3})(:\d{1,5})?(/|$)"""
    )

    /** https always; plain http only to this phone or to the private network (a model server at home). */
    fun allowedBase(base: String): Boolean {
        val address = base.trim()
        return address.startsWith("https://") || localAddress.containsMatchIn(address)
    }

    fun requestBody(model: String, question: String, fileName: String?, fileText: String?): Map<String, Any> {
        val text = if (fileText.isNullOrEmpty()) {
            question
        } else {
            "File \"${fileName.orEmpty()}\":\n<<<\n${fileText.take(MAX_FILE_CHARS)}\n>>>\n\n$question"
        }
        return mapOf(
            "model" to model,
            "messages" to listOf(
                mapOf("role" to "system", "content" to SYSTEM),
                mapOf("role" to "user", "content" to text),
            ),
        )
    }

    /** The text of the first answer. Throws [AiException] with the service's own message when there is none. */
    fun answerOf(body: String): String {
        val root = MiniJson.parse(body) as? Map<*, *>
            ?: throw AiException("The service sent an answer that could not be read")
        errorOf(root)?.let { throw AiException(it) }
        val first = (root["choices"] as? List<*>)?.firstOrNull() as? Map<*, *>
        val message = first?.get("message") as? Map<*, *>
        val content = message?.get("content") as? String
        if (content.isNullOrBlank()) throw AiException("The service sent no answer")
        return content.trim()
    }

    private fun errorOf(root: Map<*, *>): String? {
        val error = root["error"] as? Map<*, *> ?: return null
        return (error["message"] as? String)?.takeIf { it.isNotEmpty() } ?: "The service refused the request"
    }

    private fun failureOf(body: String): String? =
        (runCatching { MiniJson.parse(body) }.getOrNull() as? Map<*, *>)?.let { errorOf(it) }

    fun ask(base: String, key: String, model: String, question: String, fileName: String?, fileText: String?): String {
        if (!allowedBase(base)) throw AiException("Use an https:// address, or an address on this Wi-Fi")
        val url = base.trim().trimEnd('/') + "/chat/completions"
        val payload = DropboxApi.json(requestBody(model, question, fileName, fileText))
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $key")
            .post(payload.toRequestBody(jsonType))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw AiException(failureOf(body) ?: "HTTP ${response.code}")
            return answerOf(body)
        }
    }
}

/** The base address, model and key the person set. The key is kept encrypted with the Android Keystore. */
object AiSettingsStore {
    private const val PREFS = "ai"

    class Settings(val base: String, val model: String, val key: String?)

    fun load(context: Context): Settings {
        val p = prefs(context)
        return Settings(
            base = p.getString("base", AiClient.DEFAULT_BASE) ?: AiClient.DEFAULT_BASE,
            model = p.getString("model", AiClient.DEFAULT_MODEL) ?: AiClient.DEFAULT_MODEL,
            key = unseal(context, p.getString("key", null)),
        )
    }

    /** A blank [key] keeps the key already saved. */
    fun save(context: Context, base: String, model: String, key: String) {
        val edit = prefs(context).edit()
            .putString("base", base.trim())
            .putString("model", model.trim())
        if (key.isNotBlank()) edit.putString("key", seal(context, key.trim()))
        edit.apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun keys(context: Context) = KeystoreVaultKeys(File(context.filesDir, "ai").apply { mkdirs() })

    private fun seal(context: Context, text: String): String =
        Base64.encodeToString(keys(context).seal(text.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)

    private fun unseal(context: Context, sealed: String?): String? = sealed?.let {
        runCatching { String(keys(context).unseal(Base64.decode(it, Base64.NO_WRAP)), Charsets.UTF_8) }.getOrNull()
    }
}
