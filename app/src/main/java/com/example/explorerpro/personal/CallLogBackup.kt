// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.personal

import android.content.ContentValues
import android.content.Context
import android.provider.CallLog
import java.io.File

/** The call log as CSV: number, date (ms), duration (s), type (1 in, 2 out, 3 missed, ...), name. */
object CallLogBackup {

    private val COLUMNS = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.DURATION, CallLog.Calls.TYPE, CallLog.Calls.CACHED_NAME)

    fun export(context: Context, file: File): Int {
        val rows = ArrayList<List<String>>()
        context.contentResolver.query(CallLog.Calls.CONTENT_URI, COLUMNS, null, null, "${CallLog.Calls.DATE} ASC")?.use { c ->
            while (c.moveToNext()) {
                rows.add(
                    listOf(
                        c.getString(0).orEmpty(),
                        c.getLong(1).toString(),
                        c.getLong(2).toString(),
                        c.getInt(3).toString(),
                        c.getString(4).orEmpty(),
                    )
                )
            }
        }
        file.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write(PersonalData.csvLine(listOf("number", "date", "duration", "type", "name")) + "\n")
            rows.forEach { w.write(PersonalData.csvLine(it) + "\n") }
        }
        return rows.size
    }

    /** Adds the calls that are not in the call log yet; the same number, time and type is never added twice. */
    fun restore(context: Context, file: File): Int {
        val rows = PersonalData.parseCsv(file.readText(Charsets.UTF_8)).drop(1)
        val known = HashSet<String>()
        context.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE), null, null, null)?.use { c ->
            while (c.moveToNext()) known.add(PersonalData.callKey(c.getString(0).orEmpty(), c.getLong(1), c.getInt(2)))
        }
        var added = 0
        for (r in rows) {
            if (r.size < 4) continue
            val date = r[1].toLongOrNull() ?: continue
            val duration = r[2].toLongOrNull() ?: 0L
            val type = r[3].toIntOrNull() ?: continue
            if (!known.add(PersonalData.callKey(r[0], date, type))) continue
            val values = ContentValues().apply {
                put(CallLog.Calls.NUMBER, r[0])
                put(CallLog.Calls.DATE, date)
                put(CallLog.Calls.DURATION, duration)
                put(CallLog.Calls.TYPE, type)
                put(CallLog.Calls.NEW, 0)
                put(CallLog.Calls.CACHED_NAME, r.getOrNull(4)?.takeIf { it.isNotBlank() })
            }
            context.contentResolver.insert(CallLog.Calls.CONTENT_URI, values)
            added++
        }
        return added
    }
}
