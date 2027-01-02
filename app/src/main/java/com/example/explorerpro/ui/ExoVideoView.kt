package com.example.explorerpro.ui

import android.content.Context
import android.net.Uri
import android.util.AttributeSet
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.ui.PlayerView
import com.example.explorerpro.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.Locale

/** ExoPlayer with the few VideoView calls the player screen uses, plus track and subtitle choice. */
@androidx.annotation.OptIn(UnstableApi::class)
class ExoVideoView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : PlayerView(context, attrs) {
    // The FFmpeg extension steps in for audio the phone cannot decode (EAC3, AC3, DTS).
    private val store = context.getSharedPreferences("player", Context.MODE_PRIVATE)
    private var decoder = store.getInt("decoder", 1) // 0 HW, 1 HW+, 2 SW
    private var triedSoftware = false
    private var triedPartial = false
    var onShape: ((Boolean) -> Unit)? = null
    private val selector = MediaCodecSelector { mime, secure, tunneling ->
        val all = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
        val picked = when (decoder) {
            0 -> all.filter { it.hardwareAccelerated }
            2 -> all.filter { it.softwareOnly }
            else -> all
        }
        picked.ifEmpty { all }
    }
    private val exo = ExoPlayer.Builder(context, DefaultRenderersFactory(context)
        .setMediaCodecSelector(selector)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        .setEnableDecoderFallback(true))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .build()
    private var ready = false
    private var onReady: ((ExoPlayer) -> Unit)? = null
    private var onEnd: (() -> Unit)? = null
    private var onFail: (() -> Unit)? = null

