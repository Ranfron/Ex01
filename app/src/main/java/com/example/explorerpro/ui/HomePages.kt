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

    /** Back drops a selection first. */
    fun clearPicked(): Boolean {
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
        gap(body)
        val box = column()
        box.addView(row(null, a.getString(title), null) { onCategory(category) })
        val wait = ProgressBar(a)
        box.addView(wait, LinearLayout.LayoutParams(dp(32), dp(32)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        body.addView(box)
        jobs += a.lifecycleScope.launch {
            val files = load(category).sortedByDescending { it.size }.take(4)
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

    /** The wide band that separates sections. */
    private fun gap(body: LinearLayout) = body.addView(
        View(a).apply { setBackgroundColor(ink and 0x00FFFFFF or 0x12000000) },
        LinearLayout.LayoutParams(-1, dp(8)).apply { setMargins(-dp(16), dp(12), -dp(16), dp(4)) })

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
        val body = column().apply { setPadding(dp(16), dp(16), dp(16), dp(120)); clipToPadding = false }
        host.removeAllViews()
        scroller = ScrollView(a).apply { addView(body) }.also { host.addView(it) }
        bar = selectionBar().also { host.addView(it, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)) }
        return body
    }

    private fun icon(res: Int, color: Int, size: Int, round: Boolean) = ImageView(a).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        background = GradientDrawable().apply {
            setOrientation(GradientDrawable.Orientation.TL_BR)
            setColors(intArrayOf(ColorUtils.blendARGB(color, Color.WHITE, 0.3f), color))
            cornerRadius = dp(if (round) size else 10).toFloat()
        }
        setPadding(dp(size / 4), dp(size / 4), dp(size / 4), dp(size / 4))
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    private fun row(lead: View?, title: CharSequence, sub: CharSequence?, tail: View? = null, click: () -> Unit) = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(64)
        lead?.let { addView(it); (it.layoutParams as LinearLayout.LayoutParams).marginEnd = dp(16) }
        addView(column().apply {
            addView(text(title, 16f))
            sub?.let { addView(text(it, 13f, true)) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(tail ?: text("›", 22f, true))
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
            Cat(R.string.cat_images, R.drawable.ic_image, 0xFF00B884, stat(s, Kind.IMAGE)) { onCategory(Category.IMAGES) },
            Cat(R.string.cat_videos, R.drawable.ic_video, 0xFFFF7A52, stat(s, Kind.VIDEO)) { onCategory(Category.VIDEOS) },
            Cat(R.string.cat_docs, R.drawable.ic_doc, 0xFFA566EE, stat(s, Kind.PDF, Kind.DOC, Kind.TEXT)) { onCategory(Category.DOCS) },
            Cat(R.string.cat_audio, R.drawable.ic_audio, 0xFFFF3B8D, stat(s, Kind.AUDIO)) { onCategory(Category.AUDIO) },
            Cat(R.string.cat_apks, R.drawable.ic_apk, 0xFF4CAF3D, stat(s, Kind.APK)) { onCategory(Category.APKS) },
            Cat(R.string.tool_downloads, R.drawable.ic_download, 0xFF00A6E8, null) { onFolder(downloads) },
            Cat(R.string.cat_archives, R.drawable.ic_archive, 0xFFFF9A36, stat(s, Kind.ARCHIVE)) { onCategory(Category.ARCHIVES) },
            Cat(R.string.grp_more, R.drawable.ic_grid, 0xFFFF4A4F, null) { onTool(0) }
        )
        cats.chunked(4).forEach { four ->
            body.addView(LinearLayout(a).apply {
                four.forEach { c ->
                    addView(column().apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(0, dp(8), 0, dp(12))
                        addView(icon(c.icon, c.color.toInt(), 56, true))
                        addView(text(a.getString(c.label), 13f).apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0) })
                        if (advanced) c.stat?.let { addView(text(it, 10f, true).apply { gravity = Gravity.CENTER }) }
                        setOnClickListener { c.click() }
                        Effects.press(this)
                        if (scrollAt["recent"] == null) Effects.enter(this, cats.indexOf(c))
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }
            })
        }
        gap(body)
        Volumes.list(a).forEach { v ->
            val total = v.root.totalSpace
            if (total <= 0L) return@forEach
            val used = total - v.root.freeSpace
            val card = column().apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1F7BEA.toInt(), 0xFF6A3FE0.toInt()))
                    .apply { cornerRadius = dp(24).toFloat() }
                setPadding(dp(20), dp(16), dp(20), dp(18))
                addView(text(v.label + "  ›", 17f).apply { setTextColor(Color.WHITE) })
                addView(text(a.getString(R.string.storage_used_of, Formatters.size(used), Formatters.size(total)), 13f)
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
        gap(body)
        val recent = column()
        recent.addView(text(a.getString(R.string.scanning), 13f, true))
        body.addView(recent)
        jobs += a.lifecycleScope.launch {
            val files = load(Category.RECENT)
            body.post { restore() }
            recent.removeAllViews()
            if (files.isEmpty()) recent.addView(text(a.getString(R.string.empty_folder), 14f, true))
            files.groupBy { it.file.parent ?: "" }.entries.take(6).forEach { (dir, list) ->
                val name = if (dir == Volumes.primaryRoot().path) Volumes.list(a).firstOrNull()?.label ?: File(dir).name else File(dir).name
                val (art, tint) = when {
                    name.contains("screenshot", true) -> R.drawable.ic_image to 0xFF00B884
                    name.contains("download", true) -> R.drawable.ic_download to 0xFF00A6E8
                    name.contains("camera", true) -> R.drawable.ic_image to 0xFF8A8F98
                    else -> R.drawable.ic_folder_open to 0xFF7CB342
                }
                recent.addView(row(icon(art, tint.toInt(), 32, true), name, null) { onFolder(dir) })
                if (list.all { it.kind == Kind.IMAGE || it.kind == Kind.VIDEO }) {
                    val side = (a.resources.displayMetrics.widthPixels - dp(32)) / 4
                    recent.addView(LinearLayout(a).apply {
                        list.take(4).forEach { e ->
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
                    recent.addView(fileRow(e))
                }
            }
        }
    }

    fun showStorage(fresh: StorageSnapshot? = null) {
        val body = page("storage")
        refresh = { showStorage(fresh) }
        body.setPadding(0, 0, 0, dp(32))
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
        head.addView(white("‹   " + a.getString(R.string.storage), 20f).apply {
            setPadding(0, dp(12), 0, dp(16)); setOnClickListener { showClean() }
        })
        val ring = Donut(a, kinds.map { it.second.toFloat() / total to it.third.toInt() }, dp(22).toFloat())
        head.addView(FrameLayout(a).apply {
            addView(ring)
            addView(column().apply {
                addView(white("${(total - free) * 100 / total}%", 46f))
                addView(white(a.getString(R.string.st_used), 16f))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(230), dp(230)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        head.addView(white(a.getString(R.string.st_available_of, Formatters.size(free), Formatters.size(total)), 16f)
            .apply { setPadding(0, dp(16), 0, 0) })
        body.addView(head)
        if (fresh == null) body.addView(text(a.getString(R.string.scanning), 13f, true).apply { setPadding(dp(20), dp(12), dp(20), 0) })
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
            setText(R.string.clean_up); textSize = 17f; Effects.press(this)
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
        body.addView(text(a.getString(R.string.storage) + "  ›", 18f).apply {
            setOnClickListener { showStorage() }
            setTextColor(blue); gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0)
        })
        body.addView(MaterialButton(a).apply {
            textSize = 17f
            setText(R.string.clean_up)
            setOnClickListener { onTool(R.id.navJunk) }
        }, LinearLayout.LayoutParams(-1, dp(56)).apply { topMargin = dp(24); bottomMargin = dp(16) })
        val s = StorageSnapshots.load(a)
        body.addView(row(null, a.findViewById<TextView>(R.id.navApps).text, null) { onTool(R.id.navApps) })
        section(body, R.string.cat_large, Category.LARGE)
        section(body, R.string.cat_videos, Category.VIDEOS)
        section(body, R.string.cat_apks, Category.APKS)
        listOf(R.id.navDupes to R.string.tool_dupes, R.id.navSimilar to R.string.tool_similar,
            R.id.navTrash to R.string.tool_trash, R.id.navStorage to R.string.tool_storage
        ).forEach { (id, label) -> body.addView(row(null, a.getString(label), null) { onTool(id) }) }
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
