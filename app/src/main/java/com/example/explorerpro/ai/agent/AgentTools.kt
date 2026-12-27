// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ai.agent

import java.io.File

/** What a tool may touch and how it asks before it writes. */
class AgentContext(
    val guard: PathGuard,
    val undo: UndoLog,
    val confirm: suspend (String) -> Boolean,
)

/** A tool the model can call. [writes] tools ask the person first. */
interface AgentTool {
    val name: String
    val description: String
    val parameters: Map<String, Any>
    val writes: Boolean
    suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String
}

/** Undo for moves and renames the agent made: the last one is reverted first. */
class UndoLog {
    private val steps = ArrayList<Pair<File, File>>()

    fun record(from: File, to: File) {
        steps.add(from to to)
    }

    fun undoLast(): String {
        val (from, to) = steps.removeLastOrNull() ?: return "Nothing to undo"
        if (!to.exists()) return "Cannot undo: ${to.name} is not there any more"
        if (from.exists()) return "Cannot undo: ${from.name} is in the way"
        return if (to.renameTo(from)) "Moved back to ${from.path}" else "Cannot undo ${to.name}"
    }

    val size: Int get() = steps.size
}

internal fun schema(required: List<String>, vararg props: Pair<String, String>): Map<String, Any> = mapOf(
    "type" to "object",
    "properties" to props.associate { (name, desc) -> name to mapOf("type" to "string", "description" to desc) },
    "required" to required,
)

internal fun arg(args: Map<String, Any?>, key: String): String = args[key]?.toString().orEmpty()

/** Lists the items of a folder. */
class ListFolderTool : AgentTool {
    override val name = "list_folder"
    override val description = "List the files and folders in a folder of the shared storage. Empty path means its top."
    override val parameters = schema(emptyList(), "path" to "folder path, relative to the shared storage")
    override val writes = false

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val folder = ctx.guard.resolve(arg(args, "path"))
        if (!folder.isDirectory) return "Not a folder: ${arg(args, "path")}"
        val items = folder.listFiles().orEmpty().sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        if (items.isEmpty()) return "The folder is empty"
        return items.take(200).joinToString("\n") { if (it.isDirectory) "${it.name}/" else "${it.name} (${it.length()} bytes)" }
    }
}

/** Reads a small text file. */
class ReadTextTool : AgentTool {
    override val name = "read_text"
    override val description = "Read a text file of the shared storage (first 12000 characters, files up to 256 KB)."
    override val parameters = schema(listOf("path"), "path" to "file path, relative to the shared storage")
    override val writes = false

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val file = ctx.guard.resolve(arg(args, "path"))
        if (!file.isFile) return "Not a file: ${arg(args, "path")}"
        if (file.length() > 256 * 1024) return "The file is too big to read here"
        return file.readText(Charsets.UTF_8).take(12000)
    }
}

/** Finds files and folders whose name contains a text, below a folder (up to 4 levels). */
class FindByNameTool : AgentTool {
    override val name = "find_by_name"
    override val description = "Find files and folders whose name contains the text, inside a folder (up to 4 levels deep)."
    override val parameters = schema(listOf("query"), "query" to "text to look for in the names", "path" to "folder to search in")
    override val writes = false

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val query = arg(args, "query").trim().lowercase()
        if (query.isEmpty()) return "Give a text to look for"
        val start = ctx.guard.resolve(arg(args, "path"))
        val found = ArrayList<String>()
        fun walk(dir: File, depth: Int) {
            if (depth > 4 || found.size >= 60) return
            for (child in dir.listFiles().orEmpty()) {
                if (child.name.lowercase().contains(query)) {
                    found.add(child.path.removePrefix(ctx.guard.resolve("").path).ifEmpty { "/" })
                }
                if (child.isDirectory && !child.name.startsWith(".")) walk(child, depth + 1)
            }
        }
        walk(start, 0)
        return if (found.isEmpty()) "Nothing found" else found.joinToString("\n")
    }
}

/** Makes a new folder (asks first). */
class CreateFolderTool : AgentTool {
    override val name = "create_folder"
    override val description = "Create a new folder. Asks the person first."
    override val parameters = schema(listOf("path"), "path" to "path of the new folder, relative to the shared storage")
    override val writes = true

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val target = ctx.guard.resolve(arg(args, "path"))
        if (!ctx.guard.writable(target)) return "This folder cannot be changed by the assistant"
        if (target.exists()) return "Already there: ${arg(args, "path")}"
        if (!ctx.confirm("Create the folder ${arg(args, "path")}?")) return "The person said no"
        return if (target.mkdirs()) "Created ${arg(args, "path")}" else "Could not create the folder"
    }
}

