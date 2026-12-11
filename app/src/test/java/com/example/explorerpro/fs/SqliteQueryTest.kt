// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SqliteQueryTest {

    @Test
    fun identifiersAreQuotedAndInnerQuotesDoubled() {
        assertEquals("\"users\"", SqliteQuery.quote("users"))
        assertEquals("\"we\"\"ird\"", SqliteQuery.quote("we\"ird"))
    }

    @Test
    fun oneReadStatementIsAccepted() {
        assertTrue(SqliteQuery.isSingleReadStatement("SELECT * FROM t"))
        assertTrue(SqliteQuery.isSingleReadStatement("  select 1;  "))
        assertTrue(SqliteQuery.isSingleReadStatement("WITH x AS (SELECT 1) SELECT * FROM x"))
        assertTrue(SqliteQuery.isSingleReadStatement("PRAGMA table_info(t)"))
    }

    @Test
    fun writesAndSecondStatementsAreRefused() {
        assertFalse(SqliteQuery.isSingleReadStatement("DELETE FROM t"))
        assertFalse(SqliteQuery.isSingleReadStatement("UPDATE t SET a = 1"))
        assertFalse(SqliteQuery.isSingleReadStatement("SELECT 1; DROP TABLE t"))
        assertFalse(SqliteQuery.isSingleReadStatement(""))
        assertFalse(SqliteQuery.isSingleReadStatement("   "))
    }
}
