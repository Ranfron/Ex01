// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestOriginTest {

    @Test
    fun ourOwnPageAndProgramsPass() {
        assertTrue(RequestOrigin.isSameSite(null, "192.168.1.5:8080"))
        assertTrue(RequestOrigin.isSameSite("http://192.168.1.5:8080", "192.168.1.5:8080"))
    }

    @Test
    fun otherSitesAreRefused() {
        assertFalse(RequestOrigin.isSameSite("https://evil.example", "192.168.1.5:8080"))
        assertFalse(RequestOrigin.isSameSite("null", "192.168.1.5:8080"))
        assertFalse(RequestOrigin.isSameSite("http://192.168.1.5:8080", null))
    }
}
