// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.apk

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.File
import java.io.IOException

/**
 * Signs and checks APK files with the AOSP signing library (apksig, the Android-compatible port Wize uses). A signed file is
 * verified again before it is kept; a file that does not verify is removed.
 */
object ApkTools {

    class Failure(message: String, cause: Throwable? = null) : IOException(message, cause)

    class Report(
        val verified: Boolean,
        val v1: Boolean,
        val v2: Boolean,
        val v3: Boolean,
        val signers: List<String>,
        val errors: List<String>,
        val warnings: List<String>,
    )

    /** A name next to [original] for the signed copy: "app-signed.apk", then "app-signed (1).apk", ... not in [taken]. */
    fun outputName(original: String, taken: Collection<String>): String {
        val dot = original.lastIndexOf('.')
        val base = if (dot > 0) original.substring(0, dot) else original
        val ext = if (dot > 0) original.substring(dot) else ""
        var i = 0
        while (true) {
            val candidate = if (i == 0) "$base-signed$ext" else "$base-signed ($i)$ext"
            if (candidate !in taken) return candidate
            i++
        }
    }

    fun sign(input: File, output: File, key: ApkSigningKey.Material): Report {
        if (!input.isFile) throw Failure("File not found")
        try {
            val config = ApkSigner.SignerConfig.Builder("EPROKEY", key.privateKey, key.certificates).build()
            ApkSigner.Builder(listOf(config))
                .setInputApk(input)
                .setOutputApk(output)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .setV4SigningEnabled(false)
                .setCreatedBy("ExplorerPro")
                .build()
                .sign()
        } catch (e: Exception) {
            output.delete()
            throw Failure("Could not sign: ${e.message ?: e.javaClass.simpleName}", e)
        }
        val report = verify(output)
        if (!report.verified) {
            output.delete()
            throw Failure("The signed file did not verify: ${report.errors.firstOrNull().orEmpty()}")
        }
        return report
    }

    fun verify(file: File): Report {
        if (!file.isFile) throw Failure("File not found")
        try {
            val result = ApkVerifier.Builder(file).build().verify()
            return Report(
                verified = result.isVerified,
                v1 = result.isVerifiedUsingV1Scheme,
                v2 = result.isVerifiedUsingV2Scheme,
                v3 = result.isVerifiedUsingV3Scheme,
                signers = result.signerCertificates.map { ApkSigningKey.sha256Hex(it.encoded) }.distinct(),
                errors = result.errors.map { it.toString() },
                warnings = result.warnings.map { it.toString() },
            )
        } catch (e: Exception) {
            throw Failure("Could not read the signatures: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }
}
