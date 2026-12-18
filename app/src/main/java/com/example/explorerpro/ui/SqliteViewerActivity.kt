// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.util.TypedValue
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.TableRow
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.util.Prefs
import com.example.explorerpro.databinding.ActivitySqliteViewerBinding
import com.example.explorerpro.fs.SqliteQuery
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Browses a SQLite database (.db, .sqlite, .sqlite3): its tables and views 100 rows at a time, and a query box for one
 * SELECT. The file is opened read-only, so nothing in the database can be changed from here.
 */
class SqliteViewerActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATH = "path"
        private const val PAGE = 100
        private const val QUERY_ROWS = 500
        private const val MAX_CELL = 300

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, SqliteViewerActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    /** Column names and rows as text. [total] is the row count of a table, or -1 for a query. */
    private class Grid(val columns: List<String>, val rows: List<List<String>>, val total: Long)

    private lateinit var b: ActivitySqliteViewerBinding
    private var path: String = ""
    private var table: String? = null
    private var offset = 0
    private var tableRows = 0L
    private var job: Job? = null
    private var cellSp = 14f // changed by pinching

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivitySqliteViewerBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }

        // two fingers: the table gets bigger or smaller text, and the size is remembered
        cellSp = Prefs.textSize(this, "sqlite", 14f).coerceIn(8f, 28f)
        b.pinchLayout.pinch = PinchTextZoom(
            this, 8f, 28f, cellSp,
            apply = {
                cellSp = it
                restyleCells()
            },
            onEnd = { Prefs.setTextSize(this, "sqlite", it) }
        )

        val file = intent.getStringExtra(EXTRA_PATH)?.let { File(it) }
        if (file == null || !file.isFile) {
            Toast.makeText(this, R.string.sqlite_unreadable, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        path = file.path
        b.toolbar.title = file.name
        b.etQuery.hint = getString(R.string.sqlite_query_hint)
        b.btnPrev.setOnClickListener {
            offset = maxOf(0, offset - PAGE)
            showTable()
        }
        b.btnNext.setOnClickListener {
            if (offset + PAGE < tableRows) {
                offset += PAGE
                showTable()
            }
        }
        b.btnRun.setOnClickListener { runQuery() }
        loadTables()
    }

    private fun loadTables() {
        lifecycleScope.launch {
            try {
                val names = withContext(Dispatchers.IO) { readTableNames(path) }
                if (names.isEmpty()) {
                    b.tvStatus.text = getString(R.string.sqlite_no_tables)
                    return@launch
                }
                val adapter = ArrayAdapter(this@SqliteViewerActivity, android.R.layout.simple_spinner_item, names)
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
                b.spTable.adapter = adapter
                b.spTable.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                        names.getOrNull(position)?.let { selectTable(it) }
                    }

                    override fun onNothingSelected(parent: AdapterView<*>?) {}
                }
                selectTable(names[0])
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                b.tvStatus.text = getString(R.string.sqlite_unreadable)
            }
        }
    }

    private fun selectTable(name: String) {
        if (name == table) return
        table = name
        offset = 0
        showTable()
    }

    private fun showTable() {
        val name = table ?: return
        val start = offset
        job?.cancel()
        b.tvStatus.text = ""
        job = lifecycleScope.launch {
            try {
                val grid = withContext(Dispatchers.IO) { readPage(path, name, start) }
                tableRows = grid.total
                render(grid, browsing = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                b.tvStatus.text = getString(R.string.sqlite_query_error, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun runQuery() {
        val sql = b.etQuery.text.toString()
        if (!SqliteQuery.isSingleReadStatement(sql)) {
            b.tvStatus.text = getString(R.string.sqlite_only_read)
            return
        }
        job?.cancel()
        b.tvStatus.text = ""
        job = lifecycleScope.launch {
            try {
                val grid = withContext(Dispatchers.IO) { runSelect(path, sql) }
                render(grid, browsing = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                b.tvStatus.text = getString(R.string.sqlite_query_error, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    // ───────────────────────── reading (runs on Dispatchers.IO) ─────────────────────────

    /** Read-only open: a write attempt fails inside SQLite, whatever the query box accepted. */
    private fun openDb(path: String): SQLiteDatabase =
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY)

    private fun readTableNames(path: String): List<String> = openDb(path).use { db ->
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type IN ('table', 'view') AND name NOT LIKE 'sqlite_%' ORDER BY name",
            null
        ).use { c ->
            val names = ArrayList<String>()
            while (c.moveToNext()) names.add(c.getString(0))
            names
        }
    }

    private fun readPage(path: String, table: String, start: Int): Grid = openDb(path).use { db ->
        val quoted = SqliteQuery.quote(table)
        val total = db.rawQuery("SELECT COUNT(*) FROM $quoted", null).use { c ->
            if (c.moveToFirst()) c.getLong(0) else 0L
        }
        val page = db.rawQuery("SELECT * FROM $quoted LIMIT $PAGE OFFSET $start", null).use { c ->
            readRows(c, PAGE)
        }
        Grid(page.columns, page.rows, total)
    }

    private fun runSelect(path: String, sql: String): Grid = openDb(path).use { db ->
        db.rawQuery(sql, null).use { c -> readRows(c, QUERY_ROWS) }
    }

    private fun readRows(c: Cursor, limit: Int): Grid {
        val columns = c.columnNames.toList()
        val rows = ArrayList<List<String>>()
        while (rows.size < limit && c.moveToNext()) {
            rows.add(List(c.columnCount) { i -> cellText(c, i) })
        }
        return Grid(columns, rows, -1L)
    }

    private fun cellText(c: Cursor, i: Int): String {
        val text = when (c.getType(i)) {
            Cursor.FIELD_TYPE_NULL -> getString(R.string.sqlite_null)
            Cursor.FIELD_TYPE_BLOB -> getString(R.string.sqlite_blob, c.getBlob(i)?.size ?: 0)
            else -> c.getString(i) ?: getString(R.string.sqlite_null)
        }
        return if (text.length > MAX_CELL) text.take(MAX_CELL) + "…" else text
    }

    // ───────────────────────── drawing (main thread) ─────────────────────────

    private fun render(grid: Grid, browsing: Boolean) {
        b.tableRows.removeAllViews()
        b.pagerRow.showIf(browsing)
        b.btnPrev.isEnabled = browsing && offset > 0
        b.btnNext.isEnabled = browsing && offset + PAGE < grid.total

        b.tvInfo.text = when {
            browsing -> getString(
                R.string.sqlite_rows_of,
                if (grid.rows.isEmpty()) 0 else offset + 1,
                offset + grid.rows.size,
                grid.total
            )
            grid.rows.size >= QUERY_ROWS -> getString(R.string.sqlite_rows_capped, QUERY_ROWS)
            else -> getString(R.string.sqlite_query_rows, grid.rows.size)
        }
        if (grid.columns.isEmpty()) {
            b.tvInfo.text = getString(R.string.sqlite_empty)
            return
        }

        val color = MaterialColors.getColor(b.root, com.google.android.material.R.attr.colorOnSurface)
        val header = TableRow(this)
        for (name in grid.columns) header.addView(cell(name, bold = true, color = color))
        b.tableRows.addView(header)
        for (row in grid.rows) {
            val line = TableRow(this)
            for (value in row) line.addView(cell(value, bold = false, color = color))
            b.tableRows.addView(line)
        }
        if (grid.rows.isEmpty()) b.tvInfo.text = getString(R.string.sqlite_empty)
    }

    /** The size of every cell of the table that is shown, after a pinch. */
    private fun restyleCells() {
        val density = resources.displayMetrics.density
        for (r in 0 until b.tableRows.childCount) {
            val row = b.tableRows.getChildAt(r) as? ViewGroup ?: continue
            for (c in 0 until row.childCount) {
                val cell = row.getChildAt(c) as? TextView ?: continue
                cell.setTextSize(TypedValue.COMPLEX_UNIT_SP, cellSp)
                cell.maxWidth = (220 * density * cellSp / 14f).toInt()
            }
        }
    }

    private fun cell(value: String, bold: Boolean, color: Int): TextView {
        val density = resources.displayMetrics.density
        return TextView(this).apply {
            val pad = (6 * density).toInt()
            setPadding(pad, pad, pad, pad)
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, cellSp)
            setTextColor(color)
            maxWidth = (220 * density * cellSp / 14f).toInt()
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
    }
}
