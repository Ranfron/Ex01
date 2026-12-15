// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** PKCE (RFC 7636): a random secret that stays in the app, and the SHA-256 of it that is sent with the sign-in request. */
object Pkce {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    /** A random secret of 64 characters from the unreserved set, which RFC 7636 allows (43 to 128 characters). */
    fun verifier(random: SecureRandom = SecureRandom()): String =
        String(CharArray(64) { ALPHABET[random.nextInt(ALPHABET.length)] })

    /** The S256 challenge: base64url of the SHA-256 of the verifier, without padding. */
    fun challenge(verifier: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
}
