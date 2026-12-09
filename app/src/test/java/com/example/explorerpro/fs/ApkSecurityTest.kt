// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkSecurityTest {

    @Test
    fun fingerprintMatchesSha256OfAbc() {
        assertEquals(
            "BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD",
            ApkSecurity.fingerprint("abc".toByteArray())
        )
    }

    @Test
    fun sensitivePermissionsAreFound() {
        assertTrue(ApkSecurity.isSensitive("android.permission.CAMERA"))
        assertTrue(ApkSecurity.isSensitive("com.vendor.READ_SMS"))
        assertFalse(ApkSecurity.isSensitive("android.permission.INTERNET"))
    }

    @Test
    fun sensitiveListShowsShortNamesOnly() {
        val perms = listOf("android.permission.INTERNET", "android.permission.CAMERA", "android.permission.READ_SMS")
        assertEquals(listOf("CAMERA", "READ_SMS"), ApkSecurity.sensitiveOf(perms))
    }
}
