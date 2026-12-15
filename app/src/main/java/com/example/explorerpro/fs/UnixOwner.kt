// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/** The owner, group and SELinux context of a file, and the root commands that read and change them. Text only, so it runs in unit tests. */
object UnixOwner {

    /** [owner] is "user:group". [context] is the SELinux label, for example u:object_r:media_rw_data_file:s0, or "?" when there is none. */
    data class Info(val owner: String, val context: String)

    private val OWNER = Regex("^[A-Za-z0-9_.-]+(:[A-Za-z0-9_.-]+)?$")

    /** The command that prints "user:group context" for [path]. toybox `stat` knows %U, %G and %C. */
    fun statCommand(path: String): String = "stat -c '%U:%G %C' " + UnixMode.quote(path)

    /** Reads what [statCommand] printed. Null when the text does not have the two parts. */
    fun parse(output: String): Info? {
        val parts = output.trim().split(' ', '\t').filter { it.isNotEmpty() }
        if (parts.size != 2 || !parts[0].contains(':')) return null
        return Info(parts[0], parts[1])
    }

    /** A user, or user:group, of letters, digits and _ . - only (numeric ids are fine too). Nothing that could add a command. */
    fun isValidOwner(text: String): Boolean = OWNER.matches(text)

    /** The root command that gives [path] to [owner] (and everything inside it when [recursive]). */
    fun chownCommand(path: String, owner: String, recursive: Boolean): String {
        require(isValidOwner(owner)) { "Not a valid owner: $owner" }
        return "chown " + (if (recursive) "-R " else "") + owner + " " + UnixMode.quote(path)
    }
}