    init {
        useController = false
        player = exo
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && !ready) {
                    ready = true
                    onReady?.invoke(exo)
                }
                if (playbackState == Player.STATE_ENDED) onEnd?.invoke()
            }

            override fun onPlayerError(error: PlaybackException) {
                // A file the chip cannot handle gets one more try on the software decoder.
                val item = exo.currentMediaItem
                val broken = error.errorCode in 2000..3999 // reading or parsing the file
                if (broken && ready && exo.isCurrentMediaItemSeekable && recovered < 3) {
                    recovered++
                    exo.prepare()
                    exo.seekTo(goodPosition.toLong())
                    say("That part is not in the file yet")
                } else if (broken && !triedPartial && item != null) {
                    triedPartial = true
                    load(item, exo.currentPosition, MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)
                    exo.prepare()
                } else if (decoder != 2 && !triedSoftware) {
                    triedSoftware = true
                    decoder = 2
                    announce()
                    exo.prepare()
                } else onFail?.invoke()
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0) onShape?.invoke(videoSize.width > videoSize.height)
            }
        })
    }

    fun setOnPreparedListener(listener: (ExoPlayer) -> Unit) { onReady = listener }
    fun setOnCompletionListener(listener: () -> Unit) { onEnd = listener }
    fun setOnErrorListener(listener: () -> Unit) { onFail = listener }

    val isPlaying: Boolean
        get() = exo.playWhenReady && exo.playbackState != Player.STATE_ENDED && exo.playbackState != Player.STATE_IDLE
    val currentPosition: Int get() = exo.currentPosition.toInt()
    val duration: Int get() = if (exo.duration == C.TIME_UNSET) -1 else exo.duration.toInt()

    var path = ""
        private set
    private var goodPosition = 0
    private var recovered = 0

    private fun say(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()

    fun seekTo(ms: Int) {
        if (ready && !exo.isCurrentMediaItemSeekable) {
            say("This file has no index, so it cannot skip")
            return
        }
        if (ready) goodPosition = currentPosition
        exo.seekTo(ms.toLong())
    }
    fun start() {
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
        exo.play()
    }
    fun pause() = exo.pause()
    fun stopPlayback() = exo.stop()
    fun release() = exo.release()

    fun setVideoPath(path: String) {
        ready = false
        this.path = path
        goodPosition = 0
        recovered = 0
        triedSoftware = false
        triedPartial = false
        clearRepeat()
        decoder = store.getInt("decoder", 1)
        announce()
        val file = File(path)
        // Subtitle files named like the video are offered automatically.
        val beside = file.parentFile?.listFiles { f ->
            f.name.startsWith(file.nameWithoutExtension) && f.extension.lowercase() in listOf("srt", "vtt", "ass", "ssa")
        }.orEmpty()
        val uri = if (path.startsWith("/")) Uri.fromFile(file) else Uri.parse(path)
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .clearOverrides().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        load(MediaItem.Builder().setUri(uri)
            .setSubtitleConfigurations(beside.map { subtitle(Uri.fromFile(it), it.name, 0) }).build(), 0L)
        exo.prepare()
    }

    private fun subtitle(uri: Uri, name: String, flags: Int) = MediaItem.SubtitleConfiguration.Builder(uri)
        .setMimeType(when (name.substringAfterLast('.').lowercase()) {
            "vtt" -> MimeTypes.TEXT_VTT
            "ass", "ssa" -> MimeTypes.TEXT_SSA
            else -> MimeTypes.APPLICATION_SUBRIP
        })
        .setLabel(name).setSelectionFlags(flags).build()

    /** Adds a file picked by hand and switches to it. */
    fun addSubtitle(uri: Uri, name: String) {
        val item = exo.currentMediaItem ?: return
        val old = item.localConfiguration?.subtitleConfigurations.orEmpty()
            .map { it.buildUpon().setSelectionFlags(0).build() }
        val at = exo.currentPosition
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        load(item.buildUpon()
            .setSubtitleConfigurations(old + subtitle(uri, name, C.SELECTION_FLAG_DEFAULT)).build(), at)
        exo.prepare()
    }

    private var loopA = -1
    private var loopB = -1
    private val loop = object : Runnable {
        override fun run() {
            if (loopB < 0) return
            if (currentPosition >= loopB) seekTo(loopA)
            postDelayed(this, 200L)
        }
    }

    /** First press marks A, the second marks B and repeats, the third stops. */
    fun cycleRepeat(): String {
        if (loopA < 0) {
            loopA = currentPosition
            return "A ✓"
        }
        if (loopB < 0 && currentPosition > loopA) {
            loopB = currentPosition
            post(loop)
            return "A-B ⟳"
        }
        clearRepeat()
        return "A-B ✕"
    }

    private fun clearRepeat() {
        loopA = -1
        loopB = -1
        removeCallbacks(loop)
    }

    var onDecoder: ((String) -> Unit)? = null

    private fun announce() {
        onDecoder?.invoke(listOf("HW", "HW+", "SW")[decoder.coerceIn(0, 2)])
    }

    /** Local Matroska files get the reader that can always skip. */
    private fun load(item: MediaItem, at: Long, flags: Int = 0) {
        if (path.startsWith("/") && path.substringAfterLast('.').lowercase() in listOf("mkv", "webm")) {
            exo.setMediaSource(DefaultMediaSourceFactory(context, ClusterSeekExtractor.factory(path, flags)).createMediaSource(item), at)
        } else {
            exo.setMediaItem(item, at)
        }
    }

    fun chooseDecoder() {
        MaterialAlertDialogBuilder(context)
            .setSingleChoiceItems(arrayOf("HW decoder", "HW+ decoder", "SW decoder"), decoder) { dialog, which ->
                dialog.dismiss()
                decoder = which
                announce()
                store.edit().putInt("decoder", which).apply()
                val at = exo.currentPosition
                exo.stop()
                exo.prepare()
                exo.seekTo(at)
            }.show()
    }

    fun chooseAudio() = choose(C.TRACK_TYPE_AUDIO, R.string.trk_audio, null)
    fun chooseSubtitle(pickFile: () -> Unit) = choose(C.TRACK_TYPE_TEXT, R.string.trk_subs, pickFile)

    private fun choose(type: Int, title: Int, pickFile: (() -> Unit)?) {
        val tracks = exo.currentTracks.groups.filter { it.type == type }.flatMap { g -> (0 until g.length).map { g to it } }
        val names = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        var checked = -1
        if (pickFile != null) {
            names += context.getString(R.string.trk_off)
            actions += {
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, true).build()
            }
            checked = 0
        }
        tracks.forEach { (group, i) ->
            val f = group.getTrackFormat(i)
            if (group.isTrackSelected(i)) checked = names.size
            val parts = listOfNotNull(
                f.label, f.language?.let { Locale.forLanguageTag(it).displayLanguage },
                f.sampleMimeType?.substringAfter('/')?.uppercase(), if (f.channelCount > 0) "${f.channelCount} ch" else null)
            names += (if (group.isTrackSupported(i)) "" else "✕ ") + parts.joinToString(" | ").ifEmpty { "${names.size + 1}" }
            actions += {
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(type, false)
                    .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i)).build()
            }
        }
        if (pickFile != null) {
            names += context.getString(R.string.trk_file)
            actions += pickFile
        }
        MaterialAlertDialogBuilder(context).setTitle(title)
            .setSingleChoiceItems(names.toTypedArray(), checked) { dialog, which ->
                dialog.dismiss()
                actions[which]()
            }.show()
    }
}
