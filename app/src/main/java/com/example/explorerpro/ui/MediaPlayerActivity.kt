// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.MenuItem
import android.view.View
import android.view.WindowManager
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityMediaPlayerBinding
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.MediaInfo
import com.example.explorerpro.media.MusicHub
import com.example.explorerpro.media.EqualizerEngine
import com.example.explorerpro.media.MusicService
import com.example.explorerpro.util.PlaybackSettings
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Plays videos and songs with its own controls: play / pause, previous and next, a seek bar with the time, and a
 * speed chip. The controls fade while the video plays and come back on a tap. The place is remembered, so a video
 * carries on from where it was left, and the screen says so. Songs show their album cover.
 */
class MediaPlayerActivity : AppCompatActivity() {

    companion object {
        /** A saved place closer to the start than this is not worth carrying on from. */
        private const val RESUME_MIN_MS = 5_000

        /** The controls fade this long after the last touch, while the video plays. */
        private const val CONTROLS_HIDE_MS = 3_500L

        private const val PROGRESS_TICK_MS = 250L
        private const val RESUME_CHIP_MS = 3_000L

        fun start(context: Context, file: File, siblings: List<File>) {
            context.startActivity(ViewerArgs.intent(context, MediaPlayerActivity::class.java, file, siblings))
        }
    }

    private lateinit var binding: ActivityMediaPlayerBinding
    private var paths: List<String> = emptyList()
    private var index = 0
    private var resumeAt = 0
    private var wasPlaying = false
    private var player: MediaPlayer? = null
    private val main = Handler(Looper.getMainLooper())
    private var sleepTimer: Runnable? = null
    private var sleepAfterSong = false
    private var controlsShown = true
    private var userSeeking = false

    /** Keeps the seek bar and the time in step with the video, a few times a second. */
    private val tick = object : Runnable {
        override fun run() {
            if (::binding.isInitialized) updateProgress()
            main.postDelayed(this, PROGRESS_TICK_MS)
        }
    }
    private val hideControls = Runnable { setControls(false) }
    private val hideResume = Runnable { binding.tvResume.visibility = View.GONE }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        paths = intent.getStringArrayListExtra(ViewerArgs.EXTRA_PATHS) ?: emptyList()
        if (paths.isEmpty()) {
            finish()
            return
        }
        index = intent.getIntExtra(ViewerArgs.EXTRA_INDEX, 0)

        binding = ActivityMediaPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.inflateMenu(R.menu.menu_player)
        binding.toolbar.setOnMenuItemClickListener { onMenuItem(it) }

        binding.video.setOnClickListener { toggleControls() }
        binding.video.setOnPreparedListener { mp ->
            player = mp
            EqualizerEngine.attach(this, mp.audioSessionId)
            applySpeed()
            val saved = PlaybackSettings.resumeAt(this, paths[index])
            if (saved >= RESUME_MIN_MS) {
                binding.video.seekTo(saved)
                showResume(saved)
            }
            updatePlayButton()
            scheduleHide()
        }
        binding.video.setOnCompletionListener {
            PlaybackSettings.clearResume(this, paths[index])
            if (sleepAfterSong) {
                sleepAfterSong = false
            } else if (index + 1 < paths.size) {
                play(index + 1)
            }
        }
        binding.video.setOnErrorListener { _, _, _ ->
            Toast.makeText(this, R.string.play_failed, Toast.LENGTH_SHORT).show()
            true
        }

