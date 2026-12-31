// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import androidx.core.view.updateLayoutParams
import android.view.ViewGroup
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.animation.ValueAnimator
import android.media.ExifInterface
import android.os.Bundle
import androidx.recyclerview.widget.LinearLayoutManager
import android.text.format.DateFormat
import android.os.Looper
import android.os.Handler
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityImageViewerBinding
import com.example.explorerpro.fs.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

/** Full-screen picture viewer: pinch / double-tap to zoom, swipe for the next picture. */
class ImageViewerActivity : AppCompatActivity() {

    companion object {
        private const val KEY_INDEX = "index"
        private const val SLIDE_MS = 4_000L

        fun start(context: Context, file: File, siblings: List<File>) {
            context.startActivity(ViewerArgs.intent(context, ImageViewerActivity::class.java, file, siblings))
        }
    }

    private lateinit var binding: ActivityImageViewerBinding
    private var paths: List<String> = emptyList()
    private var index = 0
    private var job: Job? = null
    private var barsVisible = true
    private lateinit var strip: FilmstripAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        paths = intent.getStringArrayListExtra(ViewerArgs.EXTRA_PATHS) ?: emptyList()
        if (paths.isEmpty()) {
            finish()
            return
        }
        index = savedInstanceState?.getInt(KEY_INDEX) ?: intent.getIntExtra(ViewerArgs.EXTRA_INDEX, 0)

        binding = ActivityImageViewerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val density = resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        binding.root.keepClearOfSystemBars { bars ->
            binding.toolbar.setPadding(bars.left, bars.top, bars.right, 0)
            binding.tvPosition.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = bars.top + px(72) }
            binding.panel.setPadding(px(16) + bars.left, px(32), px(16) + bars.right, px(12) + bars.bottom)
        }
        showSystemBars(true)
        binding.toolbar.inflateMenu(R.menu.menu_viewer)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { onMenuItem(it) }
        binding.zoom.onSwipe = { direction -> show(index + direction) }
        binding.zoom.canSwipe = { direction -> index + direction in paths.indices }
        binding.zoom.onTap = { setBars(!barsVisible) }
        strip = FilmstripAdapter(paths, lifecycleScope) { target -> show(target) }
        binding.rvFilmstrip.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        binding.rvFilmstrip.adapter = strip

        show(index)
    }

    private val main = Handler(Looper.getMainLooper())
    private var slideshow = false
    private val nextSlide = object : Runnable {
        override fun run() {
            if (!slideshow || paths.isEmpty()) return
            show((index + 1) % paths.size)
            main.postDelayed(this, SLIDE_MS)
        }
    }

    private fun toggleSlideshow() {
        slideshow = !slideshow
        main.removeCallbacks(nextSlide)
        if (slideshow) main.postDelayed(nextSlide, SLIDE_MS)
        Toast.makeText(this, if (slideshow) R.string.slideshow_on else R.string.slideshow_off, Toast.LENGTH_SHORT).show()
    }

    override fun onPause() {
        slideshow = false
        main.removeCallbacks(nextSlide)
        super.onPause()
    }

    /** The name, the date and the size of the picture on screen, under the picture. */
    private fun updatePanel(file: File) {
        binding.tvFileName.text = file.name
        val date = DateFormat.getMediumDateFormat(this).format(Date(file.lastModified()))
        binding.tvFileInfo.text = getString(R.string.viewer_info, Formatters.size(file.length()), date)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_INDEX, index)
    }

    private fun setBars(visible: Boolean) {
        barsVisible = visible
        binding.toolbar.showIf(visible)
        binding.tvPosition.showIf(visible)
        binding.panel.showIf(visible)
        showSystemBars(visible)
    }

    private fun show(target: Int) {
        if (target !in paths.indices) return
        index = target
        val file = File(paths[index])
        binding.toolbar.title = file.name
        binding.tvPosition.text = getString(R.string.viewer_position, index + 1, paths.size)
        updatePanel(file)
        strip.select(index)
        binding.rvFilmstrip.smoothScrollToPosition(index)
        job?.cancel()
        job = lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { decode(file.path) }
            if (bitmap == null) {
                binding.zoom.translationX = 0f
                binding.zoom.alpha = 1f
                Toast.makeText(this@ImageViewerActivity, R.string.cannot_open, Toast.LENGTH_SHORT).show()
            } else {
                binding.zoom.setImageBitmap(bitmap)
                Effects.ambient(binding.root, bitmap)
                binding.zoom.sharpSource = sharpSources[file.path]
                if (ValueAnimator.areAnimatorsEnabled()) {
                    binding.zoom.alpha = 0f
                    binding.zoom.animate().alpha(1f).translationX(0f).setDuration(180L).start()
                } else {
                    binding.zoom.translationX = 0f
                    binding.zoom.alpha = 1f
                }
            }
        }
    }

    private fun onMenuItem(item: MenuItem): Boolean {
        val file = File(paths[index])
        when (item.itemId) {
            R.id.actShare -> FileOpener.share(this, listOf(file))
            R.id.actProps -> Dialogs.properties(this, listOf(file))
            R.id.actOpenWith -> FileOpener.view(this, file, true)
            R.id.actInfo -> InfoDialogs.image(this, file)
            R.id.actSlideshow -> toggleSlideshow()
            R.id.actCast -> CastActivity.start(this, file)
            else -> return false
        }
        return true
    }

    /** Reads the picture at about twice the screen size and turns it upright using its EXIF data. */
    /** What [decode] found out about each file it read at a smaller size: zoomed in, the file is read again in parts. */
    private val sharpSources = java.util.concurrent.ConcurrentHashMap<String, ZoomImageView.SharpSource>()

    private fun decode(path: String): Bitmap? {
        sharpSources.remove(path)
        val dm = resources.displayMetrics
        val limit = minOf(3072, maxOf(dm.widthPixels, dm.heightPixels) * 2)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > limit || bounds.outHeight / sample > limit) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = BitmapFactory.decodeFile(path, options) ?: return null
        val degrees = try {
            @Suppress("DEPRECATION")
            val orientation = ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) {
            0f
        }
        if (sample > 1) sharpSources[path] = ZoomImageView.SharpSource(path, sample, degrees.toInt(), bounds.outWidth, bounds.outHeight)
        if (degrees == 0f) return bitmap
        val m = Matrix()
        m.postRotate(degrees)
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }
}
