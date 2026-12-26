// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiClientTest {

    @Test
    fun httpsIsAllowedAndPlainHttpOnlyOnLocalAddresses() {
        assertTrue(AiClient.allowedBase("https://api.example.com/v1"))
        assertTrue(AiClient.allowedBase("http://192.168.1.20:8080/v1"))
        assertTrue(AiClient.allowedBase("http://127.0.0.1:11434/v1"))
        assertFalse(AiClient.allowedBase("http://example.com/v1"))
        assertFalse(AiClient.allowedBase("http://192.168.1.20.evil.com/v1"))
    }

    @Test
    fun aLongFileIsCutBeforeItIsSent() {
        val body = AiClient.requestBody("m", "what is it?", "a.txt", "x".repeat(60_000))
        @Suppress("UNCHECKED_CAST")
        val user = (body["messages"] as List<Map<String, String>>)[1]["content"].orEmpty()
        assertTrue(user.endsWith("what is it?"))
        assertTrue(user.length < AiClient.MAX_FILE_CHARS + 200)
    }

    @Test
    fun theAnswerIsReadAndTheServersErrorIsShown() {
        assertEquals("Hello there", AiClient.answerOf("""{"choices":[{"message":{"role":"assistant","content":"Hello there"}}]}"""))
        val error = runCatching { AiClient.answerOf("""{"error":{"message":"Invalid API key"}}""") }.exceptionOrNull()
        assertEquals("Invalid API key", error?.message)
    }
}
