// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import java.io.File
import java.time.Instant
import java.time.ZoneId

/** How "Organize files" sorts the files of a folder into sub-folders. */
enum class OrganizeBy { TYPE, MONTH, EXTENSION }

/** The groups "by type" uses. */
enum class TypeGroup(val kinds: Set<Kind>) {
    IMAGES(setOf(Kind.IMAGE)),
    VIDEOS(setOf(Kind.VIDEO)),
    AUDIO(setOf(Kind.AUDIO)),
    DOCUMENTS(setOf(Kind.PDF, Kind.DOC, Kind.TEXT)),
    ARCHIVES(setOf(Kind.ARCHIVE)),
    APPS(setOf(Kind.APK)),
    OTHER(emptySet());

    companion object {
        fun of(kind: Kind): TypeGroup = entries.firstOrNull { kind in it.kinds } ?: OTHER
    }
}

/**
 * Sorts the loose files of ONE folder into sub-folders (by type, by month of the last change, or by extension).
 * Folders, hidden files and links stay where they are. First [plan] shows what would happen, then [apply] does it.
 */
object Organizer {

    class Move(val file: File, val folder: String)

    class Plan(val moves: List<Move>) {
        /** How many files go into each sub-folder, biggest first. */
        val folders: List<Pair<String, Int>>
            get() = moves.groupingBy { it.folder }.eachCount().toList().sortedByDescending { it.second }
    }

    fun plan(
        dir: File,
        by: OrganizeBy,
        includeHidden: Boolean,
        typeName: (TypeGroup) -> String,
        zone: ZoneId = ZoneId.systemDefault()
    ): Plan {
        val moves = ArrayList<Move>()
        val children = dir.listFiles() ?: return Plan(moves)
        for (f in children.sortedBy { it.name }) {
            if (!f.isFile || FileOps.isSymlink(f)) continue
            val name = f.name
            if (name == ".nomedia" || (!includeHidden && name.startsWith("."))) continue

            val folder = when (by) {
                OrganizeBy.TYPE -> typeName(TypeGroup.of(FileKinds.of(name, false)))
                OrganizeBy.MONTH -> {
                    val d = Instant.ofEpochMilli(f.lastModified()).atZone(zone)
                    "%04d-%02d".format(d.year, d.monthValue)
                }

                OrganizeBy.EXTENSION -> FileKinds.ext(name).uppercase().ifEmpty { typeName(TypeGroup.OTHER) }
            }
            // a plain FILE already has that name: use another folder name instead of failing
            val clash = File(dir, folder)
            moves.add(Move(f, if (clash.exists() && !clash.isDirectory) "$folder (folder)" else folder))
        }
        return Plan(moves)
    }

    /** Moves the files. A name that is taken in the sub-folder gets "(1)" instead of overwriting anything. */
    fun apply(dir: File, plan: Plan, t: FileOps.Ticker) {
        for (m in plan.moves) {
            t.label(m.file.name)
            t.tick(0)
            val target = File(dir, m.folder)
            if (!target.mkdirs() && !target.isDirectory) throw java.io.IOException("Cannot create ${m.folder}")
            FileOps.move(m.file, target, t, Conflict.KEEP_BOTH)
        }
    }
}
