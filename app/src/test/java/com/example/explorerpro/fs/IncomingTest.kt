// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingTest {

    @Test
    fun aSenderCannotChooseWhereItsFileLands() {
        assertEquals("evil.so", Incoming.safeName("../../lib/evil.so", "f"))
        assertEquals("b.txt", Incoming.safeName("a\\b.txt", "f"))
        assertEquals("f", Incoming.safeName("..", "f"))
        assertEquals("f", Incoming.safeName("dir/", "f"))
        assertEquals("f", Incoming.safeName(null, "f"))
        assertEquals("a_b_.txt", Incoming.safeName("a:b?.txt", "f"))
    }

    @Test
    fun longNamesAreCutButKeepTheirExtension() {
        val name = Incoming.safeName("क".repeat(200) + ".pdf", "f")
        assertTrue(name.toByteArray(Charsets.UTF_8).size <= 240)
        assertTrue(name.endsWith(".pdf"))
    }

    @Test
    fun onlySharedStorageCounts() {
        assertTrue(Incoming.onStorage("/storage/emulated/0/a"))
        assertFalse(Incoming.onStorage("/data/data/com.example.explorerpro/shared_prefs/p.xml"))
    }

    @Test
    fun storageProviderIdsBecomePaths() {
        val root = "/storage/emulated/0"
        assertEquals("$root/Download/a.zip", Incoming.documentPath("primary:Download/a.zip", root))
        assertEquals("/storage/1A2B-3C4D", Incoming.documentPath("1A2B-3C4D:", root))
        assertNull(Incoming.documentPath("msf:1234", root))
        assertNull(Incoming.documentPath("nothing", root))
    }

    @Test
    fun typePatterns() {
        assertTrue(Incoming.accepts(listOf("image/*"), "image/png"))
        assertTrue(Incoming.accepts(listOf("*/*"), "*/*"))
        assertFalse(Incoming.accepts(listOf("image/*", "application/pdf"), "text/plain"))
    }
}
