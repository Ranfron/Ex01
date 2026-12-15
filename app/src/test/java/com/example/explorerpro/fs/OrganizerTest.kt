package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId
import java.time.ZonedDateTime

class OrganizerTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val utc = ZoneId.of("UTC")

    private val names = { g: TypeGroup ->
        when (g) {
            TypeGroup.IMAGES -> "Images"
            TypeGroup.VIDEOS -> "Videos"
            TypeGroup.AUDIO -> "Audio"
            TypeGroup.DOCUMENTS -> "Documents"
            TypeGroup.ARCHIVES -> "Archives"
            TypeGroup.APPS -> "Apps"
            TypeGroup.OTHER -> "Other"
        }
    }

    private fun make(name: String, year: Int = 2026, month: Int = 3): File = File(folder.root, name).also {
        it.writeText("x")
        it.setLastModified(ZonedDateTime.of(year, month, 5, 12, 0, 0, 0, utc).toInstant().toEpochMilli())
    }

    private fun sample() {
        make("a.jpg"); make("b.PNG", 2025, 12); make("c.mp4"); make("d.mp3"); make("e.pdf"); make("f.txt"); make("g.zip")
        make("h.apk"); make("i.xyz"); make("noext"); make(".hidden.jpg"); make(".nomedia")
        File(folder.root, "subdir").mkdirs()
        File(folder.root, "subdir/inner.jpg").writeText("in")
    }

    private fun plan(by: OrganizeBy, hidden: Boolean = false) = Organizer.plan(folder.root, by, hidden, names, utc)

    @Test
    fun byTypeUsesTheGroupNames() {
        sample()
        val moves = plan(OrganizeBy.TYPE).moves.associate { it.file.name to it.folder }
        assertEquals(
            mapOf(
                "a.jpg" to "Images", "b.PNG" to "Images", "c.mp4" to "Videos", "d.mp3" to "Audio", "e.pdf" to "Documents",
                "f.txt" to "Documents", "g.zip" to "Archives", "h.apk" to "Apps", "i.xyz" to "Other", "noext" to "Other"
            ),
            moves
        )
    }

    @Test
    fun hiddenFilesFoldersAndNomediaStayUnlessHiddenIsOn() {
        sample()
        val moves = plan(OrganizeBy.TYPE).moves.map { it.file.name }
        assertFalse(".hidden.jpg" in moves || ".nomedia" in moves || "subdir" in moves || "inner.jpg" in moves)
        assertTrue(plan(OrganizeBy.TYPE, hidden = true).moves.any { it.file.name == ".hidden.jpg" })
        assertFalse(plan(OrganizeBy.TYPE, hidden = true).moves.any { it.file.name == ".nomedia" })
    }

    @Test
    fun theSummaryCountsFilesPerFolderBiggestFirst() {
        sample()
        val p = plan(OrganizeBy.TYPE)
        assertEquals("Images" to 2, p.folders.first())
        assertEquals(10, p.folders.sumOf { it.second })
    }

    @Test
    fun byMonthAndByExtension() {
        sample()
        val month = plan(OrganizeBy.MONTH).moves.associate { it.file.name to it.folder }
        assertEquals("2026-03", month["a.jpg"])
        assertEquals("2025-12", month["b.PNG"])
        val ext = plan(OrganizeBy.EXTENSION).moves.associate { it.file.name to it.folder }
        assertEquals("JPG", ext["a.jpg"])
        assertEquals("PNG", ext["b.PNG"])
        assertEquals("Other", ext["noext"])
    }

    @Test
    fun aFileThatHasTheNameOfAFolderMakesTheFolderGetAnotherName() {
        File(folder.root, "Images").writeText("i am a file")
        make("p.jpg")
        val move = plan(OrganizeBy.TYPE).moves.single { it.file.name == "p.jpg" }
        assertEquals("Images (folder)", move.folder)
    }

    @Test
    fun applyMovesFilesAndNeverOverwrites() {
        sample()
        File(folder.root, "Images").mkdirs()
        File(folder.root, "Images/a.jpg").writeText("old")
        Organizer.apply(folder.root, plan(OrganizeBy.TYPE), FileOps.NoTicker)
        assertTrue(File(folder.root, "Videos/c.mp4").exists())
        assertTrue(File(folder.root, "Documents/e.pdf").exists() && File(folder.root, "Documents/f.txt").exists())
        assertFalse(File(folder.root, "a.jpg").exists())
        assertEquals("old", File(folder.root, "Images/a.jpg").readText())
        assertEquals("x", File(folder.root, "Images/a (1).jpg").readText())
        assertTrue(File(folder.root, ".hidden.jpg").exists() && File(folder.root, "subdir/inner.jpg").exists())
    }
}
