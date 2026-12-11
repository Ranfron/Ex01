// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

class FontMetadataTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** A tiny TrueType file that has only a "name" table, with every name stored as Windows UTF-16. */
    private fun fontWithNames(names: List<Pair<Int, String>>): ByteArray {
        val storage = ByteArrayOutputStream()
        val recordBytes = ByteArrayOutputStream()
        val rec = DataOutputStream(recordBytes)
        for ((id, text) in names) {
            val bytes = text.toByteArray(Charsets.UTF_16BE)
            rec.writeShort(3) // platform: Windows
            rec.writeShort(1) // encoding: Unicode
            rec.writeShort(0x0409) // language: English (US)
            rec.writeShort(id)
            rec.writeShort(bytes.size)
            rec.writeShort(storage.size())
            storage.write(bytes)
        }
        val tableBytes = ByteArrayOutputStream()
        val table = DataOutputStream(tableBytes)
        table.writeShort(0) // format
        table.writeShort(names.size)
        table.writeShort(6 + 12 * names.size) // where the strings start
        table.write(recordBytes.toByteArray())
        table.write(storage.toByteArray())
        val nameTable = tableBytes.toByteArray()

        val out = ByteArrayOutputStream()
        val d = DataOutputStream(out)
        d.writeInt(0x00010000) // TrueType
        d.writeShort(1) // one table
        d.writeShort(0)
        d.writeShort(0)
        d.writeShort(0)
        d.writeInt(0x6e616d65) // "name"
        d.writeInt(0) // checksum
        d.writeInt(28) // offset of the table: right after the directory
        d.writeInt(nameTable.size)
        d.write(nameTable)
        return out.toByteArray()
    }

    private fun fileOf(bytes: ByteArray): File {
        val f = tmp.newFile("font.ttf")
        f.writeBytes(bytes)
        return f
    }

    @Test
    fun readsTheNamesOfAFont() {
        val font = fileOf(fontWithNames(listOf(1 to "Test Sans", 2 to "Bold", 4 to "Test Sans Bold", 6 to "TestSans-Bold")))
        val meta = FontMetadataReader.read(font)
        assertEquals(FontMetadata.Format.TTF, meta.format)
        assertEquals("Test Sans", meta.familyName)
        assertEquals("Bold", meta.styleName)
        assertEquals("Test Sans Bold", meta.fullName)
        assertEquals("TestSans-Bold", meta.postScriptName)
        assertEquals("Test Sans Bold", meta.preferredName)
        assertNull(meta.collectionFaces)
    }

    @Test
    fun theTypographicFamilyWinsOverTheLegacyOne() {
        val font = fileOf(fontWithNames(listOf(1 to "Legacy Family", 16 to "Modern Family")))
        assertEquals("Modern Family", FontMetadataReader.read(font).familyName)
    }

    @Test(expected = IOException::class)
    fun aFileThatIsNotAFontIsRefused() {
        FontMetadataReader.read(fileOf(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14)))
    }

    @Test(expected = IOException::class)
    fun aCutShortFontIsRefused() {
        FontMetadataReader.read(fileOf(byteArrayOf(0, 1, 0, 0)))
    }
}
