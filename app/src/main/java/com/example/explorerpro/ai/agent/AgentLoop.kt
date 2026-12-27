// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ai.agent

/**
 * Runs the conversation: the model asks for tools, the tools run (writes only after the person agrees), the results go back,
 * until the model answers in text. Stops after [MAX_STEPS] rounds so a confused model cannot loop forever.
 */
class AgentLoop(
    private val client: AgentClient,
    private val tools: List<AgentTool>,
    private val ctx: AgentContext,
    private val log: (String) -> Unit,
) {
    companion object {
        const val MAX_STEPS = 8
        private const val RESULT_LIMIT = 12000
        private const val SYSTEM = "You help the person manage the files on their phone. Use the tools to look at the " +
            "storage before you answer. Paths are relative to the shared storage. Write tools ask the person first. " +
            "Answer briefly, in the language of the question."
    }

    suspend fun ask(question: String): String {
        val messages = ArrayList<Map<String, Any>>()
        messages.add(mapOf("role" to "system", "content" to SYSTEM))
        messages.add(mapOf("role" to "user", "content" to question))
        repeat(MAX_STEPS) {
            val reply = client.complete(messages, tools)
            if (reply.toolCalls.isEmpty()) return reply.text.ifEmpty { "Done." }
            messages.add(
                mapOf(
                    "role" to "assistant",
                    "content" to reply.text,
                    "tool_calls" to reply.toolCalls.map { call ->
                        mapOf(
                            "id" to call.id,
                            "type" to "function",
                            "function" to mapOf("name" to call.name, "arguments" to call.argumentsText),
                        )
                    },
                )
            )
            for (call in reply.toolCalls) {
                log("→ ${call.name} ${call.argumentsText}")
                val tool = tools.firstOrNull { it.name == call.name }
                val result = if (tool == null) {
                    "Unknown tool ${call.name}"
                } else {
                    runCatching { tool.run(call.arguments, ctx) }.getOrElse { "Error: ${it.message ?: it.javaClass.simpleName}" }
                }
                log("← ${result.take(300)}")
                messages.add(mapOf("role" to "tool", "tool_call_id" to call.id, "content" to result.take(RESULT_LIMIT)))
            }
        }
        return "Stopped after $MAX_STEPS steps. Ask again with a smaller task."
    }
}
