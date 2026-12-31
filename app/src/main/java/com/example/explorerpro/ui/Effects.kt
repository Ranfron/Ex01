package com.example.explorerpro.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.view.ViewGroup
import android.graphics.*
import android.graphics.drawable.*
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.EdgeEffect
import androidx.recyclerview.widget.RecyclerView

/** Motion and glow, after the ones in meetube. */
object Effects {
    /** Shrinks under the finger and springs back; the click still happens. */
    @SuppressLint("ClickableViewAccessibility")
    fun press(v: View) {
        v.setOnTouchListener { view, e ->
            val action = e.actionMasked
            val down = action == MotionEvent.ACTION_DOWN
            if (down || action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                val size = if (down) 0.94f else 1f
                view.animate().scaleX(size).scaleY(size).setStartDelay(0).setDuration(if (down) 80L else 300L)
                    .setInterpolator(OvershootInterpolator(3f)).start()
            }
            false
        }
    }

    /** Slides up and fades in, one after another. */
    fun enter(v: View, order: Int) {
        v.alpha = 0f
        v.translationY = 32f * v.resources.displayMetrics.density
        v.animate().alpha(1f).translationY(0f).setStartDelay(order * 35L).setDuration(320L)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    /** A ring of colour turns once round the screen when search opens. */
    fun searchGlow(root: ViewGroup) {
        val w = root.width.toFloat()
        val h = root.height.toFloat()
        if (w <= 0f) return
        val px = root.resources.displayMetrics.density
        val colors = intArrayOf(0xFFFF6A88.toInt(), 0xFFFFB86B.toInt(), 0xFFB45CFF.toInt(), 0xFF5E9BFF.toInt(), 0xFF4FD8FF.toInt(), 0xFFFF6A88.toInt())
        val sweep = SweepGradient(w / 2, h / 2, colors, null)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 12 * px
            shader = sweep
            maskFilter = BlurMaskFilter(10 * px, BlurMaskFilter.Blur.NORMAL)
        }
        val turn = Matrix()
        var at = 0f
        val edge = object : View(root.context) {
            override fun onDraw(canvas: Canvas) {
                turn.setRotate(360f * at, w / 2, h / 2)
                sweep.setLocalMatrix(turn)
                paint.alpha = (255 * kotlin.math.sin(Math.PI * at)).toInt().coerceIn(0, 255)
                canvas.drawRoundRect(0f, 0f, w, h, 32 * px, 32 * px, paint)
            }
        }
        edge.layout(0, 0, w.toInt(), h.toInt())
        root.overlay.add(edge)
        val run = ValueAnimator.ofFloat(0f, 1f)
        run.duration = 1400L
        run.addUpdateListener { at = it.animatedValue as Float; edge.invalidate() }
        run.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                root.overlay.remove(edge)
            }
        })
        run.start()
    }

    /** A glass card: faint fill, a wash of the accent from one corner, and a hairline. */
    fun glass(accent: Int, ink: Int, radius: Float): GradientDrawable {
        val tint = accent and 0x00FFFFFF
        val fill = ink and 0x00FFFFFF
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(tint or 0x2E000000, fill or 0x0E000000, fill or 0x08000000)).apply {
            cornerRadius = radius
            setStroke(2, tint or 0x40000000)
        }
    }

    /** The cover, blurred and deepened, glows behind the player. */
    fun ambient(root: View, cover: Bitmap) {
        // Some decoders hand out GPU-only bitmaps, which cannot be scaled directly.
        val small = runCatching {
            val soft = if (cover.config == Bitmap.Config.HARDWARE) cover.copy(Bitmap.Config.ARGB_8888, false) else cover
            Bitmap.createScaledBitmap(soft, 5, 9, true)
        }.getOrNull() ?: return
        val glow = BitmapDrawable(root.resources, small)
        val tone = ColorMatrix().apply { setSaturation(1.8f) }
        tone.postConcat(ColorMatrix().apply { setScale(0.45f, 0.45f, 0.45f, 1f) })
        glow.isFilterBitmap = true
        glow.colorFilter = ColorMatrixColorFilter(tone)
        val now = root.background
        val old = (now as? TransitionDrawable)?.getDrawable(1) ?: now ?: ColorDrawable(Color.BLACK)
        val fade = TransitionDrawable(arrayOf(old, glow))
        root.background = fade
        fade.startTransition(700)
    }
}

/** Lists stretch past their ends and spring back. */
class BounceEdges : RecyclerView.EdgeEffectFactory() {
    override fun createEdgeEffect(view: RecyclerView, direction: Int): EdgeEffect = object : EdgeEffect(view.context) {
        private val sign = if (direction == RecyclerView.EdgeEffectFactory.DIRECTION_BOTTOM) -1f else 1f
        private val upright = direction == RecyclerView.EdgeEffectFactory.DIRECTION_TOP ||
            direction == RecyclerView.EdgeEffectFactory.DIRECTION_BOTTOM

        private fun pull(by: Float) {
            if (upright) view.translationY += sign * by * view.height * 0.25f
        }

        override fun onPull(deltaDistance: Float) = pull(deltaDistance)
        override fun onPull(deltaDistance: Float, displacement: Float) = pull(deltaDistance)
        override fun onRelease() {
            view.animate().translationY(0f).setDuration(380L).setInterpolator(OvershootInterpolator()).start()
        }
        override fun onAbsorb(velocity: Int) {
            if (upright) view.translationY = sign * velocity * 0.015f
            onRelease()
        }
        override fun draw(canvas: Canvas): Boolean = false
        override fun isFinished(): Boolean = true
    }
}

/** Left or right on the video or the cover moves through the list; a tap still counts as a tap. */
class SwipeSteps(private val step: (Int) -> Unit) : View.OnTouchListener {
    private var x = 0f
    private var y = 0f
    private var dragging = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouch(v: View, e: MotionEvent): Boolean {
        val slop = android.view.ViewConfiguration.get(v.context).scaledTouchSlop
        val dx = e.rawX - x
        val dy = e.rawY - y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x = e.rawX
                y = e.rawY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) dragging = kotlin.math.abs(dx) > slop && kotlin.math.abs(dx) > kotlin.math.abs(dy)
                if (dragging) v.translationX = dx
            }
            MotionEvent.ACTION_UP -> {
                val far = kotlin.math.abs(dx)
                val time = (e.eventTime - e.downTime).coerceAtLeast(1L)
                val flick = far > slop * 2 && far / time > 0.3f * v.resources.displayMetrics.density
                if (dragging && (far > v.width * 0.18f || flick)) {
                    val direction = if (dx < 0f) 1 else -1
                    v.translationX = direction * v.width * 0.3f
                    step(direction)
                    v.animate().translationX(0f).setStartDelay(0).setDuration(200L).start()
                } else if (dragging) {
                    v.animate().translationX(0f).setStartDelay(0).setDuration(200L).start()
                } else if (far < slop && kotlin.math.abs(dy) < slop) {
                    v.performClick()
                }
            }
            MotionEvent.ACTION_CANCEL -> v.translationX = 0f
        }
        return true
    }
}
