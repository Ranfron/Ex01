// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.example.explorerpro.fs.VaultKeys
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The vault keys, held by the Android Keystore. The vault password is 32 random bytes, kept in [dir]/key.bin sealed by an
 * AES key that never leaves the Keystore (in secure hardware on most phones). So the files of the vault are useless when
 * copied off the phone. The key does not ask for a fingerprint or PIN itself: that would destroy it, and the whole vault with
 * it, the day the phone's screen lock is changed. The vault screen asks for the screen lock instead.
 */
class KeystoreVaultKeys(private val dir: File) : VaultKeys {

    private val store: KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(): SecretKey {
        if (!store.containsAlias(ALIAS)) {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generator.generateKey()
        }
        return (store.getEntry(ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
    }

    override fun seal(bytes: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key()) // the Keystore picks a fresh random IV
        return cipher.iv + cipher.doFinal(bytes)
    }

    override fun unseal(sealed: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, sealed.copyOfRange(0, IV_BYTES)))
        return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
    }

    override fun password(): CharArray {
        val file = File(dir, KEY_FILE)
        if (file.isFile) return String(unseal(file.readBytes()), Charsets.UTF_8).toCharArray()
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val text = raw.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        dir.mkdirs()
        file.writeBytes(seal(text.toByteArray(Charsets.UTF_8)))
        return text.toCharArray()
    }

    private companion object {
        const val ALIAS = "explorerpro_vault"
        const val KEY_FILE = "key.bin"
        const val IV_BYTES = 12
    }
}
