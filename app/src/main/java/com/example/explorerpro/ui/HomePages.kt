package com.example.explorerpro.ui

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import androidx.core.graphics.ColorUtils
import android.content.Context
import android.content.res.ColorStateList
import android.view.animation.DecelerateInterpolator
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.view.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.*
import com.example.explorerpro.util.PlaybackSettings
import com.example.explorerpro.util.Prefs
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.*
import java.io.File

/** The clean start page (categories and recent files) and the Clean page. */
class HomePages(
    private val a: AppCompatActivity,
    private val host: FrameLayout,
    private val onCategory: (Category) -> Unit,
    private val onFolder: (String) -> Unit,
    private val onEntry: (Entry) -> Unit,
    private val onTool: (Int) -> Unit
) {
    private val jobs = mutableListOf<Job>()
    private val picked = LinkedHashMap<String, Entry>()
    private var bar: View? = null
    private var count: TextView? = null
    private var refresh: () -> Unit = {}

    val current: String get() = shown
    fun reload() = refresh()

    fun open(key: String) {
        when {
            key.startsWith("videos") -> showVideos(key.removePrefix("videos").ifEmpty { null })
            key.startsWith("images") -> showVideos(key.removePrefix("images").ifEmpty { null }, true)
            key == "storage" -> showStorage()
        }
    }

    /** Back drops a selection first. */
    fun clearPicked(): Boolean {
        if (shown.startsWith("videos/")) { showVideos(); return true }
        if (shown.startsWith("images/")) { showVideos(images = true); return true }
        if (shown == "videos" || shown == "images") { onTool(-1); return true }
        if (shown == "storage") { showClean(); return true }
        if (picked.isEmpty()) return false
        refresh()
        return true
    }

    private suspend fun load(c: Category): List<Entry> = withContext(Dispatchers.IO) {
        runCatching { MediaQuery.query(a, c, Prefs.showHidden(a)).filter { it.file.exists() } }.getOrDefault(emptyList())
    }

    private fun selectable(view: View, e: Entry, box: CheckBox? = null) {
        val toggle = {
            if (picked.remove(e.path) == null) picked[e.path] = e
            val on = e.path in picked
            if (box != null) box.isChecked = on else view.alpha = if (on) 0.4f else 1f
            bar?.visibility = if (picked.isEmpty()) View.GONE else View.VISIBLE
            count?.text = "✕   " + a.getString(R.string.selected_count, picked.size)
        }
        box?.setOnClickListener { toggle() }
        view.setOnClickListener { if (picked.isEmpty()) onEntry(e) else toggle() }
        view.setOnLongClickListener { toggle(); true }
    }

    private fun fileRow(e: Entry): View {
        val box = CheckBox(a).apply { contentDescription = e.name; setButtonDrawable(R.drawable.pick_circle); buttonTintList = null }
        val lead = icon(Icons.icon(e.kind), a.getColor(Icons.color(e.kind)), 44, false)
        if (Prefs.thumbs(a) && Thumbs.supports(e.kind)) Thumbs.load(a, e, dp(44)) { bitmap ->
            lead.imageTintList = null
            lead.setPadding(0, 0, 0, 0)
            lead.scaleType = ImageView.ScaleType.CENTER_CROP
            lead.clipToOutline = true
            lead.setImageBitmap(bitmap)
        }
        return row(lead, e.name, Formatters.size(e.size), box) {}.also { selectable(it, e, box) }
    }

    var onClip: ((List<File>, Boolean) -> Unit)? = null

    private fun selectionBar() = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(MaterialColors.getColor(host, com.google.android.material.R.attr.colorSurfaceVariant))
        isClickable = true
        visibility = View.GONE
        val label = text("", 15f).apply { setPadding(dp(16), dp(12), dp(16), 0); setOnClickListener { refresh() } }
        count = label
        addView(label)
        val actions = LinearLayout(a)
        fun button(name: Int, art: Int, click: () -> Unit) = actions.addView(
            MaterialButton(a, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(name); textSize = 12f; setIconResource(art)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_TOP; iconPadding = 0
                setOnClickListener { click() }
            }, LinearLayout.LayoutParams(0, dp(68), 1f))
        button(R.string.share, R.drawable.ic_share) { FileOpener.share(a, picked.values.map { it.file }) }
        button(R.string.copy, R.drawable.ic_copy) { onClip?.invoke(picked.values.map { it.file }, false) }
        button(R.string.cut, R.drawable.ic_cut) { onClip?.invoke(picked.values.map { it.file }, true) }
        button(R.string.delete, R.drawable.ic_delete) { confirmDelete() }
        addView(actions)
    }

    private fun confirmDelete() {
        val files = picked.values.map { it.file }
        MaterialAlertDialogBuilder(a)
            .setTitle(a.getString(R.string.selected_count, files.size))
            .setMessage(R.string.pick_trash_note)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                a.lifecycleScope.launch {
                    val failed = withContext(Dispatchers.IO) {
                        val volumes = Volumes.list(a)
                        files.count { !TrashBin.moveToTrash(volumes, it) }
                    }
                    if (failed > 0) Toast.makeText(a, a.getString(R.string.pick_failed, failed), Toast.LENGTH_LONG).show()
                    refresh()
                }
            }.show()
    }

    private fun section(body: LinearLayout, title: Int, category: Category) {
        val box = card()
        box.addView(row(null, a.getString(title), null) { onCategory(category) })
        val wait = skeleton()
        box.addView(wait)
        body.addView(box, cardGap())
        jobs += a.lifecycleScope.launch {
            val files = load(category).sortedByDescending { it.size }.take(4)
            wait.clearAnimation()
            box.removeView(wait)
            if (files.isEmpty()) box.addView(text("✓  " + a.getString(R.string.all_good), 14f, true))
            files.forEach { box.addView(fileRow(it)) }
            restore()
        }
    }
    private fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()
    private val ink get() = MaterialColors.getColor(host, com.google.android.material.R.attr.colorOnSurface)
    private val blue get() = MaterialColors.getColor(host, androidx.appcompat.R.attr.colorPrimary)

    private fun text(t: CharSequence, size: Float, dim: Boolean = false) = TextView(a).apply {
        text = t; textSize = size; setTextColor(ink); alpha = if (dim) 0.65f else 1f
        maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
    }

    private fun card() = column().apply {
        background = Effects.glass(blue, ink, dp(24).toFloat())
        setPadding(dp(12), dp(10), dp(12), dp(10))
    }

    private fun cardGap() = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) }

    /** Grey bars that breathe while files are being found. */
    private fun skeleton() = column().apply {
        repeat(3) {
            val line = View(a)
            line.background = GradientDrawable().apply {
                setColor(ink and 0x00FFFFFF or 0x1A000000)
                cornerRadius = dp(12).toFloat()
            }
            addView(line, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        }
        val pulse = android.view.animation.AlphaAnimation(0.35f, 1f)
        pulse.duration = 700L
        pulse.repeatCount = android.view.animation.Animation.INFINITE
        pulse.repeatMode = android.view.animation.Animation.REVERSE
        startAnimation(pulse)
    }

    private val wide get() = a.resources.configuration.screenWidthDp >= 600

    /** Side margin: content stays a readable width on tablets and in landscape. */
    private val edge get() = maxOf(16, (a.resources.configuration.screenWidthDp - 640) / 2)

    private fun column() = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }

    private val scrollAt = HashMap<String, Int>()
    private var shown = ""
    private var scroller: ScrollView? = null

    private fun restore() {
        val view = scroller ?: return
        val y = scrollAt[shown] ?: return
        view.post { view.scrollTo(0, y) }
    }

    private fun page(key: String): LinearLayout {
        scroller?.let { scrollAt[shown] = it.scrollY }
        shown = key
        jobs.forEach { it.cancel() }
        jobs.clear()
        picked.clear()
        val body = column().apply { setPadding(dp(edge), dp(16), dp(edge), dp(120)); clipToPadding = false }
        host.removeAllViews()
        host.addView(Glow(a), FrameLayout.LayoutParams(-1, dp(380)))
        val view = ScrollView(a)
        view.addView(body)
        var last = 0
        view.viewTreeObserver.addOnScrollChangedListener {
            onScroll?.invoke(view.scrollY - last)
            last = view.scrollY
        }
        host.addView(view)
        scroller = view
        bar = selectionBar().also { host.addView(it, FrameLayout.LayoutParams(-1, -2, Gravity.TOP)) }
        return body
    }

    private fun icon(res: Int, color: Int, size: Int, round: Boolean) = ImageView(a).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        background = GradientDrawable().apply {
            setOrientation(GradientDrawable.Orientation.TL_BR)
            setColors(intArrayOf(ColorUtils.blendARGB(color, Color.WHITE, 0.3f), color))
            cornerRadius = dp(if (round) size * 2 / 5 else 14).toFloat()
        }
        setPadding(dp(size / 4), dp(size / 4), dp(size / 4), dp(size / 4))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    private fun row(lead: View?, title: CharSequence, sub: CharSequence?, tail: View? = null, click: () -> Unit) = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(58)
        lead?.let { addView(it); (it.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(16) }
        addView(column().apply {
            addView(text(title, 14.5f).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
            sub?.let { addView(text(it, 11f, true)) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(tail ?: ImageView(a).apply {
            setImageResource(R.drawable.nav_chevron)
            imageTintList = ColorStateList.valueOf(ink)
            alpha = 0.5f
        })
        setOnClickListener { click() }
        Effects.press(this)
    }

    private fun stat(s: StorageSnapshot?, vararg k: Kind): String? = s?.let { snap ->
        Formatters.size(k.sumOf { snap.bytesByKind[it.ordinal] }) + " | " + k.sumOf { snap.countByKind[it.ordinal] }
    }

    private class Cat(val label: Int, val icon: Int, val color: Long, val stat: String?, val click: () -> Unit)

    fun showRecent(advanced: Boolean, bookmarks: List<String>) {
        val body = page("recent")
        refresh = { showRecent(advanced, bookmarks) }
        val s = StorageSnapshots.load(a)
        val downloads = File(Volumes.primaryRoot(), "Download").path
        val cats = listOf(
            Cat(R.string.cat_images, R.drawable.ic_image, 0xFF00B884, stat(s, Kind.IMAGE)) { showVideos(images = true) },
            Cat(R.string.cat_videos, R.drawable.ic_video, 0xFFFF7A52, stat(s, Kind.VIDEO)) { showVideos() },
            Cat(R.string.tool_downloads, R.drawable.ic_download, 0xFF00A6E8, null) { onFolder(downloads) },
            Cat(R.string.cat_docs, R.drawable.ic_doc, 0xFFA566EE, stat(s, Kind.PDF, Kind.DOC, Kind.TEXT)) { onCategory(Category.DOCS) },
            Cat(R.string.cat_audio, R.drawable.ic_audio, 0xFFFF3B8D, stat(s, Kind.AUDIO)) { onCategory(Category.AUDIO) },
            Cat(R.string.cat_apks, R.drawable.ic_apk, 0xFF4CAF3D, stat(s, Kind.APK)) { onCategory(Category.APKS) },
            Cat(R.string.cat_archives, R.drawable.ic_archive, 0xFFFF9A36, stat(s, Kind.ARCHIVE)) { onCategory(Category.ARCHIVES) },
            Cat(R.string.grp_more, R.drawable.ic_grid, 0xFFFF4A4F, null) { onTool(0) }
        )
        val grid = card()
        body.addView(grid)
        cats.chunked(if (wide) 8 else 4).forEach { four ->
            grid.addView(LinearLayout(a).apply {
                four.forEach { c ->
                    addView(column().apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(0, dp(8), 0, dp(12))
                        addView(icon(c.icon, c.color.toInt(), 58, true))
                        addView(text(a.getString(c.label), 12f).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
                        if (advanced) c.stat?.let { addView(text(it, 11f, true).apply { gravity = Gravity.CENTER }) }
                        setOnClickListener { c.click() }
                        Effects.press(this)
                        if (scrollAt["recent"] == null) Effects.enter(this, cats.indexOf(c))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }
            })
        }
        Volumes.list(a).forEach { v ->
            val total = v.root.totalSpace
            if (total <= 0L) return@forEach
            val used = total - v.root.freeSpace
            val card = column().apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1F7BEA.toInt(), 0xFF6A3FE0.toInt()))
                    .apply { cornerRadius = dp(24).toFloat() }
                setPadding(dp(20), dp(16), dp(20), dp(18))
                addView(text(v.label + "  ›", 15f).apply { setTextColor(Color.WHITE) })
                addView(text(a.getString(R.string.storage_used_of, Formatters.size(used), Formatters.size(total)), 12f)
                    .apply { setTextColor(Color.WHITE); setPadding(0, dp(4), 0, dp(12)) })
                val meter = ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 1000
                    progressTintList = ColorStateList.valueOf(Color.WHITE)
                    progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF)
                }
                addView(meter, LinearLayout.LayoutParams(-1, dp(8)))
                ObjectAnimator.ofInt(meter, "progress", (used * 1000 / total).toInt()).setDuration(900L).start()
                setOnClickListener { onFolder(v.root.path) }
                Effects.press(this)
            }
            body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        if (bookmarks.isNotEmpty()) {
            body.addView(text(a.getString(R.string.bookmarks), 14f, true))
            bookmarks.take(if (advanced) 8 else 3).forEach { p ->
                body.addView(row(icon(R.drawable.ic_folder_open, 0xFFF5A623.toInt(), 40, false), File(p).name, null) { onFolder(p) })
            }
        }
        val recent = column()
        recent.addView(skeleton())
        body.addView(recent)
        jobs += a.lifecycleScope.launch {
            val files = load(Category.RECENT)
            body.post { restore() }
            for (i in 0 until recent.childCount) recent.getChildAt(i).clearAnimation()
            recent.removeAllViews()
            if (files.isEmpty()) recent.addView(text(a.getString(R.string.empty_folder), 14f, true))
            files.groupBy { it.file.parent ?: "" }.entries.take(6).forEach { (dir, list) ->
                val group = card()
                recent.addView(group, cardGap())
                val name = if (dir == Volumes.primaryRoot().path) Volumes.list(a).firstOrNull()?.label ?: File(dir).name else File(dir).name
                val (art, tint) = when {
                    name.contains("screenshot", true) -> R.drawable.ic_image to 0xFF00B884
                    name.contains("download", true) -> R.drawable.ic_download to 0xFF00A6E8
                    name.contains("camera", true) -> R.drawable.ic_image to 0xFF8A8F98
                    else -> R.drawable.ic_folder_open to 0xFF7CB342
                }
                group.addView(row(icon(art, tint.toInt(), 32, true), name, null) { onFolder(dir) })
                if (list.all { it.kind == Kind.IMAGE || it.kind == Kind.VIDEO }) {
                    val per = if (wide) 6 else 4
                    val side = (a.resources.displayMetrics.widthPixels - dp(edge * 2 + 24)) / per
                    group.addView(LinearLayout(a).apply {
                        list.take(per).forEach { e ->
                            val v = ImageView(a).apply {
                                scaleType = ImageView.ScaleType.CENTER_CROP
                                background = GradientDrawable().apply { cornerRadius = dp(8).toFloat() }
                                clipToOutline = true
                                contentDescription = e.name
                                selectable(this, e)
                            }
                            addView(v, LinearLayout.LayoutParams(side - dp(4), side - dp(4)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
                            Thumbs.load(a, e, side) { v.setImageBitmap(it) }
                        }
                    })
                } else list.take(3).forEach { e ->
                    group.addView(fileRow(e))
                }
            }
        }
    }

    fun showStorage(fresh: StorageSnapshot? = null) {
        val body = page("storage")
        refresh = { showStorage(fresh) }
        body.setPadding(0, 0, 0, dp(110))
        val root = Volumes.primaryRoot()
        val total = root.totalSpace.coerceAtLeast(1L)
        val free = root.freeSpace
        val snap = fresh ?: StorageSnapshots.load(a)
        fun sum(vararg k: Kind): Long = snap?.let { s -> k.sumOf { s.bytesByKind[it.ordinal] } } ?: 0L
        val kinds = mutableListOf(
            Triple(R.string.cat_images, sum(Kind.IMAGE), 0xFF00C192),
            Triple(R.string.cat_videos, sum(Kind.VIDEO), 0xFFF4822D),
            Triple(R.string.cat_audio, sum(Kind.AUDIO), 0xFFFF5590),
            Triple(R.string.cat_docs, sum(Kind.PDF, Kind.DOC, Kind.TEXT), 0xFFFFC933),
            Triple(R.string.cat_archives, sum(Kind.ARCHIVE), 0xFF86C12A),
            Triple(R.string.cat_apks, sum(Kind.APK), 0xFF35D6E8))
        val other = (total - free - kinds.sumOf { it.second }).coerceAtLeast(0L)
        kinds.add(Triple(R.string.st_other, other, 0xFFD3D9E3))
        fun white(t: String, size: Float) = text(t, size).apply { setTextColor(Color.WHITE); gravity = Gravity.CENTER }
        val head = column().apply {
            val r = dp(32).toFloat()
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1F7BEA.toInt(), 0xFF6A3FE0.toInt()))
                .apply { cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r) }
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
        head.addView(white("‹   " + a.getString(R.string.storage), 18f).apply {
            setPadding(0, dp(12), 0, dp(16)); setOnClickListener { showClean() }
        })
        val ring = Donut(a, kinds.map { it.second.toFloat() / total to it.third.toInt() }, dp(22).toFloat())
        head.addView(FrameLayout(a).apply {
            addView(ring)
            addView(column().apply {
                addView(white("${(total - free) * 100 / total}%", 46f))
                addView(white(a.getString(R.string.st_used), 15f))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(230), dp(230)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        head.addView(white(a.getString(R.string.st_available_of, Formatters.size(free), Formatters.size(total)), 15f)
            .apply { setPadding(0, dp(16), 0, 0) })
        body.addView(head)
        if (fresh == null) body.addView(text(a.getString(R.string.scanning), 12f, true).apply { setPadding(dp(20), dp(12), dp(20), 0) })
        (kinds + Triple(R.string.st_free, free, 0x66888888L)).chunked(2).forEachIndexed { i, two ->
            body.addView(LinearLayout(a).apply {
                setPadding(dp(20), dp(20), dp(12), 0)
                two.forEach { (label, bytes, color) ->
                    addView(View(a).apply {
                        background = GradientDrawable().apply { setColor(color.toInt()); cornerRadius = dp(6).toFloat() }
                    }, LinearLayout.LayoutParams(dp(20), dp(20)))
                    addView(text(a.getString(label) + ": " + Formatters.size(bytes), 14f).apply { setPadding(dp(10), 0, 0, 0) },
                        LinearLayout.LayoutParams(0, -2, 1f))
                }
                Effects.enter(this, i * 2)
            })
        }
        body.addView(MaterialButton(a).apply {
            setText(R.string.clean_up); textSize = 15f; Effects.press(this)
            setOnClickListener { onTool(R.id.navJunk) }
        }, LinearLayout.LayoutParams(-1, dp(56)).apply { setMargins(dp(20), dp(28), dp(20), 0) })
        if (fresh == null) {
            jobs += a.lifecycleScope.launch {
                val done = withContext(Dispatchers.IO) {
                    runCatching {
                        StorageSnapshots.fromScan(root, StorageScan.scan(root, 1) { _, _ -> }).also { StorageSnapshots.save(a, it) }
                    }.getOrNull()
                }
                if (done != null) showStorage(done)
            }
        }
    }

    /** Two soft lights whose colours walk round the wheel (meetube's page glow). */
    internal class Glow(context: Context) : View(context) {
        private val paint = Paint()
        private var hue = 215f
        private val walk = ValueAnimator.ofFloat(0f, 360f).apply {
            duration = 30_000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener {
                val next = (215f + it.animatedValue as Float) % 360f
                if (kotlin.math.abs(next - hue) >= 2f) { hue = next; invalidate() }
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            walk.start()
        }

        override fun onDetachedFromWindow() {
            walk.cancel()
            super.onDetachedFromWindow()
        }

        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, visibility)
            if (visibility == VISIBLE) walk.resume() else walk.pause()
        }

        private fun light(canvas: Canvas, x: Float, y: Float, tone: Float) {
            val color = Color.HSVToColor(floatArrayOf(tone, 0.8f, 0.95f)) and 0x00FFFFFF
            paint.shader = RadialGradient(x, y, width * 0.85f, intArrayOf(color or 0x50000000, color or 0x1C000000, color),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }

        override fun onDraw(canvas: Canvas) {
            light(canvas, width * 0.05f, 0f, hue)
            light(canvas, width.toFloat(), height * 0.12f, (hue + 120f) % 360f)
        }
    }

    var onScroll: ((Int) -> Unit)? = null

    /** Coloured ring that sweeps in. */
    private class Donut(context: Context, private val parts: List<Pair<Float, Int>>, private val stroke: Float) : View(context) {
        private var grow = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            val run = ValueAnimator.ofFloat(0f, 1f)
            run.duration = 900L
            run.interpolator = DecelerateInterpolator()
            run.addUpdateListener { grow = it.animatedValue as Float; invalidate() }
            run.start()
        }

        override fun onDraw(canvas: Canvas) {
            val box = RectF(stroke, stroke, width - stroke, height - stroke)
            paint.color = 0x40FFFFFF
            canvas.drawArc(box, 0f, 360f, false, paint)
            var at = -90f
            for ((share, color) in parts) {
                val sweep = 360f * share * grow
                paint.color = color
                canvas.drawArc(box, at, sweep, false, paint)
                at += sweep
            }
        }
    }

    private var order = 0

    private fun badge(label: String, color: Int) = TextView(a).apply {
        text = label
        textSize = 10f
        setTextColor(Color.WHITE)
        setPadding(dp(6), dp(1), dp(6), dp(1))
        background = GradientDrawable().apply { setColor(color); cornerRadius = dp(4).toFloat() }
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) }
    }

    private fun tile(w: Int, height: Int) = ImageView(a).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = GradientDrawable().apply { setColor(0x33888888); cornerRadius = dp(8).toFloat() }
        clipToOutline = true
        layoutParams = FrameLayout.LayoutParams(w, height)
    }

    /** A frame from a little way in: the very first one is usually black. */
    private fun frame(path: String): Bitmap? = runCatching {
        val reader = android.media.MediaMetadataRetriever()
        try {
            reader.setDataSource(path)
            val length = reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val found = reader.getFrameAtTime(length * 150, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            found?.let { Bitmap.createScaledBitmap(it, 320, (320f * it.height / it.width).toInt().coerceAtLeast(1), true) }
        } finally {
            reader.release()
        }
    }.getOrNull()

    private val types = setOf("mkv", "mp4", "webm", "avi", "mov", "m4v", "3gp", "flv", "wmv", "mpg", "mpeg", "m2ts")
    private var disk: List<Entry>? = null
    private var diskAt = 0L
    private val frames = HashMap<String, Bitmap>()
    private val scanned = HashSet<String>()

    /** Every video file on storage. Walked once and reused for a minute, so a second visit is instant. */
    private suspend fun onDisk(): List<Entry> {
        val known = disk
        if (known != null && System.currentTimeMillis() - diskAt < 60_000L) return known
        val found = withContext(Dispatchers.IO) {
            val blocked = File(Volumes.primaryRoot(), "Android").path
            val hidden = Prefs.showHidden(a)
            Volumes.list(a).flatMap { volume ->
                volume.root.walkTopDown()
                    .onEnter { it.path != blocked && (hidden || it == volume.root || !it.name.startsWith(".")) }
                    .filter { it.isFile && it.extension.lowercase() in types }
                    .map { Entry.of(it) }
                    .toList()
            }.distinctBy { it.path }
        }
        disk = found
        diskAt = System.currentTimeMillis()
        return found
    }

    /** Lengths and heights from the phone's media index. */
    private suspend fun mediaMeta(): Map<String, Pair<Long, Int>> = withContext(Dispatchers.IO) {
        val meta = HashMap<String, Pair<Long, Int>>()
        runCatching {
            a.contentResolver.query(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                arrayOf("_data", "duration", "height"), null, null, null)?.use { c ->
                while (c.moveToNext()) meta[c.getString(0) ?: ""] = c.getLong(1) to c.getInt(2)
            }
        }
        meta
    }

    /** Folders that hold videos or photos, then what is inside one folder. Opens at once from the media index; the whole storage follows behind. */
    fun showVideos(dir: String? = null, images: Boolean = false) {
        val kind = if (images) "images" else "videos"
        val body = page(kind + (dir ?: ""))
        refresh = { showVideos(dir, images) }
        val title = dir?.let { File(it).name } ?: a.getString(if (images) R.string.cat_images else R.string.cat_videos)
        body.addView(LinearLayout(a).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48)
            addView(text("\u2039  " + title, 18f).apply { setOnClickListener { if (dir == null) onTool(-1) else showVideos(images = images) } },
                LinearLayout.LayoutParams(0, -2, 1f))
            addView(text("\u21C5", 22f).apply {
                setPadding(dp(16), dp(8), dp(8), dp(8))
                setOnClickListener {
                    MaterialAlertDialogBuilder(a).setSingleChoiceItems(arrayOf("A \u2192 Z", "Z \u2192 A", "Date", "Size"), order) { d, which ->
                        d.dismiss()
                        order = which
                        showVideos(dir, images)
                    }.show()
                }
            })
        })
        val list = column()
        list.addView(skeleton())
        body.addView(list)
        jobs += a.lifecycleScope.launch {
            val meta = if (images) emptyMap<String, Pair<Long, Int>>() else mediaMeta()
            val quick = load(if (images) Category.IMAGES else Category.VIDEOS)
            draw(list, dir, images, quick, meta)
            if (images) return@launch
            // The rest of the storage is walked once; only what the index missed gets added.
            val full = onDisk()
            val have = quick.mapTo(HashSet()) { it.path }
            val extra = full.filter { it.path !in have }
            if (extra.isNotEmpty()) draw(list, dir, images, quick + extra, meta)
            if (quick.isEmpty() && extra.isEmpty()) list.addView(text(a.getString(R.string.empty_folder), 14f, true))
            val unindexed = full.map { it.path }.filter { it !in meta && scanned.add(it) }
            if (unindexed.isNotEmpty()) {
                android.media.MediaScannerConnection.scanFile(a, unindexed.toTypedArray(), null, null)
            }
        }
    }

    /** Fills one list. Thumbnails load in the background, so rows never wait for them. */
    private suspend fun draw(list: LinearLayout, dir: String?, images: Boolean, all: List<Entry>, meta: Map<String, Pair<Long, Int>>) {
        for (i in 0 until list.childCount) list.getChildAt(i).clearAnimation()
        list.removeAllViews()
        if (dir == null) {
            all.groupBy { it.file.parent ?: "" }.toList().sortedBy { File(it.first).name.lowercase() }.forEach { (path, group) ->
                val art = if (images) tile(dp(64), dp(56)).also { v -> Thumbs.load(a, group.first(), dp(64)) { v.setImageBitmap(it) } }
                else icon(R.drawable.ic_folder_open, 0xFF4A5260.toInt(), 56, false)
                if (images) art.layoutParams = LinearLayout.LayoutParams(dp(64), dp(56))
                val info = "${group.size}  |  " + Formatters.size(group.sumOf { it.size })
                val line = row(art, File(path).name, info) { showVideos(path, images) }
                line.setPadding(0, dp(4), 0, dp(4))
                list.addView(line)
            }
            restore()
            return
        }
        val inside = all.filter { it.file.parent == dir }
        val sorted = when (order) {
            1 -> inside.sortedByDescending { it.name.lowercase() }
            2 -> inside.sortedByDescending { it.modified }
            3 -> inside.sortedByDescending { it.size }
            else -> inside.sortedBy { it.name.lowercase() }
        }
        if (images) {
            val per = if (wide) 6 else 3
            val side = (a.resources.displayMetrics.widthPixels - dp(edge * 2)) / per
            sorted.chunked(per).forEach { few ->
                list.addView(LinearLayout(a).apply {
                    few.forEach { e ->
                        val v = tile(side - dp(4), side - dp(4))
                        addView(v, LinearLayout.LayoutParams(side - dp(4), side - dp(4)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
                        Thumbs.load(a, e, side) { v.setImageBitmap(it) }
                        selectable(v, e)
                    }
                })
            }
            restore()
            return
        }
        val files = sorted.map { it.file }
        val pending = mutableListOf<Pair<ImageView, String>>()
        sorted.forEach { e ->
            val (length, tall) = meta[e.path] ?: (0L to 0)
            val thumb = tile(dp(128), dp(72))
            pending += thumb to e.path
            val shot = FrameLayout(a)
            shot.addView(thumb)
            if (length > 0) shot.addView(badge(MediaInfo.duration(length), 0xB3000000.toInt()),
                FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(4), dp(4)) })
            val seen = PlaybackSettings.resumeAt(a, e.path)
            val name = text(e.name, 13.5f).apply {
                maxLines = 3
                ellipsize = android.text.TextUtils.TruncateAt.END
                if (seen > 0) setTextColor(blue)
            }
            val tags = LinearLayout(a)
            tags.setPadding(0, dp(4), 0, 0)
            if (File(dir, e.file.nameWithoutExtension + ".srt").exists()) tags.addView(badge("SRT", 0xFF22B573.toInt()))
            if (tall > 0) tags.addView(badge("${tall}p", 0xFF4A4F58.toInt()))
            tags.addView(badge(Formatters.size(e.size), 0xFF4A4F58.toInt()))
            if (seen > 0) tags.addView(badge("\u25B6 " + MediaInfo.duration(seen.toLong()), 0xFF2F6FE0.toInt()))
            val words = column()
            words.addView(name)
            words.addView(tags)
            val line = LinearLayout(a)
            line.gravity = Gravity.CENTER_VERTICAL
            line.setPadding(0, dp(6), 0, dp(6))
            line.addView(shot)
            line.addView(words, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
            line.addView(text("\u22EE", 20f).apply {
                setPadding(dp(12), dp(12), dp(4), dp(12))
                setOnClickListener {
                    MaterialAlertDialogBuilder(a).setItems(arrayOf("Info", a.getString(R.string.share), a.getString(R.string.delete))) { _, which ->
                        when (which) {
                            0 -> MediaDetails.show(a, e.file)
                            1 -> FileOpener.share(a, listOf(e.file))
                            else -> {
                                picked.clear()
                                picked[e.path] = e
                                confirmDelete()
                            }
                        }
                    }.show()
                }
            })
            line.setOnClickListener { MediaPlayerActivity.start(a, e.file, files) }
            Effects.press(line)
            list.addView(line)
        }
        restore()
        if (pending.isNotEmpty()) jobs += a.lifecycleScope.launch {
            for ((view, path) in pending) {
                val picture = frames[path] ?: withContext(Dispatchers.IO) { frame(path) }?.also { frames[path] = it }
                if (picture != null) view.setImageBitmap(picture)
            }
        }
    }

    fun showClean() {
        val body = page("clean")
        refresh = { showClean() }
        val root = Volumes.primaryRoot()
        val total = root.totalSpace.coerceAtLeast(1L)
        val used = total - root.freeSpace
        val part = used.toFloat() / total
        val ring = object : View(a) {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(14).toFloat() }
            override fun onDraw(c: Canvas) {
                val box = RectF(dp(8).toFloat(), dp(8).toFloat(), width - dp(8).toFloat(), height - dp(8).toFloat())
                p.color = ink; p.alpha = 30; c.drawArc(box, 0f, 360f, false, p)
                p.color = blue; c.drawArc(box, -90f, 360f * part, false, p)
            }
        }
        ring.setOnClickListener { showStorage() }
        body.addView(FrameLayout(a).apply {
            addView(ring)
            addView(column().apply {
                gravity = Gravity.CENTER
                addView(text("${(part * 100).toInt()}%", 44f).apply { gravity = Gravity.CENTER })
                addView(text(a.getString(R.string.storage_used_of, Formatters.size(used), Formatters.size(total)), 12f, true).apply { gravity = Gravity.CENTER })
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(220), dp(220)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        body.addView(text(a.getString(R.string.storage) + "  ›", 15f).apply {
            setOnClickListener { showStorage() }
            setTextColor(blue); gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0)
        })
        body.addView(MaterialButton(a).apply {
            textSize = 15f
            setText(R.string.clean_up)
            setOnClickListener { onTool(R.id.navJunk) }
        }, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(24); bottomMargin = dp(16) })
        val s = StorageSnapshots.load(a)
        section(body, R.string.cat_large, Category.LARGE)
        section(body, R.string.cat_videos, Category.VIDEOS)
        section(body, R.string.cat_apks, Category.APKS)
        listOf(
            Triple(R.id.navDupes, R.drawable.ic_copy, 0xFF5E9BFF), Triple(R.id.navSimilar, R.drawable.ic_image, 0xFF00B884),
            Triple(R.id.navTrash, R.drawable.ic_delete, 0xFFFF5A5F), Triple(R.id.navStorage, R.drawable.ic_stats, 0xFFA566EE),
            Triple(R.id.navApps, R.drawable.ic_apk, 0xFF4CAF3D)
        ).forEach { (id, art, tint) ->
            body.addView(row(icon(art, tint.toInt(), 40, false), a.findViewById<TextView>(id).text, null) { onTool(id) })
        }
    }
}

/** Thin line between list rows; grid tiles get none. */
class RowDivider(private val d: Float) : androidx.recyclerview.widget.RecyclerView.ItemDecoration() {
    private val paint = Paint().apply { color = 0x26888888 }
    override fun onDrawOver(c: Canvas, parent: androidx.recyclerview.widget.RecyclerView, state: androidx.recyclerview.widget.RecyclerView.State) {
        val grid = parent.layoutManager as? androidx.recyclerview.widget.GridLayoutManager
        if (grid != null && grid.spanCount > 1) return
        for (i in 0 until parent.childCount) {
            val v = parent.getChildAt(i)
            c.drawRect(v.left + 72 * d, v.bottom - d, v.right - 16 * d, v.bottom.toFloat(), paint)
        }
    }
}
