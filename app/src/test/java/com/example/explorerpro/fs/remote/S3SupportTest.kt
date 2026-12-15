// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class S3SupportTest {

    private fun profile(host: String, port: Int = 443, share: String, base: String = "/") =
        RemoteProfile(name = "t", protocol = Protocol.S3, host = host, port = port, user = "k", password = "s", share = share, basePath = base)

    @Test
    fun amazonUsesTheVirtualHostedStyleAndReadsTheRegionFromTheAddress() {
        val c = S3Config.from(profile("s3.eu-west-1.amazonaws.com", share = "my-bucket", base = "/backup/"))
        assertEquals("https", c.scheme)
        assertEquals("eu-west-1", c.region)
        assertEquals("my-bucket", c.bucket)
        assertEquals("backup", c.prefix)
        assertTrue(c.virtualHosted)
        assertEquals("my-bucket.s3.eu-west-1.amazonaws.com", c.requestHost)
        assertEquals("/a%20b.txt", c.canonicalUri("a b.txt"))
        assertEquals("/", c.canonicalUri(""))
        assertEquals("backup/x/y", c.keyOf("/x/y"))
        assertEquals("backup", c.keyOf("/"))
        assertEquals("/x/y", c.pathOf("backup/x/y"))
    }

    @Test
    fun aPlainHttpEndpointWithABucketAndRegion() {
        val c = S3Config.from(profile("http://minio.local:9000", share = "data@eu-central-1"))
        assertEquals("http", c.scheme)
        assertEquals("minio.local:9000", c.hostHeader)
        assertEquals("data", c.bucket)
        assertEquals("eu-central-1", c.region)
        assertFalse(c.virtualHosted)
        assertEquals("minio.local:9000", c.requestHost)
        assertEquals("/data/k/a%20b", c.canonicalUri("k/a b"))
        assertEquals("/data", c.canonicalUri(""))
    }

    @Test
    fun portsAndRegionsOfOtherProviders() {
        assertEquals("nas.lan", S3Config.from(profile("http://nas.lan", share = "b")).hostHeader)
        assertEquals("r2.example.com:8443", S3Config.from(profile("r2.example.com:8443", share = "b")).hostHeader)
        assertEquals("us-west-1", S3Config.from(profile("s3.us-west-1.wasabisys.com", share = "b")).region)
        assertEquals("us-west-004", S3Config.from(profile("s3.us-west-004.backblazeb2.com", share = "b")).region)
        assertEquals("ap-south-1", S3Config.from(profile("s3.dualstack.ap-south-1.amazonaws.com", share = "b")).region)
        assertEquals("storage.example.com", S3Config.from(profile("https://storage.example.com/", share = "b")).hostHeader)
    }

    @Test
    fun aBucketNameWithDotsUsesThePathStyleAndTheDefaultRegion() {
        val c = S3Config.from(profile("s3.amazonaws.com", share = "my.bucket"))
        assertFalse(c.virtualHosted)
        assertEquals("us-east-1", c.region)
    }

    @Test
    fun readsAListingPage() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
<ListBucketResult xmlns="http://s3.amazonaws.com/doc/2006-03-01/"><Name>b</Name><Prefix>photos/</Prefix><KeyCount>3</KeyCount><MaxKeys>1000</MaxKeys><Delimiter>/</Delimiter><IsTruncated>true</IsTruncated><NextContinuationToken>tok&amp;1</NextContinuationToken>
<Contents><Key>photos/a &amp; b.jpg</Key><LastModified>2023-05-01T12:34:56.000Z</LastModified><ETag>"x"</ETag><Size>1234</Size><StorageClass>STANDARD</StorageClass></Contents>
<Contents><Key>photos/</Key><LastModified>2023-05-01T12:00:00.000Z</LastModified><Size>0</Size></Contents>
<CommonPrefixes><Prefix>photos/2022/</Prefix></CommonPrefixes></ListBucketResult>"""
        val page = S3Xml.parseList(xml)
        assertEquals(2, page.objects.size)
        assertEquals("photos/a & b.jpg", page.objects[0].key)
        assertEquals(1234L, page.objects[0].size)
        assertEquals(1682944496000L, page.objects[0].modified)
        assertEquals("photos/", page.objects[1].key)
        assertEquals(listOf("photos/2022/"), page.prefixes)
        assertEquals("tok&1", page.next)
    }

    @Test
    fun aLastPageHasNoNextToken() {
        val page = S3Xml.parseList("<ListBucketResult><IsTruncated>false</IsTruncated></ListBucketResult>")
        assertNull(page.next)
        assertTrue(page.objects.isEmpty())
        assertTrue(page.prefixes.isEmpty())
    }

    @Test
    fun anErrorAnswerIsReadable() {
        val xml = "<Error><Code>AccessDenied</Code><Message>Access Denied</Message><RequestId>x</RequestId></Error>"
        assertEquals("AccessDenied: Access Denied", S3Xml.errorMessage(xml))
        assertNull(S3Xml.errorMessage("<ListBucketResult/>"))
    }
}
