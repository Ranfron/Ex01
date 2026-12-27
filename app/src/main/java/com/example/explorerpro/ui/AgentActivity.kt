// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.ai.AiSettingsStore
import com.example.explorerpro.ai.agent.AgentClient
import com.example.explorerpro.ai.agent.AgentContext
import com.example.explorerpro.ai.agent.AgentLoop
import com.example.explorerpro.ai.agent.AgentTools
import com.example.explorerpro.ai.agent.PathGuard
import com.example.explorerpro.ai.agent.UndoLog
import com.example.explorerpro.databinding.ActivityAgentBinding
import com.example.explorerpro.fs.Volumes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Asks the assistant to work with the files of the shared storage: it can look at folders, read small text files, find
 * names, and make folders, move and rename items. Every change is shown and needs a yes first; the last move or rename can be
 * undone.
 */
class AgentActivity : AppCompatActivity() {

    companion object {
        fun start(context: Context) {
            context.startActivity(Intent(context, AgentActivity::class.java))
        }
    }

    private lateinit var b: ActivityAgentBinding
    private val undo = UndoLog()
    private var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        b = ActivityAgentBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        b.toolbar.subtitle = Volumes.primaryRoot().path
        b.btnSend.setOnClickListener { send() }
        b.btnUndo.setOnClickListener {
            b.log.append("\n" + undo.undoLast() + "\n")
        }
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }

    private fun send() {
        val question = b.question.text.toString().trim()
        if (question.isEmpty() || job?.isActive == true) return
        val saved = AiSettingsStore.load(this)
        val key = saved.key
        if (key.isNullOrBlank()) {
            Toast.makeText(this, R.string.agent_no_key, Toast.LENGTH_LONG).show()
            return
        }
        b.log.append("\n> $question\n")
        b.question.setText("")
        b.progress.visibility = android.view.View.VISIBLE
        b.btnSend.isEnabled = false
        val guard = PathGuard(Volumes.primaryRoot())
        val ctx = AgentContext(guard, undo, confirm = ::confirm)
        val loop = AgentLoop(AgentClient(saved.base, key, saved.model), AgentTools.all, ctx) { line ->
            runOnUiThread { b.log.append(line + "\n") }
        }
        job = lifecycleScope.launch {
            try {
                val answer = withContext(Dispatchers.IO) { loop.ask(question) }
                b.log.append(answer + "\n")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                b.log.append(getString(R.string.agent_failed, e.message ?: e.javaClass.simpleName) + "\n")
            } finally {
                b.progress.visibility = android.view.View.GONE
                b.btnSend.isEnabled = true
            }
        }
    }

    /** Asks the person about one change; the answer comes back on the background thread that is waiting for it. */
    private suspend fun confirm(text: String): Boolean {
        val answer = CompletableDeferred<Boolean>()
        runOnUiThread {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.agent_confirm_title)
                .setMessage(text)
                .setPositiveButton(R.string.agent_confirm_yes) { _, _ -> answer.complete(true) }
                .setNegativeButton(R.string.agent_confirm_no) { _, _ -> answer.complete(false) }
                .setOnCancelListener { answer.complete(false) }
                .show()
        }
        return answer.await()
    }
}
