// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.security.MessageDigest

/** APK facts that need no Android code to work out: certificate fingerprints and the sensitive permissions. */
object ApkSecurity {

    /** Permissions that reach private data or act on the phone. Matched on the last part of the name. */
    private val SENSITIVE = setOf(
        "CAMERA", "RECORD_AUDIO", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
        "READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS", "READ_CALL_LOG", "WRITE_CALL_LOG", "CALL_PHONE",
        "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "ANSWER_PHONE_CALLS", "PROCESS_OUTGOING_CALLS",
        "READ_SMS", "SEND_SMS", "RECEIVE_SMS", "RECEIVE_MMS", "BODY_SENSORS", "ACTIVITY_RECOGNITION",
        "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE",
        "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO",
        "REQUEST_INSTALL_PACKAGES", "SYSTEM_ALERT_WINDOW", "BIND_DEVICE_ADMIN", "BIND_ACCESSIBILITY_SERVICE",
        "PACKAGE_USAGE_STATS"
    )

    fun shortName(permission: String): String = permission.substringAfterLast('.')

    fun isSensitive(permission: String): Boolean = shortName(permission) in SENSITIVE

    fun sensitiveOf(permissions: List<String>): List<String> =
        permissions.filter { isSensitive(it) }.map { shortName(it) }

    /** SHA-256 of a signing certificate, in the form apksigner prints it: "BA:78:16:..." in upper case. */
    fun fingerprint(certificate: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(certificate)
            .joinToString(":") { String.format("%02X", it.toInt() and 0xFF) }
}
