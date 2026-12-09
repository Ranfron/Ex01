// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.docs

/**
 * Decides whether a path may be shared through the documents provider. Both paths must already be canonical
 * (no "..", no symlink tricks), which the provider makes sure of before it asks. Pure logic, unit tested.
 */
object PathGuard {

    fun isInside(root: String, candidate: String): Boolean {
        val base = if (root.endsWith("/")) root else "$root/"
        return candidate == root.trimEnd('/') || candidate.startsWith(base)
    }
}
