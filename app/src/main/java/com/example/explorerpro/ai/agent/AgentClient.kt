// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ai.agent

import com.example.explorerpro.ai.AiClient
import com.example.explorerpro.ai.AiException
import com.example.explorerpro.fs.MiniJson
import com.example.explorerpro.fs.remote.DropboxApi
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** One tool call the model asked for: its id, the tool name, and the arguments as the model wrote them. */
class ToolCall(val id: String, val name: String, val argumentsText: String) {
    val arguments: Map<String, Any?>
        get() = (runCatching { MiniJson.parse(argumentsText) }.getOrNull() as? Map<*, *>)
            ?.entries?.associate { it.key.toString() to it.value } ?: emptyMap()
}

class AgentReply(val text: String, val toolCalls: List<ToolCall>)

/** One chat completion with tools (the OpenAI "tools" format). Same address rules as the assistant. */
class AgentClient(private val base: String, private val key: String, private val model: String) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun toolSchemas(tools: List<AgentTool>): List<Map<String, Any>> = tools.map {
        mapOf(
            "type" to "function",
            "function" to mapOf("name" to it.name, "description" to it.description, "parameters" to it.parameters),
        )
    }

    fun complete(messages: List<Map<String, Any>>, tools: List<AgentTool>): AgentReply {
        if (!AiClient.allowedBase(base)) throw AiException("Use an https:// address, or an address on this Wi-Fi")
        val payload = DropboxApi.json(
            mapOf(
                "model" to model,
                "messages" to messages,
                "tools" to toolSchemas(tools),
                "tool_choice" to "auto",
            )
        )
        val request = Request.Builder()
            .url(base.trim().trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer $key")
            .post(payload.toRequestBody(jsonType))
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw AiException("HTTP ${response.code}")
            return parse(body)
        }
    }

    internal fun parse(body: String): AgentReply {
        val root = MiniJson.parse(body) as? Map<*, *> ?: throw AiException("The service sent an answer that could not be read")
        (root["error"] as? Map<*, *>)?.get("message")?.let { throw AiException(it.toString()) }
        val message = ((root["choices"] as? List<*>)?.firstOrNull() as? Map<*, *>)?.get("message") as? Map<*, *>
            ?: throw AiException("The service sent no answer")
        val calls = (message["tool_calls"] as? List<*>).orEmpty().mapNotNull { raw ->
            val call = raw as? Map<*, *> ?: return@mapNotNull null
            val fn = call["function"] as? Map<*, *> ?: return@mapNotNull null
            ToolCall(
                id = call["id"]?.toString().orEmpty(),
                name = fn["name"]?.toString().orEmpty(),
                argumentsText = fn["arguments"]?.toString().orEmpty().ifEmpty { "{}" },
            )
        }
        return AgentReply((message["content"] as? String).orEmpty().trim(), calls)
    }
}
