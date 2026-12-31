package com.example.explorerpro.ui

import android.content.Context
import android.net.Uri
import android.util.AttributeSet
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.explorerpro.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.Locale

/** ExoPlayer with the few VideoView calls the player screen uses, plus track and subtitle choice. */
@androidx.annotation.OptIn(UnstableApi::class)
class ExoVideoView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : PlayerView(context, attrs) {
    // The FFmpeg extension steps in for audio the phone cannot decode (EAC3, AC3, DTS).
    private val exo = ExoPlayer.Builder(context, DefaultRenderersFactory(context)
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
                onFail?.invoke()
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

    fun seekTo(ms: Int) = exo.seekTo(ms.toLong())
    fun start() {
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
        exo.play()
    }
    fun pause() = exo.pause()
    fun stopPlayback() = exo.stop()
    fun release() = exo.release()

    fun setVideoPath(path: String) {
        ready = false
        val file = File(path)
        // Subtitle files named like the video are offered automatically.
        val beside = file.parentFile?.listFiles { f ->
            f.name.startsWith(file.nameWithoutExtension) && f.extension.lowercase() in listOf("srt", "vtt", "ass", "ssa")
        }.orEmpty()
        val uri = if (path.startsWith("/")) Uri.fromFile(file) else Uri.parse(path)
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .clearOverrides().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build()
        exo.setMediaItem(MediaItem.Builder().setUri(uri)
            .setSubtitleConfigurations(beside.map { subtitle(Uri.fromFile(it), it.name, 0) }).build())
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
        exo.setMediaItem(item.buildUpon()
            .setSubtitleConfigurations(old + subtitle(uri, name, C.SELECTION_FLAG_DEFAULT)).build(), at)
        exo.prepare()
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