/** Moves a file or folder into another folder (asks first, can be undone). */
class MoveTool : AgentTool {
    override val name = "move_item"
    override val description = "Move a file or folder into another folder. Asks the person first; can be undone."
    override val parameters = schema(listOf("from", "to_folder"), "from" to "item to move", "to_folder" to "folder to move it into")
    override val writes = true

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val source = ctx.guard.resolve(arg(args, "from"))
        val folder = ctx.guard.resolve(arg(args, "to_folder"))
        if (!source.exists()) return "Not found: ${arg(args, "from")}"
        if (!folder.isDirectory) return "Not a folder: ${arg(args, "to_folder")}"
        if (!ctx.guard.writable(source) || !ctx.guard.writable(folder)) return "This item cannot be changed by the assistant"
        val target = File(folder, source.name)
        if (target.exists()) return "Something is already called ${source.name} there"
        if (!ctx.confirm("Move ${arg(args, "from")} into ${arg(args, "to_folder")}?")) return "The person said no"
        if (!source.renameTo(target)) return "Could not move it"
        ctx.undo.record(source, target)
        return "Moved to ${target.path.removePrefix(ctx.guard.resolve("").path)}"
    }
}

/** Renames a file or folder in its folder (asks first, can be undone). */
class RenameTool : AgentTool {
    override val name = "rename_item"
    override val description = "Rename a file or folder. Asks the person first; can be undone."
    override val parameters = schema(listOf("path", "new_name"), "path" to "item to rename", "new_name" to "the new name only")
    override val writes = true

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val source = ctx.guard.resolve(arg(args, "path"))
        val newName = arg(args, "new_name").trim()
        if (!source.exists()) return "Not found: ${arg(args, "path")}"
        if (newName.isEmpty() || newName.contains('/') || newName == "." || newName == "..") return "Not a valid name"
        if (!ctx.guard.writable(source)) return "This item cannot be changed by the assistant"
        val target = File(source.parentFile, newName)
        if (target.exists()) return "A file with that name is already there"
        if (!ctx.confirm("Rename ${source.name} to $newName?")) return "The person said no"
        if (!source.renameTo(target)) return "Could not rename it"
        ctx.undo.record(source, target)
        return "Renamed to $newName"
    }
}

/** Searches the lines of small text files below a folder (up to 40 matches). */
class SearchTextTool : AgentTool {
    override val name = "search_text"
    override val description = "Search the lines of small text files below a folder (up to 40 matches, 4 levels deep)."
    override val parameters = schema(listOf("query"), "query" to "text to look for", "path" to "folder to search in")
    override val writes = false

    private val textExtensions = setOf("txt", "md", "csv", "json", "xml", "html", "htm", "log", "kt", "java", "py", "js", "srt", "yml", "yaml", "ini", "conf", "sh")

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val query = arg(args, "query").trim()
        if (query.isEmpty()) return "Give a text to look for"
        val start = ctx.guard.resolve(arg(args, "path"))
        val root = ctx.guard.resolve("").path
        val hits = ArrayList<String>()
        fun walk(dir: File, depth: Int) {
            if (depth > 4) return
            for (child in dir.listFiles().orEmpty()) {
                if (hits.size >= 40) return
                if (child.isDirectory) {
                    if (!child.name.startsWith(".")) walk(child, depth + 1)
                } else if (child.length() <= 256 * 1024 && child.name.substringAfterLast('.', "").lowercase() in textExtensions) {
                    child.useLines { lines ->
                        lines.forEachIndexed { i, line ->
                            if (hits.size < 40 && line.contains(query, ignoreCase = true)) {
                                hits.add("${child.path.removePrefix(root)}:${i + 1}: ${line.take(160)}")
                            }
                        }
                    }
                }
            }
        }
        walk(start, 0)
        return if (hits.isEmpty()) "Nothing found" else hits.joinToString("\n")
    }
}

/** Size, kind and date of one item. */
class FileInfoTool : AgentTool {
    override val name = "file_info"
    override val description = "Show the size, kind and last change date of a file or folder."
    override val parameters = schema(listOf("path"), "path" to "file or folder, relative to the shared storage")
    override val writes = false

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val file = ctx.guard.resolve(arg(args, "path"))
        if (!file.exists()) return "Not found: ${arg(args, "path")}"
        val date = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(file.lastModified()))
        return if (file.isDirectory) {
            "Folder ${file.name}, ${file.listFiles().orEmpty().size} items, changed $date"
        } else {
            "File ${file.name}, ${file.length()} bytes, changed $date"
        }
    }
}

