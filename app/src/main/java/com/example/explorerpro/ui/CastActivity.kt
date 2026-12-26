// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateUtils
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.SeekBar
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.cast.CastClient
import com.example.explorerpro.cast.CastDevice
import com.example.explorerpro.cast.CastDiscovery
import com.example.explorerpro.cast.CastFileServer
import com.example.explorerpro.cast.CastProtocol
import com.example.explorerpro.databinding.ActivityCastBinding
import com.example.explorerpro.fs.FileKinds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.InetAddress

/**
 * Plays one video, song or picture on a Chromecast of the same Wi-Fi. The phone serves the file to that device only,
 * from a random address, for as long as this screen is open.
 */
class CastActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATH = "path"

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, CastActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    /** Answers of one connection; those of an older one are ignored. */
    private inner class Events : CastClient.Listener {
        var owner: CastClient? = null

        private fun onScreen(action: () -> Unit) {
            runOnUiThread { if (owner != null && client === owner) action() }
        }

        override fun onMediaStatus(status: CastProtocol.MediaStatus) = onScreen { show(status) }

        override fun onRequestFailed(type: String, requestId: Int) = onScreen { binding.status.setText(R.string.cast_failed) }

        override fun onClosed(error: Throwable?) = onScreen {
            disconnect()
            binding.controls.showIf(false)
            binding.status.setText(R.string.cast_lost)
        }
    }

    private lateinit var binding: ActivityCastBinding
    private lateinit var file: File
    private var discovery: CastDiscovery? = null
    private var devices: List<CastDevice> = emptyList()
    private var client: CastClient? = null
    private var server: CastFileServer? = null
    private var connectJob: Job? = null
    private var duration = 0.0
    private var position = 0.0
    private var playing = false
    private var dragging = false
    private var ticks = 0

    private val main = Handler(Looper.getMainLooper())

    /** Counts the seconds between the device's own reports, which only come when something changes. */
    private val tick = object : Runnable {
        override fun run() {
            val connected = client ?: return
            if (playing && !dragging) {
                position += 1.0
                render()
            }
            ticks++
            if (ticks % 5 == 0) connected.requestMediaStatus()
            main.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra(EXTRA_PATH)
        if (path == null || !File(path).isFile) {
            finish()
            return
        }
        file = File(path)
        binding = ActivityCastBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.fileName.text = file.name
        binding.status.setText(R.string.cast_searching)
        binding.list.setOnItemClickListener { _, _, row, _ -> devices.getOrNull(row)?.let { connect(it) } }
        binding.btnPlay.setOnClickListener {
            val connected = client ?: return@setOnClickListener
            if (playing) connected.pause() else connected.play()
        }
        binding.btnStop.setOnClickListener {
            disconnect()
            binding.controls.showIf(false)
            binding.status.setText(R.string.cast_searching)
        }
        binding.seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, value: Int, fromUser: Boolean) {
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {
                dragging = true
            }

            override fun onStopTrackingTouch(bar: SeekBar?) {
                dragging = false
                position = binding.seek.progress.toDouble()
                client?.seek(position)
                render()
            }
        })

        // a speaker without a screen is only offered for sound
        val needsScreen = !FileKinds.mime(file.name).startsWith("audio/")
        discovery = CastDiscovery(this) { found ->
            runOnUiThread {
                devices = found.filter { !needsScreen || it.hasVideo }
                binding.list.adapter = ArrayAdapter(
                    this,
                    android.R.layout.simple_list_item_1,
                    devices.map { d -> d.model?.let { "${d.name} · $it" } ?: d.name }
                )
            }
        }.also { it.start() }
    }

    override fun onDestroy() {
        discovery?.stop()
        disconnect()
        super.onDestroy()
    }

    private fun connect(device: CastDevice) {
        if (connectJob?.isActive == true) return
        disconnect()
        duration = 0.0
        position = 0.0
        binding.controls.showIf(false)
        binding.progress.showIf(true)
        binding.status.text = getString(R.string.cast_connecting, device.name)
        val events = Events()
        val fresh = CastClient(device.host, device.port, events)
        events.owner = fresh
        client = fresh
        val type = FileKinds.mime(file.name)
        connectJob = lifecycleScope.launch {
            var served: CastFileServer? = null
            var ready = false
            try {
                withContext(Dispatchers.IO) {
                    fresh.connect()
                    val http = CastFileServer(fresh.localAddress, InetAddress.getByName(device.host))
                    served = http
                    val source = CastFileServer.Source(file.length(), type) { offset ->
                        FileInputStream(file).also { it.channel.position(offset) }
                    }
                    val address = http.serve(source, null).first
                    fresh.launch()
                    fresh.load { id -> loadMessage(id, address, type) }
                }
                server = served
                ready = true
                playing = true
                binding.status.text = getString(R.string.cast_playing, device.name)
                binding.controls.showIf(true)
                render()
                main.postDelayed(tick, 1000L)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                binding.status.text = getString(R.string.error_fmt, e.message ?: e.javaClass.simpleName)
            } finally {
                if (!ready) {
                    if (client === fresh) client = null
                    closeInBackground(fresh, served)
                }
                binding.progress.showIf(false)
            }
        }
    }

    private fun loadMessage(requestId: Int, url: String, type: String): String {
        val metadata = JSONObject()
            .put("metadataType", if (type.startsWith("image/")) 4 else 0)
            .put("title", file.name)
        val media = JSONObject()
            .put("contentId", url)
            .put("contentUrl", url)
            .put("streamType", "BUFFERED")
            .put("contentType", type)
            .put("metadata", metadata)
        return JSONObject()
            .put("type", "LOAD")
            .put("requestId", requestId)
            .put("media", media)
            .put("autoplay", true)
            .put("currentTime", 0)
            .toString()
    }

    private fun show(status: CastProtocol.MediaStatus) {
        status.durationSeconds?.let { duration = it }
        position = status.currentTimeSeconds
        playing = status.playerState == "PLAYING" || status.playerState == "BUFFERING"
        if (status.playerState == "IDLE" && status.idleReason == "ERROR") binding.status.setText(R.string.cast_failed)
        render()
    }

    private fun render() {
        binding.btnPlay.setText(if (playing) R.string.cast_pause else R.string.cast_play)
        val timed = duration > 0
        binding.seek.showIf(timed)
        binding.time.showIf(timed)
        if (!timed) return
        binding.seek.max = duration.toInt()
        if (!dragging) binding.seek.progress = position.toInt()
        val at = DateUtils.formatElapsedTime(position.toLong().coerceAtMost(duration.toLong()))
        binding.time.text = "$at / ${DateUtils.formatElapsedTime(duration.toLong())}"
    }

    private fun disconnect() {
        main.removeCallbacks(tick)
        val oldClient = client
        val oldServer = server
        client = null
        server = null
        closeInBackground(oldClient, oldServer)
    }

    /** Saying goodbye writes to the network, which the main thread must not do. */
    private fun closeInBackground(oldClient: CastClient?, oldServer: CastFileServer?) {
        if (oldClient == null && oldServer == null) return
        Thread {
            runCatching {
                oldClient?.stopApp()
                oldClient?.flush()
                oldClient?.close()
            }
            runCatching { oldServer?.close() }
        }.start()
    }
}
