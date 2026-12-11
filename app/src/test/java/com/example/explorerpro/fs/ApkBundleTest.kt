// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ApkBundleTest {

    private fun part(name: String, pkg: String? = null, baseHint: String? = null) =
        ApkBundle.classify("splits/$name", 1000L, pkg, baseHint)

    private fun bundle(vararg names: String) =
        ApkBundle(ApkBundle.Format.APKS, File("app.apks"), names.map { ApkBundle.classify(it, 1000L) })

    @Test
    fun installedSplitNamesAreSortedIntoKinds() {
        assertEquals(ApkBundle.Kind.BASE, part("base.apk").kind)
        val abi = part("split_config.arm64_v8a.apk")
        assertEquals(ApkBundle.Kind.ABI, abi.kind)
        assertEquals("arm64_v8a", abi.qualifier)
        assertEquals("base", abi.owner)
        assertEquals(ApkBundle.Kind.DENSITY, part("split_config.xxhdpi.apk").kind)
        assertEquals(ApkBundle.Kind.LANGUAGE, part("split_config.hi.apk").kind)
        val feature = part("split_feature.config.xxhdpi.apk")
        assertEquals(ApkBundle.Kind.DENSITY, feature.kind)
        assertEquals("feature", feature.owner)
        assertEquals(ApkBundle.Kind.FEATURE, part("split_feature.apk").kind)
    }

    @Test
    fun bundletoolAndXapkNamesAreSortedToo() {
        assertEquals(ApkBundle.Kind.BASE, part("base-master.apk").kind)
        val abi = part("base-arm64_v8a.apk")
        assertEquals(ApkBundle.Kind.ABI, abi.kind)
        assertEquals("base", abi.owner)
        assertEquals(ApkBundle.Kind.FEATURE, part("feature-master.apk").kind)
        assertEquals(ApkBundle.Kind.BASE, part("com.foo.app.apk", pkg = "com.foo.app").kind)
        assertEquals(ApkBundle.Kind.LANGUAGE, part("config.en.apk").kind)
        assertEquals(ApkBundle.Kind.BASE, part("odd.apk", baseHint = "odd.apk").kind)
    }

    @Test
    fun qualifiersAreRecognised() {
        assertEquals(ApkBundle.Kind.ABI, ApkBundle.kindOf("arm64-v8a"))
        assertEquals(ApkBundle.Kind.DENSITY, ApkBundle.kindOf("xxhdpi"))
        assertEquals(ApkBundle.Kind.LANGUAGE, ApkBundle.kindOf("en"))
        assertEquals(ApkBundle.Kind.LANGUAGE, ApkBundle.kindOf("b+sr+Latn"))
        assertEquals(ApkBundle.Kind.OTHER, ApkBundle.kindOf("weird_name"))
        assertTrue(ApkBundle.langMatches("hi", listOf("hi_in")))
        assertTrue(ApkBundle.langMatches("b+sr+Latn", listOf("sr_latn")))
        assertFalse(ApkBundle.langMatches("en", listOf("hi_in")))
    }

    @Test
    fun selectsThePartsOnePhoneNeeds() {
        val b = bundle(
            "base.apk", "split_config.arm64_v8a.apk", "split_config.x86.apk",
            "split_config.hdpi.apk", "split_config.xxhdpi.apk", "split_config.xxxhdpi.apk",
            "split_config.en.apk", "split_config.hi.apk", "split_config.fr.apk"
        )
        val device = ApkBundle.Device(listOf("arm64-v8a", "armeabi-v7a"), 420, listOf("hi-IN"))
        assertEquals(
            setOf("base.apk", "split_config.arm64_v8a.apk", "split_config.xxhdpi.apk", "split_config.hi.apk"),
            b.select(device)
        )
    }

    @Test
    fun aVeryDensePhoneGetsTheBiggestDensityAndAnUnmatchedLanguageKeepsAll() {
        val b = bundle("base.apk", "split_config.hdpi.apk", "split_config.xxhdpi.apk", "split_config.en.apk", "split_config.hi.apk")
        val device = ApkBundle.Device(listOf("arm64-v8a"), 800, listOf("de-DE"))
        val chosen = b.select(device)
        assertTrue("split_config.xxhdpi.apk" in chosen)
        assertFalse("split_config.hdpi.apk" in chosen)
        assertTrue("split_config.en.apk" in chosen && "split_config.hi.apk" in chosen)
    }

    @Test
    fun aMissingCpuPartIsAnError() {
        val b = bundle("base.apk", "split_config.x86.apk")
        val device = ApkBundle.Device(listOf("arm64-v8a"), 420, emptyList())
        val issues = b.integrity(device, b.select(device))
        assertEquals(1, issues.size)
        assertEquals(ApkBundle.Problem.NO_ABI, issues[0].problem)
        assertEquals(ApkBundle.Severity.ERROR, issues[0].severity)
        assertEquals("x86", issues[0].have)
        assertEquals("arm64-v8a", issues[0].need)
    }

    @Test
    fun aCompleteSelectionHasNoIssuesAndUntickingPartsRaisesThem() {
        val b = bundle("base.apk", "split_config.arm64_v8a.apk", "split_config.xxhdpi.apk", "split_config.en.apk")
        val device = ApkBundle.Device(listOf("arm64-v8a"), 420, listOf("en-US"))
        assertTrue(b.integrity(device, b.select(device)).isEmpty())
        val onlyBase = b.integrity(device, setOf("base.apk"))
        assertTrue(onlyBase.any { it.problem == ApkBundle.Problem.ABI_NOT_SELECTED })
        assertTrue(onlyBase.any { it.problem == ApkBundle.Problem.NO_DENSITY })
        assertTrue(onlyBase.any { it.problem == ApkBundle.Problem.NO_LANGUAGE })
    }

    @Test
    fun bundleNamesAreRecognisedInAnyCase() {
        assertTrue(ApkBundle.isBundleName("game.apks"))
        assertTrue(ApkBundle.isBundleName("GAME.XAPK"))
        assertTrue(ApkBundle.isBundleName("app.apkm"))
        assertFalse(ApkBundle.isBundleName("app.apk"))
        assertFalse(ApkBundle.isBundleName("app.zip"))
    }
}
