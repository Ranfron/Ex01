// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.personal

import android.content.ContentValues
import android.content.Context
import android.provider.Telephony
import java.io.File
import java.io.IOException

/**
 * Text messages as CSV: address, date (ms), date sent, type (1 in, 2 out, ...), read, body. MMS (pictures) are not included.
 * Only the default SMS app may write to the messages database, so restore needs ExplorerPro to be the default first.
 */
object SmsBackup {

    private val COLUMNS = arrayOf(
        Telephony.Sms.ADDRESS,
        Telephony.Sms.DATE,
        Telephony.Sms.DATE_SENT,
        Telephony.Sms.TYPE,
        Telephony.Sms.READ,
        Telephony.Sms.BODY,
    )

    fun export(context: Context, file: File): Int {
        var count = 0
        file.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write(PersonalData.csvLine(listOf("address", "date", "date_sent", "type", "read", "body")) + "\n")
            context.contentResolver.query(Telephony.Sms.CONTENT_URI, COLUMNS, null, null, "${Telephony.Sms.DATE} ASC")?.use { c ->
                while (c.moveToNext()) {
                    w.write(
                        PersonalData.csvLine(
                            listOf(
                                c.getString(0).orEmpty(),
                                c.getLong(1).toString(),
                                c.getLong(2).toString(),
                                c.getInt(3).toString(),
                                c.getInt(4).toString(),
                                c.getString(5).orEmpty(),
                            )
                        ) + "\n"
                    )
                    count++
                }
            }
        }
        return count
    }

    fun isDefault(context: Context): Boolean = Telephony.Sms.getDefaultSmsPackage(context) == context.packageName

    /** Adds the messages that are not in the messages database yet. Throws when ExplorerPro is not the default SMS app. */
    fun restore(context: Context, file: File): Int {
        if (!isDefault(context)) throw IOException("ExplorerPro must be the default SMS app to write messages")
        val rows = PersonalData.parseCsv(file.readText(Charsets.UTF_8)).drop(1)
        val known = HashSet<String>()
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.BODY),
            null,
            null,
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                known.add(PersonalData.smsKey(c.getString(0).orEmpty(), c.getLong(1), c.getInt(2), c.getString(3).orEmpty()))
            }
        }
        var added = 0
        for (r in rows) {
            if (r.size < 6) continue
            val date = r[1].toLongOrNull() ?: continue
            val type = r[3].toIntOrNull() ?: continue
            if (!known.add(PersonalData.smsKey(r[0], date, type, r[5]))) continue
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, r[0])
                put(Telephony.Sms.DATE, date)
                put(Telephony.Sms.DATE_SENT, r[2].toLongOrNull() ?: date)
                put(Telephony.Sms.TYPE, type)
                put(Telephony.Sms.READ, if (r[4] == "1") 1 else 0)
                put(Telephony.Sms.SEEN, 1)
                put(Telephony.Sms.BODY, r[5])
            }
            val target = when (type) {
                Telephony.Sms.MESSAGE_TYPE_INBOX -> Telephony.Sms.Inbox.CONTENT_URI
                Telephony.Sms.MESSAGE_TYPE_SENT -> Telephony.Sms.Sent.CONTENT_URI
                else -> Telephony.Sms.CONTENT_URI
            }
            try {
                context.contentResolver.insert(target, values)
            } catch (e: SecurityException) {
                throw IOException("Android refused to write the messages. Make ExplorerPro the default SMS app and try again.", e)
            }
            added++
        }
        return added
    }
}
