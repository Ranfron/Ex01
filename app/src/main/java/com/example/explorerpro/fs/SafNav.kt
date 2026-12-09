// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

/** Moving up and down inside a granted folder, using the trail that the location carries. Pure logic, unit tested. */
object SafNav {

    /** The location one step up, or null when [loc] is the top folder of its grant. */
    fun parentOf(loc: Location.Saf): Location.Saf? {
        val last = loc.trail.lastOrNull() ?: return null
        return Location.Saf(loc.treeUri, last.first, last.second, loc.trail.dropLast(1))
    }

    /** The location of the folder [childId] (named [childName]) inside [loc]. */
    fun childOf(loc: Location.Saf, childId: String, childName: String): Location.Saf =
        Location.Saf(loc.treeUri, childId, childName, loc.trail + (loc.documentId to loc.name))
}
