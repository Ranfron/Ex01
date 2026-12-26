// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityTerminalBinding
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.terminal.CommandHistory
import com.example.explorerpro.fs.terminal.TerminalLogic
import com.example.explorerpro.fs.terminal.TerminalRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A simple terminal: type a command, see its output. "cd" changes the folder the next commands run in. Commands
 * run as ExplorerPro, never as root. Output keeps the latest part only, and a long command can be stopped.
 */
class TerminalActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_FOLDER = "folder"
        private const val MAX_OUTPUT_CHARS = 60_000
        private const val TIMEOUT_SECONDS = 60L

        fun start(context: Context, folder: File? = null) {
            context.startActivity(Intent(context, TerminalActivity::class.java).putExtra(EXTRA_FOLDER, folder?.path))
        }
    }

    private lateinit var b: ActivityTerminalBinding
    private val runner = TerminalRunner()
    private val history = CommandHistory()
    private val output = StringBuilder()
    private var folder = ""
    private var job: Job? = null
    private val home: String get() = Volumes.primaryRoot().path

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityTerminalBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        // the real terminal (editors, Ctrl+C, colours) starts in the folder this screen is in
        val full = b.toolbar.menu.add(R.string.term_full)
        full.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        full.setOnMenuItemClickListener {
            PtyActivity.start(this, folder)
            true
        }
        val scripts = b.toolbar.menu.add(R.string.script_title)
        scripts.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        scripts.setOnMenuItemClickListener {
            ScriptActivity.start(this, folder)
            true
        }

        folder = intent.getStringExtra(EXTRA_FOLDER)?.takeIf { File(it).isDirectory } ?: home
        showFolder()
        append(getString(R.string.term_hint) + "\n")

        b.btnRun.setOnClickListener { submit() }
        b.btnStop.setOnClickListener { runner.stop() }
        b.btnOlder.setOnClickListener { recall(history.previous()) }
        b.btnNewer.setOnClickListener { recall(history.next()) }
        b.etCommand.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submit()
                true
            } else {
                false
            }
        }
    }

    private fun submit() {
        val command = b.etCommand.text.toString().trim()
        if (command.isEmpty() || job != null) return
        history.add(command)
        b.etCommand.setText("")

        val target = TerminalLogic.cdArgument(command)
        if (target != null) {
            changeFolder(target)
            return
        }

        append("$ $command\n")
        setRunning(true)
        val dir = File(folder)
        job = lifecycleScope.launch {
            val code = withContext(Dispatchers.IO) {
                try {
                    runner.run(command, dir, TIMEOUT_SECONDS) { line -> runOnUiThread { append(line + "\n") } }
                } catch (e: Exception) {
                    runOnUiThread { append((e.message ?: e.javaClass.simpleName) + "\n") }
                    -1
                }
            }
            when (code) {
                0 -> Unit
                -1 -> append(getString(R.string.term_stopped) + "\n")
                else -> append(getString(R.string.term_exit, code) + "\n")
            }
            setRunning(false)
            job = null
        }
    }

    private fun changeFolder(argument: String) {
        val next = TerminalLogic.resolveCd(folder, argument, home)
        if (File(next).isDirectory) {
            folder = next
            showFolder()
            append("$ cd $argument\n")
        } else {
            append(getString(R.string.term_cd_missing, argument) + "\n")
        }
    }

    private fun recall(text: String?) {
        if (text == null) return
        b.etCommand.setText(text)
        b.etCommand.setSelection(text.length)
    }

    private fun showFolder() {
        b.tvFolder.text = getString(R.string.term_cwd, folder)
    }

    private fun setRunning(on: Boolean) {
        b.btnRun.isEnabled = !on
        b.btnStop.visibility = if (on) View.VISIBLE else View.GONE
    }

    private fun append(text: String) {
        output.append(text)
        if (output.length > MAX_OUTPUT_CHARS) output.delete(0, output.length - MAX_OUTPUT_CHARS)
        b.tvOutput.text = output
        b.scroll.post { b.scroll.fullScroll(View.FOCUS_DOWN) }
    }
}
