// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UnixOwnerTest {

    @Test
    fun theStatCommandQuotesThePath() {
        assertEquals("stat -c '%U:%G %C' '/data/my app'", UnixOwner.statCommand("/data/my app"))
    }

    @Test
    fun readsOwnerGroupAndContext() {
        val info = UnixOwner.parse("u0_a123:media_rw u:object_r:media_rw_data_file:s0\n")
        assertEquals("u0_a123:media_rw", info?.owner)
        assertEquals("u:object_r:media_rw_data_file:s0", info?.context)
        assertEquals("?", UnixOwner.parse("root:root ?")?.context)
    }

    @Test
    fun textThatIsNotTheOutputIsRefused() {
        assertNull(UnixOwner.parse(""))
        assertNull(UnixOwner.parse("root"))
        assertNull(UnixOwner.parse("root:root"))
        assertNull(UnixOwner.parse("root:root u:r:x:s0 extra"))
    }

    @Test
    fun onlyPlainNamesAndNumbersAreAnOwner() {
        for (ok in listOf("root", "root:root", "u0_a123:media_rw", "1000:1000", "my-user.1")) assertTrue(ok, UnixOwner.isValidOwner(ok))
        for (bad in listOf("", "a b", "root;reboot", ":x", "a:b:c", "a:", "\$(id)", "a`b")) assertFalse(bad, UnixOwner.isValidOwner(bad))
    }

    @Test
    fun theChownCommandQuotesThePathAndRefusesABadOwner() {
        assertEquals("chown root:root '/a b'", UnixOwner.chownCommand("/a b", "root:root", false))
        assertEquals("chown -R 1000:1000 '/dir'", UnixOwner.chownCommand("/dir", "1000:1000", true))
        val refused = try {
            UnixOwner.chownCommand("/x", "a;b", false)
            false
        } catch (e: IllegalArgumentException) {
            true
        }
        assertTrue(refused)
    }
}
