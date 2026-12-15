package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JunkFinderTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val quiet = FileOps.NoTicker

    private fun build() {
        val r = folder.root
        File(r, "empty1").mkdirs()
        File(r, "nest/a/b").mkdirs() // a whole tree of empty folders: ONE entry, "nest"
        File(r, "mixed/inner").mkdirs()
        File(r, "mixed/keep.txt").writeText("hi")
        File(r, "mixed/x.tmp").writeText("t")
        File(r, "zero.dat").writeText("")
        File(r, "setup.apk").writeText("apk")
        File(r, ".nomedia").writeText("")
        File(r, "DCIM/.thumbnails").mkdirs()
        File(r, "DCIM/.thumbnails/t1").writeText("zz")
        File(r, "DCIM/pic.jpg").writeText("img")
        File(r, "Android/data/foo").mkdirs()
        File(r, ".hiddenDir/emptyInside").mkdirs()
    }

    private fun found(hidden: Boolean = false) =
        JunkFinder.find(folder.root, hidden, quiet).associate { it.file.relativeTo(folder.root).path to it.kind }

    @Test
    fun eachKindOfJunkIsFound() {
        build()
        val f = found()
        assertEquals(JunkKind.EMPTY_FOLDER, f["empty1"])
        assertEquals(JunkKind.EMPTY_FOLDER, f["mixed/inner"])
        assertEquals(JunkKind.TEMP_FILE, f["mixed/x.tmp"])
        assertEquals(JunkKind.EMPTY_FILE, f["zero.dat"])
        assertEquals(JunkKind.INSTALLER, f["setup.apk"])
        assertEquals(JunkKind.THUMBNAILS, f["DCIM/.thumbnails"])
    }

    @Test
    fun aTreeOfEmptyFoldersIsOneEntryNotMany() {
        build()
        val f = found()
        assertEquals(JunkKind.EMPTY_FOLDER, f["nest"])
        assertTrue(f.keys.none { it.startsWith("nest/") })
    }

    @Test
    fun whatMustNotBeTouchedIsNotListed() {
        build()
        val f = found()
        assertFalse(".nomedia" in f) // empty on purpose
        assertFalse("mixed/keep.txt" in f || "DCIM/pic.jpg" in f)
        assertTrue(f.keys.none { it.startsWith("Android") }) // the apps' own folders
        assertTrue(f.keys.none { it.contains(".hiddenDir") })
        assertFalse("" in f) // the folder that is searched is never itself junk
    }

    @Test
    fun hiddenFoldersAreLookedIntoOnlyOnRequest() {
        build()
        assertTrue(found(hidden = true).containsKey(".hiddenDir"))
    }
}
