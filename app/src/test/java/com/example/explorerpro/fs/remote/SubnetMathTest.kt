// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubnetMathTest {

    @Test
    fun parsesAndFormatsAddresses() {
        assertEquals(3232235818L, SubnetMath.toLong("192.168.1.42"))
        assertEquals("192.168.1.42", SubnetMath.toAddress(3232235818L))
        assertNull(SubnetMath.toLong("300.1.1.1"))
        assertNull(SubnetMath.toLong("not an address"))
    }

    @Test
    fun aSlash24HasTwoHundredFiftyThreeOtherHosts() {
        val hosts = SubnetMath.hostsAround("192.168.1.42", 24)
        assertEquals(253, hosts.size)
        assertTrue("192.168.1.1" in hosts)
        assertTrue("192.168.1.254" in hosts)
        assertFalse("192.168.1.42" in hosts)
        assertFalse("192.168.1.0" in hosts)
        assertFalse("192.168.1.255" in hosts)
    }

    @Test
    fun aWiderNetworkIsNarrowedToTheSlash24AroundThePhone() {
        val hosts = SubnetMath.hostsAround("10.20.30.40", 16)
        assertEquals(253, hosts.size)
        assertTrue(hosts.all { it.startsWith("10.20.30.") })
    }
}
