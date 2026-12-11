// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Test

class MiniJsonTest {

    @Test
    fun readsObjectsArraysAndScalars() {
        val v = MiniJson.parse("""{"a": 1, "b": [true, null, "x\ny"], "c": {"d": 2.5}, "e": "\u0041"}""") as Map<*, *>
        assertEquals(1L, v["a"])
        assertEquals(listOf(true, null, "x\ny"), v["b"])
        assertEquals(2.5, (v["c"] as Map<*, *>)["d"])
        assertEquals("A", v["e"])
    }

    @Test
    fun readsAnXapkManifest() {
        val text = """{"package_name":"com.foo","split_apks":[{"file":"com.foo.apk","id":"base"}]}"""
        val m = MiniJson.parse(text) as Map<*, *>
        assertEquals("com.foo", m["package_name"])
        val first = (m["split_apks"] as List<*>)[0] as Map<*, *>
        assertEquals("com.foo.apk", first["file"])
    }

    @Test
    fun emptyContainersAndBadInput() {
        assertEquals(emptyMap<String, Any?>(), MiniJson.parse("{}"))
        assertEquals(emptyList<Any?>(), MiniJson.parse("[]"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyTextIsAnError() {
        MiniJson.parse("")
    }
}
