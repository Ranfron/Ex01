// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.util

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Fingerprint or face to open the vault (ported from Wize's vault unlock). The gate uses a keystore key that needs a strong
 * biometric for each use; it is made when the person turns the unlock on, and it is lost when the enrolled biometrics change.
 * The PIN, pattern or password stays as the fallback. The vault's own keys are unchanged: this is the gate in front of them.
 */
object VaultBiometric {

    private const val ALIAS = "explorerpro_vault_bio"
    private const val PREFS = "vault_biometric"
    private const val KEY_ON = "on"

    fun available(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, false) && keyExists()

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun keyExists(): Boolean = keyStore().containsAlias(ALIAS)

    private fun createKey() {
        val builder = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        }
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(builder.build())
            generateKey()
        }
    }

    /** A cipher for the prompt to unlock: it can be used only after a strong biometric check. */
    private fun cipher(): Cipher {
        val key = keyStore().getKey(ALIAS, null) as? SecretKey ?: throw IllegalStateException("No biometric key")
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key) }
    }

    /** Shows the prompt. [onError] gets true when the biometrics changed (the key is gone), false for any other failure. */
    private fun prompt(
        activity: FragmentActivity,
        title: String,
        negative: String,
        onCipher: () -> Unit,
        onError: (invalidated: Boolean) -> Unit,
    ) {
        val cipher = try {
            cipher()
        } catch (e: KeyPermanentlyInvalidatedException) {
            disable(activity)
            onError(true)
            return
        } catch (e: Exception) {
            onError(false)
            return
        }
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (result.cryptoObject?.cipher != null) onCipher() else onError(false)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onError(false)
            }
        }
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setNegativeButtonText(negative)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
            .authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    /** Turns the unlock on after one successful check. [onDone] gets true when it is on now. */
    fun enable(activity: FragmentActivity, title: String, negative: String, onDone: (Boolean) -> Unit) {
        if (!keyExists()) createKey()
        prompt(
            activity,
            title,
            negative,
            onCipher = {
                activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, true).apply()
                onDone(true)
            },
            onError = { onDone(false) },
        )
    }

    /** Opens the vault with a biometric. Any failure (cancel, lockout, no match) goes to [onFallback] (true when the keys changed). */
    fun unlock(
        activity: FragmentActivity,
        title: String,
        negative: String,
        onUnlocked: () -> Unit,
        onFallback: (invalidated: Boolean) -> Unit,
    ) {
        prompt(activity, title, negative, onCipher = onUnlocked, onError = onFallback)
    }

    fun disable(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, false).apply()
        runCatching { keyStore().deleteEntry(ALIAS) }
    }
}
