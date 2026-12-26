// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

/** Tells a request made by our own web page from one that another site made the browser send. */
object RequestOrigin {

    /** Programs that are not browsers send no Origin. "null" (a sandboxed or local page) is never the same site. */
    fun isSameSite(origin: String?, host: String?): Boolean {
        if (origin == null) return true
        if (host == null) return false
        return origin.substringAfter("://", "").equals(host, ignoreCase = true)
    }
}
