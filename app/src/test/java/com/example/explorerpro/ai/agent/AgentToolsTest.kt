// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ai.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AgentToolsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun ctx(confirmAnswer: Boolean = true, asked: MutableList<String> = mutableListOf()): AgentContext {
        val root = tmp.root.canonicalFile
        return AgentContext(PathGuard(root), UndoLog()) { text -> asked.add(text); confirmAnswer }
    }

    @Test
    fun aPathOutsideTheStorageIsRefused() {
        val guard = PathGuard(tmp.root.canonicalFile)
        assertThrows(SecurityException::class.java) { guard.resolve("../secret.txt") }
        // an absolute path is taken as relative to the shared storage, so it stays inside it
        assertTrue(guard.resolve("/etc/passwd").path.startsWith(tmp.root.canonicalPath + File.separator))
        assertEquals(tmp.root.canonicalPath, guard.resolve("").path)
    }

    @Test
    fun otherAppsFoldersAreReadOnly() {
        val guard = PathGuard(tmp.root.canonicalFile)
        assertFalse(guard.writable(guard.resolve("Android/data/x")))
        assertTrue(guard.writable(guard.resolve("Download/x")))
    }

    @Test
    fun aWriteWaitsForTheAnswer() = runBlocking {
        val folder = File(tmp.root, "photos").apply { mkdirs() }
        val asked = mutableListOf<String>()
        val refused = CreateFolderTool().run(mapOf("path" to "new"), ctx(confirmAnswer = false, asked = asked))
        assertEquals("The person said no", refused)
        assertFalse(File(tmp.root, "new").exists())
        assertEquals(1, asked.size)

        val done = CreateFolderTool().run(mapOf("path" to "new"), ctx(confirmAnswer = true))
        assertEquals("Created new", done)
        assertTrue(File(tmp.root, "new").isDirectory)
        assertTrue(folder.isDirectory)
    }

    @Test
    fun aMoveCanBeUndone() = runBlocking {
        val source = File(tmp.root, "a.txt").apply { writeText("hi") }
        File(tmp.root, "dest").mkdirs()
        val context = ctx()
        MoveTool().run(mapOf("from" to "a.txt", "to_folder" to "dest"), context)
        assertTrue(File(tmp.root, "dest/a.txt").isFile)
        assertFalse(source.exists())
        assertTrue(context.undo.undoLast().startsWith("Moved back"))
        assertTrue(source.isFile)
    }

    @Test
    fun aRenameCannotOverwriteAnotherFile() = runBlocking {
        File(tmp.root, "x.txt").writeText("1")
        File(tmp.root, "y.txt").writeText("2")
        val result = RenameTool().run(mapOf("path" to "x.txt", "new_name" to "y.txt"), ctx())
        assertEquals("A file with that name is already there", result)
        assertEquals("1", File(tmp.root, "x.txt").readText())
    }

    @Test
    fun theFindToolFindsNamesBelowAFolder() = runBlocking {
        File(tmp.root, "holiday/beach").apply { mkdirs() }
        File(tmp.root, "holiday/beach/sunset.jpg").writeText("x")
        val result = FindByNameTool().run(mapOf("query" to "sun"), ctx())
        assertTrue(result.contains("sunset.jpg"))
    }

    @Test
    fun theToolCallArgumentsAreReadFromTheModelsText() {
        val call = ToolCall("1", "list_folder", "{\"path\":\"Download\"}")
        assertEquals("Download", call.arguments["path"])
    }
}

class ToolRegistryTest {

    @Test
    fun everyToolHasAUniqueNameAndWritesAreMarked() {
        val names = AgentTools.all.map { it.name }
        assertEquals(names.size, names.toSet().size)
        val writing = AgentTools.all.filter { it.writes }.map { it.name }.toSet()
        assertEquals(setOf("create_folder", "move_item", "rename_item", "copy_item", "delete_item", "write_text", "archive_extract"), writing)
    }
}