        binding.btnPlay.setOnClickListener { togglePlay() }
        binding.btnPrev.setOnClickListener { play(index - 1) }
        binding.btnNext.setOnClickListener { play(index + 1) }
        binding.btnSpeed.setOnClickListener { chooseSpeed() }
        binding.seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) binding.tvTime.text = timeText(progress, seekBar.max)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                userSeeking = true
                main.removeCallbacks(hideControls)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                binding.video.seekTo(seekBar.progress)
                userSeeking = false
                scheduleHide()
            }
        })
        binding.btnSpeed.text = speedText()
        main.post(tick)
        play(index)
    }

    private fun play(target: Int) {
        if (target !in paths.indices) return
        index = target
        val file = File(paths[index])
        binding.toolbar.title = file.name
        val isAudio = FileKinds.of(file.name, false) == Kind.AUDIO
        binding.ivAudio.showIf(isAudio)
        if (isAudio) showCover(file)
        binding.toolbar.menu.findItem(R.id.actPlayBg)?.isVisible = isAudio
        binding.btnPrev.isEnabled = target > 0
        binding.btnNext.isEnabled = target + 1 < paths.size
        if (MusicHub.state.value.active) MusicService.stop(this) // never two players at once
        binding.video.setVideoPath(file.path)
        binding.video.start()
        setControls(true)
        scheduleHide()
    }

    /** The album picture a song carries. Without one, the plain note icon is shown. */
    private fun showCover(file: File) {
        lifecycleScope.launch {
            val cover = withContext(Dispatchers.IO) { MediaInfo.readCover(file) }
            if (paths.getOrNull(index) != file.path) return@launch
            if (cover != null) {
                binding.ivAudio.imageTintList = null
                binding.ivAudio.setImageBitmap(cover)
            } else {
                binding.ivAudio.imageTintList = ColorStateList.valueOf(Color.WHITE)
                binding.ivAudio.setImageResource(R.drawable.ic_audio)
            }
        }
    }

    private fun togglePlay() {
        if (binding.video.isPlaying) binding.video.pause() else binding.video.start()
        updatePlayButton()
        setControls(true)
        scheduleHide()
    }

    private fun updatePlayButton() {
        val playing = binding.video.isPlaying
        binding.btnPlay.setImageResource(if (playing) R.drawable.ic_media_pause else R.drawable.ic_media_play)
        binding.btnPlay.contentDescription = getString(if (playing) R.string.music_pause else R.string.music_play)
    }

    private fun updateProgress() {
        val duration = binding.video.duration.coerceAtLeast(0)
        val position = binding.video.currentPosition.coerceAtLeast(0)
        if (duration > 0) binding.seek.max = duration
        if (!userSeeking) binding.seek.progress = position
        binding.tvTime.text = timeText(position, duration)
        updatePlayButton()
    }

    private fun timeText(position: Int, duration: Int): String = getString(
        R.string.player_time, MediaInfo.duration(position.toLong()), MediaInfo.duration(duration.toLong())
    )

    private fun toggleControls() {
        setControls(!controlsShown)
        if (controlsShown) scheduleHide()
    }

    private fun setControls(show: Boolean) {
        controlsShown = show
        binding.toolbar.showIf(show)
        binding.controls.showIf(show)
        binding.scrimTop.showIf(show)
        binding.scrimBottom.showIf(show)
    }

    /** The controls go away only while the video plays, and never while the person drags the seek bar. */
    private fun scheduleHide() {
        main.removeCallbacks(hideControls)
        if (binding.video.isPlaying && !userSeeking) main.postDelayed(hideControls, CONTROLS_HIDE_MS)
    }

    private fun showResume(ms: Int) {
        binding.tvResume.text = getString(R.string.player_resume, MediaInfo.duration(ms.toLong()))
        binding.tvResume.visibility = View.VISIBLE
        main.removeCallbacks(hideResume)
        main.postDelayed(hideResume, RESUME_CHIP_MS)
    }

    private fun speedText(): String = PlaybackSettings.label(PlaybackSettings.videoSpeed(this)) + "×"

    private fun applySpeed() {
        val mp = player ?: return
        runCatching { mp.playbackParams = PlaybackParams().setSpeed(PlaybackSettings.videoSpeed(this)) }
    }

    private fun onMenuItem(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.actPlayBg -> playInBackground()
            R.id.actSpeed -> chooseSpeed()
            R.id.actSleep -> chooseSleep()
            R.id.actInfo -> InfoDialogs.media(this, File(paths[index]))
            R.id.actEq -> EqualizerDialog.show(this)
            else -> return false
        }
        return true
    }

    /** Hands the songs over to the background service and closes this screen. */
    private fun playInBackground() {
        val songs = paths.filter { FileKinds.of(File(it).name, false) == Kind.AUDIO }
        if (songs.isEmpty()) return
        val start = songs.indexOf(paths[index]).coerceAtLeast(0)
        binding.video.stopPlayback()
        MusicService.start(this, songs.map { File(it) }, start)
        Toast.makeText(this, R.string.music_started, Toast.LENGTH_SHORT).show()
        finish()
    }

    /** Music that runs in the background gets its own speed. Otherwise the video speed is used. */
    private fun chooseSpeed() {
        val music = MusicHub.state.value.active
        val current = if (music) PlaybackSettings.musicSpeed(this) else PlaybackSettings.videoSpeed(this)
        val labels = PlaybackSettings.SPEEDS.map { PlaybackSettings.label(it) + "×" }.toTypedArray()
        val checked = PlaybackSettings.SPEEDS.indexOfFirst { it == current }.coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(if (music) R.string.speed_title_music else R.string.speed_title_video)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                val value = PlaybackSettings.SPEEDS[which]
                if (music) {
                    PlaybackSettings.setMusicSpeed(this, value)
                    MusicService.setSpeed(this, value)
                } else {
                    PlaybackSettings.setVideoSpeed(this, value)
                    applySpeed()
                    binding.btnSpeed.text = speedText()
                }
                dialog.dismiss()
            }
            .show()
    }

    private fun chooseSleep() {
        val labels = arrayOf(
            getString(R.string.sleep_15),
            getString(R.string.sleep_30),
            getString(R.string.sleep_60),
            getString(R.string.sleep_song),
            getString(R.string.sleep_off)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.sleep_title)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> setSleep(15)
                    1 -> setSleep(30)
                    2 -> setSleep(60)
                    3 -> setSleep(-1)
                    else -> setSleep(0)
                }
            }
            .show()
    }

    /** Above 0: pause after that many minutes. -1: pause when this song ends. 0: cancel the timer. */
    private fun setSleep(minutes: Int) {
        if (MusicHub.state.value.active) {
            MusicService.setSleep(this, minutes)
        } else {
            sleepTimer?.let { main.removeCallbacks(it) }
            sleepTimer = null
            sleepAfterSong = false
            when {
                minutes > 0 -> {
                    val timer = Runnable {
                        binding.video.pause()
                        sleepTimer = null
                    }
                    sleepTimer = timer
                    main.postDelayed(timer, minutes * 60_000L)
                }
                minutes < 0 -> sleepAfterSong = true
            }
        }
        Toast.makeText(this, R.string.sleep_set, Toast.LENGTH_SHORT).show()
    }

    override fun onPause() {
        if (::binding.isInitialized) {
            wasPlaying = binding.video.isPlaying
            resumeAt = binding.video.currentPosition
            if (paths.isNotEmpty() && resumeAt > 0) PlaybackSettings.saveResume(this, paths[index], resumeAt)
            binding.video.pause()
            main.removeCallbacks(tick)
            main.removeCallbacks(hideControls)
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) {
            main.removeCallbacks(tick)
            main.post(tick)
            if (wasPlaying && resumeAt > 0) {
                binding.video.seekTo(resumeAt)
                binding.video.start()
            }
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        if (::binding.isInitialized) binding.video.stopPlayback()
        super.onDestroy()
    }
}
