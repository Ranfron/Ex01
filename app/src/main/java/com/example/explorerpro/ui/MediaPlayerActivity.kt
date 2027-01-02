// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import androidx.core.view.updateLayoutParams
import android.view.ViewGroup
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Icon
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.view.MenuItem
import androidx.core.content.ContextCompat
import android.view.View
import android.view.WindowManager
import android.widget.SeekBar
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.net.MediaStreams
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityMediaPlayerBinding
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.SrtParser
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

        /** Sent by the play / pause button of the picture-in-picture window. */
        private const val ACTION_PIP_TOGGLE = "com.example.explorerpro.PIP_TOGGLE"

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
    private var player: androidx.media3.exoplayer.ExoPlayer? = null
    private var picking = false
    private val pickSubtitle = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        picking = false
        if (uri != null) {
            val name = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
            binding.video.addSubtitle(uri, name ?: "subtitle.srt")
        }
    }
    private val main = Handler(Looper.getMainLooper())
    private var sleepTimer: Runnable? = null
    private var sleepAfterSong = false
    private var controlsShown = true
    private var userSeeking = false

    /** True while the video is in the small picture-in-picture window; the controls are hidden there. */
    private var inPip = false
    private var pipReceiverOn = false

    /** The subtitles of the video that is playing (from an .srt next to it), and whether they are shown. */
    private var cues: List<SrtParser.Cue> = emptyList()
    private var subtitlesOn = true

    /** The play / pause button of the small window sends this. */
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ACTION_PIP_TOGGLE || !::binding.isInitialized) return
            if (binding.video.isPlaying) binding.video.pause() else binding.video.start()
            updatePlayButton()
            updatePipActions()
        }
    }

    /** Keeps the seek bar and the time in step with the video, a few times a second. */
    private val tick = object : Runnable {
        override fun run() {
            if (::binding.isInitialized) {
                syncPip()
                updateProgress()
                updateSubtitle()
            }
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
        val density = resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        listOf<android.view.View>(binding.btnPrev, binding.btnPlay, binding.btnNext).forEach { Effects.press(it) }
        binding.ivAudio.clipToOutline = true // the cover gets the rounded corners of its background
        binding.root.keepClearOfSystemBars { bars ->
            binding.toolbar.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = bars.top }
            binding.tvResume.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = bars.top + px(88) }
            binding.controls.setPadding(px(20) + bars.left, 0, px(20) + bars.right, px(24) + bars.bottom)
        }
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.inflateMenu(R.menu.menu_player)
        binding.toolbar.setOnMenuItemClickListener { onMenuItem(it) }

        binding.video.setOnClickListener { toggleControls() }
        binding.ivAudio.setOnTouchListener(SwipeSteps { direction -> play(index + direction) })
        val gestures = PlayerGestures(this, binding.video, { player }, { PlaybackSettings.videoSpeed(this) },
            { toggleControls() }, { togglePlay() }, { direction -> play(index + direction) }, { binding.ivAudio.isShown })
        binding.video.setOnTouchListener(gestures)
        binding.root.setOnTouchListener(gestures)
        PlayerLook.seek(binding.seek)
        PlayerTools.attach(this, binding.controls, binding.toolbar, binding.video, binding.toolbar.menu) { showQueue() }
        binding.video.onDecoder = { name -> binding.toolbar.menu.findItem(R.id.actDecoder)?.title = name }
        binding.video.onShape = { wide -> if (!binding.ivAudio.isShown) PlayerTools.orient(this, wide) }
        breathe = PlayerLook.breathe(binding.ivAudio)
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
        binding.video.setOnErrorListener {
            Toast.makeText(this, R.string.play_failed, Toast.LENGTH_SHORT).show()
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
        val here = binding.video.currentPosition
        if (here > 0) PlaybackSettings.saveResume(this, paths[index], here)
        index = target
        val file = File(paths[index])
        binding.toolbar.title = file.name
        val isAudio = FileKinds.of(file.name, false) == Kind.AUDIO
        binding.ivAudio.showIf(isAudio)
        if (!isAudio) binding.root.setBackgroundColor(Color.BLACK)
        if (isAudio) showCover(file)
        binding.toolbar.menu.findItem(R.id.actPlayBg)?.isVisible = isAudio
        binding.toolbar.menu.findItem(R.id.actPip)?.isVisible = !isAudio && pipSupported()
        binding.btnPrev.isEnabled = target > 0
        binding.btnNext.isEnabled = target + 1 < paths.size
        if (MusicHub.state.value.active) MusicService.stop(this) // never two players at once
        binding.video.setVideoPath(MediaStreams.playable(file.path) ?: file.path)
        binding.video.start()
        setControls(true)
        scheduleHide()
        binding.toolbar.menu.findItem(R.id.actSubs)?.isVisible = !isAudio
        ambientVideo(if (isAudio) null else file)
        binding.root.findViewWithTag<android.view.View>("tools")?.translationY = if (isAudio) -10000f else 0f
        binding.controls.findViewWithTag<android.view.View>("tools")?.visibility = if (isAudio) android.view.View.GONE else android.view.View.VISIBLE
    }

    /** Looks for movie.srt next to movie.mp4 and, when there is one, shows its lines at the right time. */
    private fun loadSubtitles(file: File, isAudio: Boolean) {
        cues = emptyList()
        binding.tvSubtitle.showIf(false)
        binding.toolbar.menu.findItem(R.id.actSubs)?.isVisible = false
        if (isAudio) return
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                SrtParser.findFor(file)?.let { runCatching { SrtParser.parse(SrtParser.read(it)) }.getOrNull() } ?: emptyList()
            }
            if (paths.getOrNull(index) != file.path) return@launch // another video was chosen meanwhile
            cues = loaded
            binding.toolbar.menu.findItem(R.id.actSubs)?.isVisible = loaded.isNotEmpty()
        }
    }

    private fun updateSubtitle() {
        val cue = if (subtitlesOn && cues.isNotEmpty()) SrtParser.cueAt(cues, binding.video.currentPosition.toLong()) else null
        if (cue == null) {
            binding.tvSubtitle.showIf(false)
        } else {
            if (binding.tvSubtitle.text.toString() != cue.text) binding.tvSubtitle.text = cue.text
            binding.tvSubtitle.showIf(true)
        }
    }

    /** The album picture a song carries. Without one, the plain note icon is shown. */
    private fun showCover(file: File) {
        lifecycleScope.launch {
            val cover = withContext(Dispatchers.IO) { MediaInfo.readCover(file) }
            if (paths.getOrNull(index) != file.path) return@launch
            if (cover != null) {
                binding.ivAudio.imageTintList = null
                binding.ivAudio.setPadding(0, 0, 0, 0)
                binding.ivAudio.setImageBitmap(cover)
                Effects.ambient(binding.root, cover)
                Effects.enter(binding.ivAudio, 0)
            } else {
                binding.ivAudio.imageTintList = ColorStateList.valueOf(Color.WHITE)
                val room = (resources.displayMetrics.density * 56).toInt() // the note sits inside the panel, not edge to edge
                binding.ivAudio.setPadding(room, room, room, room)
                binding.ivAudio.setImageResource(R.drawable.ic_audio)
                binding.root.setBackgroundColor(Color.BLACK)
            }
        }
    }

    private var breathe: android.animation.ObjectAnimator? = null
    private var glowJob: kotlinx.coroutines.Job? = null

    /** Ambient mode: the colours of the current frame glow around the video. */
    private fun ambientVideo(file: File?) {
        glowJob?.cancel()
        if (file == null || android.os.Build.VERSION.SDK_INT < 27) return
        glowJob = lifecycleScope.launch {
            val reader = android.media.MediaMetadataRetriever()
            try {
                val ready = withContext(Dispatchers.IO) { runCatching { reader.setDataSource(file.path) }.isSuccess }
                while (ready) {
                    if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                        val at = binding.video.currentPosition * 1000L
                        val frame = withContext(Dispatchers.IO) {
                            runCatching {
                                reader.getScaledFrameAtTime(at, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 64, 64)
                            }.getOrNull()
                        }
                        if (frame != null) Effects.ambient(binding.root, frame)
                    }
                    kotlinx.coroutines.delay(4000L)
                }
            } finally {
                reader.release()
            }
        }
    }

    /** The playing queue: every file beside this one. */
    private fun showQueue() {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setSingleChoiceItems(paths.map { File(it).name }.toTypedArray(), index) { dialog, which ->
                dialog.dismiss()
                play(which)
            }.show()
    }

    private fun togglePlay() {
        if (binding.video.isPlaying) binding.video.pause() else binding.video.start()
        updatePlayButton()
        setControls(true)
        scheduleHide()
    }

    private fun updatePlayButton() {
        val playing = binding.video.isPlaying
        breathe?.let { if (playing) it.resume() else it.pause() }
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
        showSystemBars(show)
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
        player?.setPlaybackSpeed(PlaybackSettings.videoSpeed(this))
    }

    private fun onMenuItem(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.actPlayBg -> playInBackground()
            R.id.actPip -> enterPip(requirePlaying = false)
            R.id.actSubs -> binding.video.chooseSubtitle {
                picking = true
                pickSubtitle.launch(arrayOf("*/*"))
            }
            R.id.actAudioTrack -> binding.video.chooseAudio()
            R.id.actDecoder -> binding.video.chooseDecoder()
            R.id.actEq -> EqualizerDialog.show(this)
            R.id.actCast -> if (MediaStreams.isStreamed(paths[index])) {
                android.widget.Toast.makeText(this, R.string.stream_only, android.widget.Toast.LENGTH_LONG).show()
            } else {
                CastActivity.start(this, File(paths[index]))
            }
            else -> return false
        }
        return true
    }

    private fun pipSupported(): Boolean = packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /** A video that is playing carries on in a small window when the person leaves the app (Home, or a swipe up). */
    override fun onUserLeaveHint() {
        if (picking) return
        super.onUserLeaveHint()
        enterPip(requirePlaying = true)
    }

    /** Moves the video into the small window. Songs have no picture, so they never go there. */
    private fun enterPip(requirePlaying: Boolean) {
        if (!::binding.isInitialized || isInPictureInPictureMode || !pipSupported()) return
        if (binding.ivAudio.visibility == View.VISIBLE) return
        if (requirePlaying && !binding.video.isPlaying) return
        val (w, h) = PipParams.ratio(player?.videoSize?.width ?: 0, player?.videoSize?.height ?: 0)
        try {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder().setAspectRatio(Rational(w, h)).setActions(pipActions()).build()
            )
        } catch (e: IllegalStateException) {
            // this screen may not go into the small window right now: nothing to do
        }
    }

    /** Shows or hides the controls when the video goes into, or comes back from, the small window. */
    private fun syncPip() {
        val now = isInPictureInPictureMode
        if (now == inPip) return
        inPip = now
        if (now) {
            main.removeCallbacks(hideControls)
            setControls(false)
            if (!pipReceiverOn) {
                ContextCompat.registerReceiver(this, pipReceiver, IntentFilter(ACTION_PIP_TOGGLE), ContextCompat.RECEIVER_NOT_EXPORTED)
                pipReceiverOn = true
            }
            updatePipActions()
        } else {
            stopPipReceiver()
            setControls(true)
            scheduleHide()
        }
    }

    private fun stopPipReceiver() {
        if (!pipReceiverOn) return
        pipReceiverOn = false
        try {
            unregisterReceiver(pipReceiver)
        } catch (e: IllegalArgumentException) {
            // already gone
        }
    }

    /** One button in the small window: play or pause, whichever the video is waiting for. */
    private fun pipActions(): List<RemoteAction> {
        val playing = binding.video.isPlaying
        val title = getString(if (playing) R.string.music_pause else R.string.music_play)
        val intent = PendingIntent.getBroadcast(
            this, 0, Intent(ACTION_PIP_TOGGLE).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val icon = Icon.createWithResource(this, if (playing) R.drawable.ic_media_pause else R.drawable.ic_media_play)
        return listOf(RemoteAction(icon, title, title, intent))
    }

    private fun updatePipActions() {
        if (!::binding.isInitialized || !isInPictureInPictureMode) return
        setPictureInPictureParams(PictureInPictureParams.Builder().setActions(pipActions()).build())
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
            // In the small window the video keeps playing; the progress tick keeps running to notice the way back.
            if (!isInPictureInPictureMode) {
                binding.video.pause()
                main.removeCallbacks(tick)
            }
            main.removeCallbacks(hideControls)
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized) {
            main.removeCallbacks(tick)
            main.post(tick)
            if (wasPlaying && resumeAt > 0 && !binding.video.isPlaying) {
                binding.video.seekTo(resumeAt)
                binding.video.start()
            }
        }
    }

    override fun onDestroy() {
        paths.filter { MediaStreams.isStreamed(it) }.forEach(MediaStreams::release)
        stopPipReceiver()
        main.removeCallbacksAndMessages(null)
        if (::binding.isInitialized) binding.video.release()
        super.onDestroy()
    }
}
