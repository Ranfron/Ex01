// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.media

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import com.example.explorerpro.util.PlaybackSettings
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.media.PlaybackParams
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.example.explorerpro.R
import com.example.explorerpro.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** What the music service is doing, for any screen that wants to know. */
object MusicHub {
    data class State(
        val active: Boolean = false,
        val playing: Boolean = false,
        val title: String = "",
        val index: Int = 0,
        val count: Int = 0,
        val artist: String = "",
        val cover: Bitmap? = null
    )

    internal val mutable = MutableStateFlow(State())
    val state: StateFlow<State> get() = mutable
}

/**
 * Plays a list of songs in the background, with a notification (previous / play-pause / next / stop), headset and
 * Bluetooth buttons, and the usual manners: it pauses for a phone call, ducks for a short sound, and stops
 * when the headphones are pulled out.
 */
class MusicService : Service() {

    private var player: MediaPlayer? = null
    private var paths: List<String> = emptyList()
    private var index = 0
    private var prepared = false
    private var wantsToPlay = false
    private var resumeAfterFocus = false
    private var title = ""
    private var artist = ""
    private var cover: Bitmap? = null
    private var sleepTimer: Runnable? = null
    private var sleepAfterSong = false

    private lateinit var session: MediaSession
    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private val main = Handler(Looper.getMainLooper())

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        ensureChannel(this)
        session = MediaSession(this, "ExplorerProMusic").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = resume()
                override fun onPause() = pause()
                override fun onSkipToNext() = next()
                override fun onSkipToPrevious() = previous()
                override fun onStop() = stopSelf()
            })
            isActive = true
        }
        ContextCompat.registerReceiver(
            this, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                // a startForegroundService() call has to be answered with startForeground() right away
                goForeground(buildNotification())
                val list = intent.getStringArrayListExtra(EXTRA_PATHS) ?: arrayListOf()
                paths = list.filter { File(it).isFile }
                if (paths.isEmpty()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                playTrack(intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, paths.size - 1))
            }

            ACTION_TOGGLE -> if (player?.isPlaying == true) pause() else resume()
            ACTION_SPEED -> {
                PlaybackSettings.setMusicSpeed(this, intent.getFloatExtra(EXTRA_SPEED, 1f))
                applySpeed()
            }
            ACTION_SLEEP -> scheduleSleep(intent.getIntExtra(EXTRA_MINUTES, 0))
            ACTION_NEXT -> next()
            ACTION_PREVIOUS -> previous()
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    // ───────────────────────────── playing ─────────────────────────────

    private fun playTrack(target: Int) {
        if (target !in paths.indices) {
            stopSelf()
            return
        }
        index = target
        val file = File(paths[index])
        title = file.nameWithoutExtension
        artist = ""
        cover = null
        prepared = false
        wantsToPlay = true
        player?.release()
        val p = MediaPlayer()
        player = p
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            p.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK) // the music goes on with the screen off
            p.setDataSource(file.path)
            p.setOnPreparedListener {
                prepared = true
                runCatching { it.playbackParams = PlaybackParams().setSpeed(PlaybackSettings.musicSpeed(this@MusicService)) }
                EqualizerEngine.attach(this, it.audioSessionId)
                if (wantsToPlay && requestFocus()) it.start()
                publish()
            }
            p.setOnCompletionListener {
                if (sleepAfterSong) {
                    sleepAfterSong = false
                    pause()
                } else {
                    next(auto = true)
                }
            }
            p.setOnErrorListener { _, _, _ ->
                skipBroken()
                true
            }
            p.prepareAsync()
        } catch (_: Exception) {
            skipBroken()
            return
        }
        readTags(file, index)
        publish()
    }

    /** A song that cannot be played: go on with the next one, or stop at the end of the list. */
    private fun skipBroken() {
        if (index + 1 < paths.size) playTrack(index + 1) else stopSelf()
    }

    private fun next(auto: Boolean = false) {
        if (index + 1 < paths.size) {
            playTrack(index + 1)
        } else if (auto) {
            stopSelf() // the list is finished
        }
    }

    private fun previous() {
        val p = player
        // like most players: a second into the song, "previous" starts the song again
        if (p != null && prepared && p.currentPosition > 3000) p.seekTo(0) else if (index > 0) playTrack(index - 1)
    }

    private fun pause() {
        wantsToPlay = false
        resumeAfterFocus = false
        player?.takeIf { prepared && it.isPlaying }?.pause()
        publish()
    }

    private fun resume() {
        wantsToPlay = true
        val p = player ?: return
        if (prepared && !p.isPlaying && requestFocus()) p.start()
        publish()
    }

    // ───────────────────────────── audio focus ─────────────────────────────

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        val p = player ?: return@OnAudioFocusChangeListener
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> pause() // another music app took over
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> { // a call or a voice message: come back afterwards
                resumeAfterFocus = wantsToPlay
                if (prepared && p.isPlaying) p.pause()
                publish()
            }

            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> p.setVolume(0.25f, 0.25f)
            AudioManager.AUDIOFOCUS_GAIN -> {
                p.setVolume(1f, 1f)
                if (resumeAfterFocus && prepared && !p.isPlaying) p.start()
                resumeAfterFocus = false
                publish()
            }
        }
    }

    private fun requestFocus(): Boolean {
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener, main)
            .build()
            .also { focusRequest = it }
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    // ───────────────────────────── title, artist, notification ─────────────────────────────

    /** Reads the song's own title and artist (off the main thread) and shows them if the same song still plays. */
    private fun readTags(file: File, forIndex: Int) {
        Thread {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                val t = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty()
                val a = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
                val picture = retriever.embeddedPicture
                val art = picture?.let { BitmapFactory.decodeByteArray(it, 0, it.size, BitmapFactory.Options().apply { inSampleSize = 2 }) }
                main.post {
                    if (index == forIndex && player != null) {
                        if (t.isNotBlank()) title = t
                        artist = a
                        cover = art
                        publish()
                    }
                }
            } catch (_: Exception) {
                // no tags: the file name stays as the title
            } finally {
                retriever.release()
            }
        }.start()
    }

    /** minutes above 0: pause after that long. -1: pause when this song ends. 0: cancel the timer. */
    private fun scheduleSleep(minutes: Int) {
        sleepTimer?.let { main.removeCallbacks(it) }
        sleepTimer = null
        sleepAfterSong = false
        when {
            minutes > 0 -> {
                val timer = Runnable {
                    pause()
                    sleepTimer = null
                }
                sleepTimer = timer
                main.postDelayed(timer, minutes * 60_000L)
            }
            minutes < 0 -> sleepAfterSong = true
        }
    }

    private fun applySpeed() {
        val p = player ?: return
        runCatching { p.playbackParams = PlaybackParams().setSpeed(PlaybackSettings.musicSpeed(this)) }
    }

    private fun isPlaying(): Boolean = prepared && player?.isPlaying == true

    /** Tells the lock screen / headset (session), the notification and the rest of the app what is going on. */
    private fun publish() {
        val playing = isPlaying()
        val position = if (prepared) (player?.currentPosition ?: 0).toLong() else 0L
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_STOP
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, position, if (playing) 1f else 0f)
                .build()
        )
        val duration = if (prepared) (player?.duration ?: 0).toLong() else 0L
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration)
                .build()
        )
        MusicHub.mutable.value = MusicHub.State(
            active = true, playing = playing, title = title, index = index, count = paths.size,
            artist = artist, cover = cover
        )
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun action(icon: Int, label: Int, action: String, code: Int): Notification.Action {
        val intent = PendingIntent.getService(
            this, code, Intent(this, MusicService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Action.Builder(Icon.createWithResource(this, icon), getString(label), intent).build()
    }

    private fun buildNotification(): Notification {
        val playing = isPlaying()
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val line = if (artist.isNotBlank()) artist else if (paths.size > 1) getString(R.string.music_position, index + 1, paths.size) else ""
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_music)
            .setContentTitle(title.ifEmpty { getString(R.string.app_name) })
            .setContentText(line)
            .setContentIntent(open)
            .setLargeIcon(cover)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(R.drawable.ic_media_prev, R.string.music_prev, ACTION_PREVIOUS, 10))
            .addAction(
                if (playing) action(R.drawable.ic_media_pause, R.string.music_pause, ACTION_TOGGLE, 11)
                else action(R.drawable.ic_media_play, R.string.music_play, ACTION_TOGGLE, 11)
            )
            .addAction(action(R.drawable.ic_media_next, R.string.music_next, ACTION_NEXT, 12))
            .addAction(action(R.drawable.ic_media_stop, R.string.music_stop, ACTION_STOP, 13))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun goForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            stopSelf() // e.g. the system does not allow it from the background
        }
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(noisy)
        } catch (_: Exception) {
        }
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        player?.release()
        player = null
        session.isActive = false
        session.release()
        MusicHub.mutable.value = MusicHub.State()
        super.onDestroy()
    }

    companion object {
        const val ACTION_PLAY = "com.example.explorerpro.music.PLAY"
        const val ACTION_TOGGLE = "com.example.explorerpro.music.TOGGLE"
        const val ACTION_NEXT = "com.example.explorerpro.music.NEXT"
        const val ACTION_PREVIOUS = "com.example.explorerpro.music.PREVIOUS"
        const val ACTION_STOP = "com.example.explorerpro.music.STOP"
        const val EXTRA_PATHS = "paths"
        const val EXTRA_INDEX = "index"
        const val ACTION_SPEED = "com.example.explorerpro.music.SPEED"
        const val ACTION_SLEEP = "com.example.explorerpro.music.SLEEP"
        const val EXTRA_SPEED = "speed"
        const val EXTRA_MINUTES = "minutes"
        private const val CHANNEL_ID = "music"
        private const val NOTIFICATION_ID = 2002
        private const val MAX_LIST = 1000 // keeps the Intent small

        /** Starts playing [files] from [index] in the background. Call it while the app is on screen. */
        fun start(activity: Activity, files: List<File>, index: Int) {
            if (files.isEmpty()) return
            val from = (index - MAX_LIST / 2).coerceAtLeast(0)
            val part = files.subList(from, minOf(files.size, from + MAX_LIST))
            // since Android 13 the notification with the buttons needs the user's OK; the music plays either way
            if (Build.VERSION.SDK_INT >= 33 &&
                activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                activity.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
            }
            val intent = Intent(activity, MusicService::class.java)
                .setAction(ACTION_PLAY)
                .putStringArrayListExtra(EXTRA_PATHS, ArrayList(part.map { it.path }))
                .putExtra(EXTRA_INDEX, index - from)
            ContextCompat.startForegroundService(activity, intent)
        }

        /** Stops the music (for example because the built-in player starts something else). */
        fun setSpeed(context: Context, speed: Float) {
            context.startService(Intent(context, MusicService::class.java).setAction(ACTION_SPEED).putExtra(EXTRA_SPEED, speed))
        }

        fun setSleep(context: Context, minutes: Int) {
            context.startService(Intent(context, MusicService::class.java).setAction(ACTION_SLEEP).putExtra(EXTRA_MINUTES, minutes))
        }

        fun stop(context: Context) {
            if (!MusicHub.state.value.active) return
            context.startService(Intent(context, MusicService::class.java).setAction(ACTION_STOP))
        }

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(CHANNEL_ID, context.getString(R.string.music_channel_name), NotificationManager.IMPORTANCE_LOW)
                channel.description = context.getString(R.string.music_channel_desc)
                channel.setShowBadge(false)
                manager.createNotificationChannel(channel)
            }
        }
    }
}
