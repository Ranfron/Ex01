// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.terminal

/** The plain logic of the terminal: folder changes and the command history. No Android code, so it is unit tested. */
object TerminalLogic {

    /** The argument of a "cd" command, or null when [command] is not a cd. A bare "cd" gives "". */
    fun cdArgument(command: String): String? {
        val trimmed = command.trim()
        if (trimmed == "cd") return ""
        if (!trimmed.startsWith("cd ") && !trimmed.startsWith("cd\t")) return null
        return trimmed.substring(2).trim()
    }

    /** The folder a cd lands in, as an absolute path. "" and "~" mean home. The folder is not checked here. */
    fun resolveCd(current: String, argument: String, home: String): String = when {
        argument.isEmpty() || argument == "~" -> normalize(home)
        argument.startsWith("/") -> normalize(argument)
        else -> normalize("$current/$argument")
    }

    /** Removes "." and resolves "..", so "/a/b/../c" becomes "/a/c". Going above the top stays at "/". */
    fun normalize(path: String): String {
        val parts = ArrayList<String>()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(part)
            }
        }
        return "/" + parts.joinToString("/")
    }
}

/** Remembers the commands that were run, so the previous and next ones can be brought back with the arrows. */
class CommandHistory(private val capacity: Int = 200) {

    private val items = ArrayList<String>()

    /** While browsing: the index of the shown command. -1 means the input is not browsing history. */
    private var cursor = -1

    val size: Int get() = items.size

    fun add(command: String) {
        val text = command.trim()
        if (text.isEmpty()) return
        if (items.lastOrNull() != text) items.add(text)
        if (items.size > capacity) items.removeAt(0)
        cursor = -1
    }

    /** The command before the one shown, or null when there is no history. */
    fun previous(): String? {
        if (items.isEmpty()) return null
        cursor = if (cursor < 0) items.lastIndex else (cursor - 1).coerceAtLeast(0)
        return items[cursor]
    }

    /** The command after the one shown. Past the newest one it gives "", so the input is cleared. */
    fun next(): String? {
        if (cursor < 0) return null
        cursor++
        if (cursor > items.lastIndex) {
            cursor = -1
            return ""
        }
        return items[cursor]
    }
}
