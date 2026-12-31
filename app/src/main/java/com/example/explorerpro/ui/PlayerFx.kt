package com.example.explorerpro.ui

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.media.AudioManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.TextView
import com.example.explorerpro.R
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * meetube's full-screen gestures: double tap to skip, hold for 2x, slide up or down for
 * brightness (left) and volume (right), slide sideways for the next video.
 */
class PlayerGestures(
    private val activity: Activity,
    private val video: ExoVideoView,
    private val player: () -> androidx.media3.exoplayer.ExoPlayer?,
    private val speed: () -> Float,
    private val tap: () -> Unit,
    private val pause: () -> Unit,
    private val step: (Int) -> Unit,
    private val isAudio: () -> Boolean
) : View.OnTouchListener {
    private val px = activity.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    private val audio = activity.getSystemService(AudioManager::class.java)
    private var downX = 0f
    private var downY = 0f
    private var from = 0f
    private var mode = TAP
    private var lastTap = 0L
    private val single = Runnable { tap() }
    private val hold = Runnable {
        if (video.isPlaying) {
            mode = HOLD
            setSpeed(2f)
            show("2×  ▶▶")
        }
    }

    private val hud = TextView(activity).apply {
        setTextColor(Color.WHITE)
        textSize = 16f
        setPadding(dp(20), dp(10), dp(20), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = 32 * px
            setColor(0xB3000000.toInt())
            setStroke(2, 0x33FFFFFF)
        }
        visibility = View.GONE
        val place = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        place.topMargin = dp(96)
        activity.addContentView(this, place)
    }
    private val left = ripple(Gravity.START)
    private val right = ripple(Gravity.END)

    private fun dp(v: Int) = (v * px).toInt()

    /** The half circle that flashes on the side that was double tapped. */
    private fun ripple(side: Int) = View(activity).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x40FFFFFF)
        }
        alpha = 0f
        val place = FrameLayout.LayoutParams(dp(220), dp(220), side or Gravity.CENTER_VERTICAL)
        place.marginStart = -dp(80)
        place.marginEnd = -dp(80)
        activity.addContentView(this, place)
    }

    private fun show(text: String) {
        hud.animate().cancel()
        hud.text = text
        hud.alpha = 1f
        hud.visibility = View.VISIBLE
    }

    private fun fade() {
        hud.animate().alpha(0f).setStartDelay(500L).setDuration(250L).start()
    }

    private fun setSpeed(value: Float) {
        val current = player() ?: return
        current.setPlaybackSpeed(value)
    }

    private fun skip(seconds: Int) {
        video.seekTo((video.currentPosition + seconds * 1000).coerceIn(0, video.duration.coerceAtLeast(0)))
        val wave = if (seconds < 0) left else right
        wave.animate().cancel()
        wave.alpha = 1f
        wave.scaleX = 0.5f
        wave.scaleY = 0.5f
        wave.animate().alpha(0f).scaleX(1.2f).scaleY(1.2f).setDuration(450L).start()
        show(if (seconds < 0) "◀◀  10 s" else "10 s  ▶▶")
        fade()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, e: MotionEvent): Boolean {
        if (v !== video && isAudio()) return false
        val screen = activity.resources.displayMetrics
        val dx = e.rawX - downX
        val dy = e.rawY - downY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX
                downY = e.rawY
                mode = TAP
                v.postDelayed(hold, 450L)
            }
            MotionEvent.ACTION_MOVE -> {
                if (mode == TAP && (abs(dx) > slop || abs(dy) > slop)) {
                    v.removeCallbacks(hold)
                    if (abs(dx) > abs(dy)) {
                        mode = SIDE
                    } else if (downX < screen.widthPixels / 2) {
                        mode = LIGHT
                        from = activity.window.attributes.screenBrightness.let { if (it < 0f) 0.5f else it }
                    } else {
                        mode = SOUND
                        from = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() /
                            audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    }
                }
                if (mode == HOLD) {
                    // slide while holding: 0.5x to 4x in quarter steps
                    val fast = ((2f + dx / (screen.widthPixels * 0.1f) * 0.25f) * 4).roundToInt().coerceIn(2, 16) / 4f
                    setSpeed(fast)
                    show("$fast×  ▶▶")
                }
                val level = from - dy / (screen.heightPixels * 0.6f)
                if (mode == SIDE) video.translationX = dx
                if (mode == LIGHT) {
                    val light = level.coerceIn(0.01f, 1f)
                    val window = activity.window
                    val attributes = window.attributes
                    attributes.screenBrightness = light
                    window.attributes = attributes
                    show("☀  ${(light * 100).roundToInt()}%")
                }
                if (mode == SOUND) {
                    val loud = level.coerceIn(0f, 1f)
                    val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (loud * max).roundToInt(), 0) }
                    show("♪  ${(loud * 100).roundToInt()}%")
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                v.removeCallbacks(hold)
                val up = e.actionMasked == MotionEvent.ACTION_UP
                if (mode == HOLD) {
                    setSpeed(speed())
                    fade()
                } else if (mode == LIGHT || mode == SOUND) {
                    fade()
                } else if (mode == SIDE) {
                    val time = (e.eventTime - e.downTime).coerceAtLeast(1L)
                    val flick = abs(dx) > slop * 2 && abs(dx) / time > 0.3f * px
                    if (up && (abs(dx) > screen.widthPixels * 0.18f || flick)) step(if (dx < 0f) 1 else -1)
                    video.animate().translationX(0f).setDuration(200L).start()
                } else if (up) {
                    if (e.eventTime - lastTap < 280L) {
                        v.removeCallbacks(single)
                        lastTap = 0L
                        if (e.rawX < screen.widthPixels * 0.4f) skip(-10)
                        else if (e.rawX > screen.widthPixels * 0.6f) skip(10)
                        else pause()
                    } else {
                        lastTap = e.eventTime
                        v.postDelayed(single, 280L)
                    }
                }
            }
        }
        return true
    }

    private companion object {
        const val TAP = 0
        const val SIDE = 1
        const val LIGHT = 2
        const val SOUND = 3
        const val HOLD = 4
    }
}

