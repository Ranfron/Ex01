// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityTransfersBinding
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.transfer.JobState
import com.example.explorerpro.transfer.TransferJob
import com.example.explorerpro.transfer.TransferQueue
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.launch

/** One row per job: title, where it goes, progress, and buttons to pause, resume or cancel it. */
private class TransferAdapter(
    private val onPause: (TransferJob) -> Unit,
    private val onResume: (TransferJob) -> Unit,
    private val onCancel: (TransferJob) -> Unit
) : ListAdapter<TransferJob, TransferAdapter.Holder>(DIFF) {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val title: TextView = view.findViewById(R.id.tvJobTitle)
        val detail: TextView = view.findViewById(R.id.tvJobDetail)
        val bar: LinearProgressIndicator = view.findViewById(R.id.pbJob)
        val state: TextView = view.findViewById(R.id.tvJobState)
        val action: ImageButton = view.findViewById(R.id.btnJobAction)
        val cancel: ImageButton = view.findViewById(R.id.btnJobCancel)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_transfer, parent, false))

    override fun onBindViewHolder(h: Holder, position: Int) {
        val job = getItem(position)
        val ctx = h.itemView.context

        h.title.text = job.title
        h.detail.text = if (job.active && job.current.isNotEmpty()) "${job.detail} · ${job.current}" else job.detail

        val fraction = job.fraction
        h.bar.isIndeterminate = fraction == null
        if (fraction != null) h.bar.setProgressCompat((fraction * 100).toInt(), false)
        h.bar.showIf(job.active || job.state == JobState.PAUSED)

        val size = if (job.total > 0) {
            "${Formatters.size(job.done)} / ${Formatters.size(job.total)}"
        } else {
            Formatters.size(job.done)
        }
        h.state.text = listOf(stateLabel(ctx, job.state), size, job.message)
            .filter { it.isNotEmpty() }
            .joinToString(" · ")

        val pausable = job.state == JobState.RUNNING || job.state == JobState.QUEUED
        val resumable = job.state == JobState.PAUSED || job.state == JobState.FAILED
        h.action.showIf(pausable || resumable)
        if (pausable) {
            h.action.setImageResource(R.drawable.ic_media_pause)
            h.action.contentDescription = ctx.getString(R.string.tr_pause)
            h.action.setOnClickListener { onPause(job) }
        } else if (resumable) {
            h.action.setImageResource(R.drawable.ic_media_play)
            h.action.contentDescription = ctx.getString(R.string.tr_resume)
            h.action.setOnClickListener { onResume(job) }
        }
        h.cancel.showIf(job.active || resumable)
        h.cancel.setOnClickListener { onCancel(job) }
    }

    private fun stateLabel(ctx: Context, state: JobState): String = ctx.getString(
        when (state) {
            JobState.QUEUED -> R.string.tr_state_queued
            JobState.RUNNING -> R.string.tr_state_running
            JobState.PAUSED -> R.string.tr_state_paused
            JobState.DONE -> R.string.tr_state_done
            JobState.FAILED -> R.string.tr_state_failed
            JobState.CANCELLED -> R.string.tr_state_cancelled
        }
    )

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<TransferJob>() {
            override fun areItemsTheSame(oldItem: TransferJob, newItem: TransferJob): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: TransferJob, newItem: TransferJob): Boolean =
                oldItem == newItem
        }
    }
}

/** The transfer queue: running, waiting, paused and finished jobs, plus the scheduled backups. */
class TransfersActivity : AppCompatActivity() {

    private lateinit var b: ActivityTransfersBinding

    private val adapter = TransferAdapter(
        onPause = { TransferQueue.pause(it.id) },
        onResume = { TransferQueue.resume(applicationContext, it.id) },
        onCancel = { TransferQueue.cancel(it.id) }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityTransfersBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()

        b.toolbar.setNavigationOnClickListener { finish() }
        b.rvTransfers.layoutManager = LinearLayoutManager(this)
        b.rvTransfers.adapter = adapter
        b.btnBackups.setOnClickListener { BackupsDialog.show(this) }
        b.btnSync.setOnClickListener { SyncDialog.show(this) }
        b.btnClear.setOnClickListener { TransferQueue.clearFinished() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                TransferQueue.jobs.collect { jobs ->
                    adapter.submitList(jobs)
                    b.tvEmpty.showIf(jobs.isEmpty())
                }
            }
        }
    }
}
