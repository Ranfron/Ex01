package com.example.explorerpro.ui

import android.content.Context
import android.os.Bundle
import android.view.WindowManager
import android.widget.MediaController
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityMediaPlayerBinding
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Kind
import java.io.File

/** Plays videos and songs with the system player widgets; a finished song starts the next one. */
class MediaPlayerActivity : AppCompatActivity() {

    companion object {
        fun start(context: Context, file: File, siblings: List<File>) {
            context.startActivity(ViewerArgs.intent(context, MediaPlayerActivity::class.java, file, siblings))
        }
    }

    private lateinit var binding: ActivityMediaPlayerBinding
    private var paths: List<String> = emptyList()
    private var index = 0
    private var resumeAt = 0

    override fun onCreate(savedInstanceState: Bundle?) {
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

        val controller = MediaController(this)
        controller.setPrevNextListeners({ play(index + 1) }, { play(index - 1) })
        binding.video.setMediaController(controller)
        binding.video.setOnCompletionListener {
            if (index + 1 < paths.size) play(index + 1)
        }
        binding.video.setOnErrorListener { _, _, _ ->
            Toast.makeText(this, R.string.play_failed, Toast.LENGTH_SHORT).show()
            true
        }
        play(index)
    }

    private fun play(target: Int) {
        if (target !in paths.indices) return
        index = target
        val file = File(paths[index])
        binding.toolbar.title = file.name
        binding.ivAudio.showIf(FileKinds.of(file.name, false) == Kind.AUDIO)
        binding.video.setVideoPath(file.path)
        binding.video.start()
    }

    override fun onPause() {
        if (::binding.isInitialized) {
            resumeAt = binding.video.currentPosition
            binding.video.pause()
        }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::binding.isInitialized && resumeAt > 0) {
            binding.video.seekTo(resumeAt)
            binding.video.start()
        }
    }

    override fun onDestroy() {
        if (::binding.isInitialized) binding.video.stopPlayback()
        super.onDestroy()
    }
}