object PlayerLook {
    /** A colourful seek bar with a round white handle. */
    fun seek(bar: SeekBar) {
        val px = bar.resources.displayMetrics.density
        val track = GradientDrawable().apply { setColor(0x40FFFFFF); cornerRadius = 4 * px }
        val colors = intArrayOf(0xFFFF4E8B.toInt(), 0xFF7B5CFF.toInt(), 0xFF3EC5FF.toInt())
        val line = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply { cornerRadius = 4 * px }
        val layers = LayerDrawable(arrayOf(track, ClipDrawable(line, Gravity.START, ClipDrawable.HORIZONTAL)))
        layers.setId(0, android.R.id.background)
        layers.setId(1, android.R.id.progress)
        for (i in 0..1) {
            layers.setLayerHeight(i, (5 * px).toInt())
            layers.setLayerGravity(i, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
        }
        bar.progressTintList = null
        bar.thumbTintList = null
        bar.progressDrawable = layers
        bar.thumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
            setSize((16 * px).toInt(), (16 * px).toInt())
        }
    }

    /** The cover swells gently while the song plays. */
    fun breathe(cover: View): ObjectAnimator {
        val run = ObjectAnimator.ofPropertyValuesHolder(cover,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.05f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.05f))
        run.duration = 2400L
        run.repeatCount = ValueAnimator.INFINITE
        run.repeatMode = ValueAnimator.REVERSE
        run.start()
        return run
    }
}

