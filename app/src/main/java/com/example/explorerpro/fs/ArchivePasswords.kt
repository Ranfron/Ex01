// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Thrown when an archive needs a password ([wrong] = false) or when the password that was given did not open it
 * ([wrong] = true). The screens catch it, ask for the password and then run the same action again.
 */
class ArchivePasswordRequired(val archive: File, val wrong: Boolean, cause: Throwable? = null) :
    IOException(
        if (wrong) "Wrong password for ${archive.name}" else "${archive.name} is password protected. Open it from the main screen to enter the password.",
        cause
    )

/**
 * The passwords typed for archives, kept in memory only for as long as the app process lives (never written to disk).
 * One password per archive file, so browsing, previewing and extracting ask only once.
 */
object ArchivePasswords {

    private val passwords = ConcurrentHashMap<String, String>()

    private fun key(file: File): String = try {
        file.canonicalPath
    } catch (e: IOException) {
        file.absolutePath
    }

    fun get(file: File): String? = passwords[key(file)]

    fun put(file: File, password: String) {
        passwords[key(file)] = password
    }

    fun forget(file: File) {
        passwords.remove(key(file))
    }

    fun clear() = passwords.clear()

    /** The password was tried and failed: forget it, so the next try asks again instead of repeating the mistake. */
    fun wrong(file: File, cause: Throwable? = null): ArchivePasswordRequired {
        forget(file)
        return ArchivePasswordRequired(file, true, cause)
    }

    /** A disk that is full is not a wrong password. */
    fun isDiskProblem(e: Throwable): Boolean {
        val m = e.message ?: return false
        return m.contains("ENOSPC") || m.contains("No space left", ignoreCase = true)
    }
}
