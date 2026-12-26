// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.personal

import android.app.Service
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.provider.Telephony

/*
 * Android lists an app as a possible default SMS app only when it has these parts. They are used only while ExplorerPro is
 * the default for a restore: then incoming messages are kept in the inbox, so none are lost. Otherwise they are idle.
 */

/** Incoming text messages, delivered only to the default SMS app. */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        for (sms in Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return) {
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, sms.originatingAddress.orEmpty())
                put(Telephony.Sms.BODY, sms.messageBody.orEmpty())
                put(Telephony.Sms.DATE, sms.timestampMillis)
                put(Telephony.Sms.DATE_SENT, sms.timestampMillis)
                put(Telephony.Sms.READ, 0)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX)
            }
            runCatching { context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values) }
        }
    }
}

/** Incoming MMS notifications. Pictures are not supported; the part is here so the app can be the default. */
class MmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}

/** "Respond via message" from a phone call. Not supported here; the service stops at once. */
class RespondViaMessageService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
