// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.apk

import android.content.Context
import com.example.explorerpro.util.KeystoreVaultKeys
import java.io.File
import java.security.SecureRandom

/**
 * ExplorerPro's own APK signing key, made on first use in the app's private folder. The key file's password is kept
 * encrypted with the Android Keystore, so it is never stored in clear text.
 */
object ApkKeyStore {

    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789"

    private fun dir(context: Context): File = File(context.filesDir, "apk-sign").apply { mkdirs() }

    fun get(context: Context): ApkSigningKey.Material {
        val dir = dir(context)
        val keys = KeystoreVaultKeys(dir)
        val passFile = File(dir, "pass.bin")
        val keyFile = File(dir, "key.p12")
        val password = if (passFile.isFile) {
            String(keys.unseal(passFile.readBytes()), Charsets.UTF_8).toCharArray()
        } else {
            val random = SecureRandom()
            val fresh = CharArray(24) { ALPHABET[random.nextInt(ALPHABET.length)] }
            passFile.writeBytes(keys.seal(String(fresh).toByteArray(Charsets.UTF_8)))
            fresh
        }
        return ApkSigningKey.load(keyFile, password) ?: ApkSigningKey.create(keyFile, password)
    }
}
