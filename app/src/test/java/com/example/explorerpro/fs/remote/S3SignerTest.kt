// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import org.junit.Assert.assertEquals
import org.junit.Test

/** The first two tests are the examples of the AWS documentation ("Signature Calculations for the Authorization Header"). */
class S3SignerTest {

    private val access = "AKIAIOSFODNN7EXAMPLE"
    private val secret = "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY"
    private val empty = S3Signer.EMPTY_SHA256

    @Test
    fun getObjectMatchesTheAwsExample() {
        val header = S3Signer.authorization(
            "GET", "/test.txt", emptyMap(),
            mapOf("host" to "examplebucket.s3.amazonaws.com", "range" to "bytes=0-9", "x-amz-content-sha256" to empty, "x-amz-date" to "20130524T000000Z"),
            empty, access, secret, "us-east-1", "20130524T000000Z"
        )
        assertEquals(
            "AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request," +
                "SignedHeaders=host;range;x-amz-content-sha256;x-amz-date," +
                "Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41",
            header
        )
    }

    @Test
    fun listObjectsMatchesTheAwsExample() {
        val header = S3Signer.authorization(
            "GET", "/", mapOf("max-keys" to "2", "prefix" to "J"),
            mapOf("host" to "examplebucket.s3.amazonaws.com", "x-amz-content-sha256" to empty, "x-amz-date" to "20130524T000000Z"),
            empty, access, secret, "us-east-1", "20130524T000000Z"
        )
        assertEquals(
            "AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request," +
                "SignedHeaders=host;x-amz-content-sha256;x-amz-date," +
                "Signature=34b48302e7b5fa45bde8084f4b7868a86f0a534bc59db6670ed5711ef69dc6f7",
            header
        )
    }

    @Test
    fun encodingKeepsOnlyTheUnreservedCharacters() {
        assertEquals("a%20b%2Fc~d%2Ae", S3Signer.encode("a b/c~d*e"))
        assertEquals("a%20b/c", S3Signer.encode("a b/c", keepSlash = true))
        assertEquals("%C3%A9", S3Signer.encode("\u00e9"))
    }

    @Test
    fun theQueryIsEncodedAndSorted() {
        assertEquals("list-type=2&prefix=a%20b", S3Signer.canonicalQuery(mapOf("prefix" to "a b", "list-type" to "2")))
    }

    @Test
    fun theHashOfNothingIsTheKnownConstant() {
        assertEquals(S3Signer.EMPTY_SHA256, S3Signer.sha256Hex(ByteArray(0)))
    }
}
