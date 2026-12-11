// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/**
 * Helpers for the SQLite viewer. The database is always opened read-only, so the checks here are a second layer:
 * they keep the query box to one read statement and make table names safe to put into SQL.
 */
object SqliteQuery {

    private val readStatements = setOf("SELECT", "WITH", "PRAGMA", "EXPLAIN")

    /** A SQL identifier in double quotes, with inner double quotes doubled. Table names may contain anything. */
    fun quote(identifier: String): String = "\"" + identifier.replace("\"", "\"\"") + "\""

    /**
     * True when [sql] is exactly one read statement: it starts with SELECT, WITH, PRAGMA or EXPLAIN and holds no second
     * statement (one trailing ';' is allowed). A ';' inside quoted text is refused as well, which is a safe mistake.
     */
    fun isSingleReadStatement(sql: String): Boolean {
        val body = sql.trim().removeSuffix(";").trimEnd()
        if (body.isEmpty() || body.contains(';')) return false
        return body.takeWhile { it.isLetter() }.uppercase() in readStatements
    }
}
