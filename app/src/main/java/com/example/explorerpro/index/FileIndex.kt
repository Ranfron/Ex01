// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.index

import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

/**
 * A name index of the phone's files, kept in the app's own database. It uses the FTS4 full-text table built into
 * Android's SQLite, so no extra library is needed. Only names are indexed; the path is stored but not searched.
 * The index is rebuilt in one transaction; an incremental update is a later step.
 */
class FileIndex(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, VERSION) {

    companion object {
        const val DB_NAME = "file_index.db"
        const val VERSION = 1
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE VIRTUAL TABLE items USING fts4(name, path, notindexed=path, tokenize=unicode61)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS items")
        onCreate(db)
    }

    /** Replaces the whole index with [files] and returns how many were written. */
    fun replaceAll(files: List<File>): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("items", null, null)
            val insert = db.compileStatement("INSERT INTO items(name, path) VALUES (?, ?)")
            try {
                for (f in files) {
                    insert.bindString(1, f.name)
                    insert.bindString(2, f.path)
                    insert.executeInsert()
                    insert.clearBindings()
                }
            } finally {
                insert.close()
            }
            db.setTransactionSuccessful()
            return files.size
        } finally {
            db.endTransaction()
        }
    }

    /** The files whose names match [match] (an IndexQuery expression), best of up to [limit]. */
    fun search(match: String, limit: Int): List<File> {
        val out = ArrayList<File>()
        readableDatabase
            .rawQuery("SELECT path FROM items WHERE items MATCH ? LIMIT ?", arrayOf(match, limit.toString()))
            .use { c ->
                while (c.moveToNext()) out.add(File(c.getString(0)))
            }
        return out
    }

    fun count(): Long = DatabaseUtils.queryNumEntries(readableDatabase, "items")
}
