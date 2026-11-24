package com.example.explorerpro.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Bundle
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityImageViewerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Full-screen picture viewer: pinch / double-tap to zoom, swipe for the next picture. */
class ImageViewerActivity : AppCompatActivity() {

    companion object {
        private const val KEY_INDEX = "index"

        fun start(context: Context, file: File, siblings: List<File>) {
            context.startActivity(ViewerArgs.intent(context, ImageViewerActivity::class.java, file, siblings))
        }
    }

    private lateinit var binding: ActivityImageViewerBinding
    private var paths: List<String> = emptyList()
    private var index = 0
    private var job: Job? = null
    private var barsVisible = true

    override fun onCreate(savedInstanceState: Bundle?) {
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
        binding.root.applySystemBarPadding()
        binding.toolbar.inflateMenu(R.menu.menu_viewer)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { onMenuItem(it) }
        binding.zoom.onSwipe = { direction -> show(index + direction) }
        binding.zoom.onTap = { setBars(!barsVisible) }

        show(index)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_INDEX, index)
    }

    private fun setBars(visible: Boolean) {
        barsVisible = visible
        binding.toolbar.showIf(visible)
        binding.tvPosition.showIf(visible)
    }

    private fun show(target: Int) {
        if (target !in paths.indices) return
        index = target
        val file = File(paths[index])
        binding.toolbar.title = file.name
        binding.tvPosition.text = getString(R.string.viewer_position, index + 1, paths.size)
        job?.cancel()
        job = lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) { decode(file.path) }
            if (bitmap == null) {
                Toast.makeText(this@ImageViewerActivity, R.string.cannot_open, Toast.LENGTH_SHORT).show()
            } else {
                binding.zoom.setImageBitmap(bitmap)
            }
        }
    }

    private fun onMenuItem(item: MenuItem): Boolean {
        val file = File(paths[index])
        when (item.itemId) {
            R.id.actShare -> FileOpener.share(this, listOf(file))
            R.id.actProps -> Dialogs.properties(this, listOf(file))
            R.id.actOpenWith -> FileOpener.view(this, file, true)
            else -> return false
        }
        return true
    }

    /** Reads the picture at about twice the screen size and turns it upright using its EXIF data. */
    private fun decode(path: String): Bitmap? {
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
        if (degrees == 0f) return bitmap
        val m = Matrix()
        m.postRotate(degrees)
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }
}
