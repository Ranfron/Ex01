// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/**
 * Unix file modes: the nine read, write and execute bits of owner, group and others, plus the setuid, setgid and
 * sticky bits. Only arithmetic and text, so it runs in unit tests. The permissions editor and the properties dialog use it.
 */
object UnixMode {

    private const val SETUID = 0x800
    private const val SETGID = 0x400
    private const val STICKY = 0x200

    /** The mode as four octal digits, for example 0644. File type bits are left out. */
    fun octal(mode: Int): String = Integer.toOctalString(mode and 0xFFF).padStart(4, '0')

    /** The kind of file from the type bits of a stat mode, as `ls -l` writes it: d, -, l, c, b, p, s. */
    fun typeChar(mode: Int): Char = when (mode and 0xF000) {
        0x4000 -> 'd'
        0x8000 -> '-'
        0xA000 -> 'l'
        0x2000 -> 'c'
        0x6000 -> 'b'
        0x1000 -> 'p'
        0xC000 -> 's'
        else -> '?'
    }

    /** The permissions as nine letters, for example rwxr-xr-x. Setuid and setgid show as s (S without execute), sticky as t (T). */
    fun rwx(mode: Int): String {
        val chars = CharArray(9)
        for (i in 0 until 9) {
            val on = (mode and (1 shl (8 - i))) != 0
            chars[i] = when (i % 3) {
                0 -> if (on) 'r' else '-'
                1 -> if (on) 'w' else '-'
                else -> if (on) 'x' else '-'
            }
        }
        if ((mode and SETUID) != 0) chars[2] = if (chars[2] == 'x') 's' else 'S'
        if ((mode and SETGID) != 0) chars[5] = if (chars[5] == 'x') 's' else 'S'
        if ((mode and STICKY) != 0) chars[8] = if (chars[8] == 'x') 't' else 'T'
        return String(chars)
    }

    /** The special bits (setuid, setgid, sticky) of [mode], so an edit of the nine checkboxes keeps them. */
    fun specialBits(mode: Int): Int = mode and (SETUID or SETGID or STICKY)

    /** The nine checkboxes as a list: owner r w x, group r w x, others r w x. */
    fun toChecks(mode: Int): BooleanArray = BooleanArray(9) { i -> (mode and (1 shl (8 - i))) != 0 }

    /** The reverse of [toChecks]. */
    fun fromChecks(checks: BooleanArray): Int {
        var mode = 0
        for (i in 0 until 9) {
            if (checks[i]) mode = mode or (1 shl (8 - i))
        }
        return mode
    }

    /** Reads "644" or "0755" typed by a person or printed by `stat -c %a`. Null when it is not 3 or 4 octal digits. */
    fun parseOctal(text: String): Int? {
        val t = text.trim()
        if (t.length !in 3..4 || t.any { it !in '0'..'7' }) return null
        return t.toInt(8)
    }

    /** A path in single quotes for a shell, so spaces and quotes in file names cannot add commands. */
    fun quote(path: String): String = "'" + path.replace("'", "'\\''") + "'"

    /** The root command that sets [octal] on [path] (the contents too when [recursive]). */
    fun chmodCommand(path: String, octal: String, recursive: Boolean): String =
        "chmod " + (if (recursive) "-R " else "") + octal + " " + quote(path)
}