/** Copies a file or folder into another folder (asks first). */
class CopyTool : AgentTool {
    override val name = "copy_item"
    override val description = "Copy a file or folder into another folder. Asks the person first."
    override val parameters = schema(listOf("from", "to_folder"), "from" to "item to copy", "to_folder" to "folder to copy it into")
    override val writes = true

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val source = ctx.guard.resolve(arg(args, "from"))
        val folder = ctx.guard.resolve(arg(args, "to_folder"))
        if (!source.exists()) return "Not found: ${arg(args, "from")}"
        if (!folder.isDirectory) return "Not a folder: ${arg(args, "to_folder")}"
        if (!ctx.guard.writable(folder)) return "This folder cannot be changed by the assistant"
        if (!ctx.confirm("Copy ${arg(args, "from")} into ${arg(args, "to_folder")}?")) return "The person said no"
        return try {
            com.example.explorerpro.fs.FileOps.copy(source, folder, com.example.explorerpro.fs.FileOps.NoTicker, com.example.explorerpro.fs.Conflict.KEEP_BOTH)
            "Copied"
        } catch (e: Exception) {
            "Could not copy: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}

/** Deletes a file or folder for good (asks first; not undone by the assistant). */
class DeleteTool : AgentTool {
    override val name = "delete_item"
    override val description = "Delete a file or folder for good. Asks the person first; it cannot be undone here."
    override val parameters = schema(listOf("path"), "path" to "item to delete")
    override val writes = true

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val target = ctx.guard.resolve(arg(args, "path"))
        if (!target.exists()) return "Not found: ${arg(args, "path")}"
        if (!ctx.guard.writable(target)) return "This item cannot be changed by the assistant"
        if (!ctx.confirm("Delete ${arg(args, "path")} for good? It cannot be undone here.")) return "The person said no"
        return if (com.example.explorerpro.fs.FileOps.delete(target, com.example.explorerpro.fs.FileOps.NoTicker)) "Deleted" else "Could not delete"
    }
}

/** Writes a text file (new, or replacing an old one after asking). */
class WriteTextTool : AgentTool {
    override val name = "write_text"
    override val description = "Write a text file. Asks the person first, and asks again before replacing a file."
    override val parameters = schema(listOf("path", "content"), "path" to "file to write", "content" to "the whole new text")
    override val writes = true

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val content = arg(args, "content")
        if (content.length > 200_000) return "The text is too long (200000 characters at most)"
        val target = ctx.guard.resolve(arg(args, "path"))
        if (target.isDirectory) return "That is a folder"
        if (!ctx.guard.writable(target)) return "This file cannot be changed by the assistant"
        val parent = target.parentFile ?: return "No folder for that file"
        if (!parent.isDirectory) return "The folder is not there: ${parent.name}"
        val question = if (target.exists()) "Replace ${arg(args, "path")} with new text?" else "Create ${arg(args, "path")}?"
        if (!ctx.confirm(question)) return "The person said no"
        return try {
            target.writeText(content, Charsets.UTF_8)
            "Wrote ${content.length} characters"
        } catch (e: Exception) {
            "Could not write: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}

/** Lists the entries of an archive (ZIP, TAR, 7z, RAR), or of one folder inside it. */
class ArchiveListTool : AgentTool {
    override val name = "archive_list"
    override val description = "List what is inside an archive (ZIP, TAR, 7z, RAR), or inside one folder of it."
    override val parameters = schema(listOf("archive"), "archive" to "archive file", "inner" to "folder inside the archive, empty for the top")
    override val writes = false

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val file = ctx.guard.resolve(arg(args, "archive"))
        if (!file.isFile) return "Not a file: ${arg(args, "archive")}"
        if (!com.example.explorerpro.fs.Archives.canBrowse(file.name)) return "This is not an archive this app can open"
        val entries = com.example.explorerpro.fs.Archives.list(file, arg(args, "inner").trim('/'))
        if (entries.isEmpty()) return "The archive folder is empty"
        return entries.take(200).joinToString("\n") { if (it.dir) "${it.name}/" else "${it.name} (${it.size} bytes)" }
    }
}

/** Extracts a whole archive into a folder (asks first). */
class ArchiveExtractTool : AgentTool {
    override val name = "archive_extract"
    override val description = "Extract a whole archive into a folder. Asks the person first."
    override val parameters = schema(listOf("archive", "to_folder"), "archive" to "archive file", "to_folder" to "folder to extract into")
    override val writes = true

    override suspend fun run(args: Map<String, Any?>, ctx: AgentContext): String {
        val file = ctx.guard.resolve(arg(args, "archive"))
        val folder = ctx.guard.resolve(arg(args, "to_folder"))
        if (!file.isFile || !com.example.explorerpro.fs.Archives.canExtract(file.name)) return "This archive cannot be extracted here"
        if (!folder.isDirectory && !folder.mkdirs()) return "Could not create the folder"
        if (!ctx.guard.writable(folder)) return "This folder cannot be changed by the assistant"
        if (!ctx.confirm("Extract ${arg(args, "archive")} into ${arg(args, "to_folder")}?")) return "The person said no"
        return try {
            com.example.explorerpro.fs.Archives.extract(file, emptyList(), "", folder, com.example.explorerpro.fs.FileOps.NoTicker)
            "Extracted"
        } catch (e: Exception) {
            "Could not extract: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}

object AgentTools {
    val all: List<AgentTool> = listOf(
        ListFolderTool(),
        ReadTextTool(),
        FindByNameTool(),
        SearchTextTool(),
        FileInfoTool(),
        ArchiveListTool(),
        CreateFolderTool(),
        MoveTool(),
        RenameTool(),
        CopyTool(),
        DeleteTool(),
        WriteTextTool(),
        ArchiveExtractTool(),
    )
}