/** MX-style shortcut row, rotation with full screen, zoom, decoder choice and a touch lock. */
object PlayerTools {
    fun attach(a: android.app.Activity, controls: android.view.ViewGroup, bar: android.view.View, video: ExoVideoView, menu: android.view.Menu, queue: () -> Unit) {
        val px = a.resources.displayMetrics.density
        fun chip(label: String, click: (TextView) -> Unit) = TextView(a).apply {
            text = label
            textSize = 14f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99000000.toInt()) }
            setOnClickListener { click(this) }
            Effects.press(this)
            layoutParams = android.widget.LinearLayout.LayoutParams((48 * px).toInt(), (48 * px).toInt())
                .apply { marginEnd = (10 * px).toInt() }
        }
        val row = android.widget.LinearLayout(a)
        row.setPadding((16 * px).toInt(), (8 * px).toInt(), 0, (8 * px).toInt())
        listOf("EQ" to R.id.actEq, "1X" to R.id.actSpeed, "♪" to R.id.actAudioTrack, "CC" to R.id.actSubs, "PiP" to R.id.actPip)
            .forEach { (label, id) -> row.addView(chip(label) { menu.performIdentifierAction(id, 0) }) }
        row.addView(chip("⟳") {
            val wide = a.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            orient(a, !wide)
        })
        var zoom = 0
        val modes = intArrayOf(0, 4, 3) // fit, crop, stretch
        row.addView(chip("⛶") {
            zoom = (zoom + 1) % modes.size
            video.resizeMode = modes[zoom]
            android.widget.Toast.makeText(a, listOf("Fit", "Crop", "Stretch")[zoom], android.widget.Toast.LENGTH_SHORT).show()
        })
        row.addView(chip("HW") { video.chooseDecoder() })
        fun say(text: String) = android.widget.Toast.makeText(a, text, android.widget.Toast.LENGTH_SHORT).show()
        row.addView(chip("📷") { say(snapshot(a, video) ?: "✕") })
        row.addView(chip("A-B") { say(video.cycleRepeat()) })
        row.addView(chip("☾") {
            video.foreground = if (video.foreground == null) android.graphics.drawable.ColorDrawable(0x8C000000.toInt()) else null
        })
        var flip = 0
        row.addView(chip("⇋") {
            flip = (flip + 1) % 3 // normal, mirror, upside down
            video.videoSurfaceView?.scaleX = if (flip == 1) -1f else 1f
            video.videoSurfaceView?.scaleY = if (flip == 2) -1f else 1f
        })
        row.addView(chip("☰") { queue() })
        row.addView(chip("🔒") { lock(a, controls, bar) })
        val scroll = android.widget.HorizontalScrollView(a)
        scroll.tag = "tools"
        scroll.isHorizontalScrollBarEnabled = false
        scroll.addView(row)
        controls.addView(scroll, 0)
    }

    /** Saves the frame on screen to Pictures/ExplorerPro; returns the file name. */
    private fun snapshot(a: android.app.Activity, video: ExoVideoView): String? = runCatching {
        val frame = (video.videoSurfaceView as android.view.TextureView).bitmap ?: return@runCatching null
        val folder = java.io.File(android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_PICTURES), "ExplorerPro")
        folder.mkdirs()
        val file = java.io.File(folder, "shot_${System.currentTimeMillis()}.jpg")
        file.outputStream().use { frame.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, it) }
        android.media.MediaScannerConnection.scanFile(a, arrayOf(file.path), null, null)
        file.name
    }.getOrNull()

    /** Landscape hides the system bars for true full screen. */
    fun orient(a: android.app.Activity, wide: Boolean) {
        a.requestedOrientation = if (wide) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        val bars = androidx.core.view.WindowCompat.getInsetsController(a.window, a.window.decorView)
        val types = androidx.core.view.WindowInsetsCompat.Type.systemBars()
        bars.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (wide) bars.hide(types) else bars.show(types)
    }

    private fun lock(a: android.app.Activity, controls: View, bar: View) {
        controls.visibility = View.GONE
        bar.visibility = View.GONE
        val cover = FrameLayout(a)
        cover.isClickable = true
        val key = TextView(a)
        key.text = "🔓"
        key.textSize = 26f
        key.setPadding(48, 48, 48, 48)
        key.setOnClickListener {
            (cover.parent as android.view.ViewGroup).removeView(cover)
            controls.visibility = View.VISIBLE
            bar.visibility = View.VISIBLE
        }
        cover.addView(key, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL))
        a.addContentView(cover, FrameLayout.LayoutParams(-1, -1))
    }
}
