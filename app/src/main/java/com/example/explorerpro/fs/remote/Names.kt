// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

/** File names for copies that would clash: "photo.jpg" becomes "photo (1).jpg", then "photo (2).jpg". */
object Names {

    /** Numbers the name just before its extension. A name with no extension, or a hidden name, gets the number at the end. */
    fun numbered(name: String, n: Int): String {
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        return name.substring(0, dot) + " ($n)" + name.substring(dot)
    }

    /** [name] when [taken] says it is free, otherwise the first numbered name that is. */
    fun firstFree(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        var n = 1
        while (taken(numbered(name, n))) n++
        return numbered(name, n)
    }
}
