package com.example.explorerpro.ui

import android.content.res.ColorStateList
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
            count?.text = a.getString(R.string.selected_count, picked.size)
        }
        box?.setOnClickListener { toggle() }
        view.setOnClickListener { if (picked.isEmpty()) onEntry(e) else toggle() }
        view.setOnLongClickListener { toggle(); true }
    }

    private fun fileRow(e: Entry): View {
        val box = CheckBox(a).apply { contentDescription = e.name }
        val lead = icon(Icons.icon(e.kind), a.getColor(Icons.color(e.kind)), 44, false)
        return row(lead, e.name, Formatters.size(e.size), box) {}.also { selectable(it, e, box) }
    }

    private fun selectionBar() = LinearLayout(a).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(8), dp(8), dp(8))
        setBackgroundColor(MaterialColors.getColor(host, com.google.android.material.R.attr.colorSurfaceVariant))
        isClickable = true
        visibility = View.GONE
        val label = text("", 15f)
        count = label
        addView(label, LinearLayout.LayoutParams(0, -2, 1f))
        fun button(name: Int, click: () -> Unit) = addView(
            MaterialButton(a).apply { setText(name); setOnClickListener { click() } },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        button(R.string.share) { FileOpener.share(a, picked.values.map { it.file }) }
        button(R.string.delete) { confirmDelete() }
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

    private fun page(): LinearLayout {
        jobs.forEach { it.cancel() }
        jobs.clear()
        picked.clear()
        val body = column().apply { setPadding(dp(16), dp(16), dp(16), dp(24)) }
        host.removeAllViews()
        host.addView(ScrollView(a).apply { addView(body) })
        bar = selectionBar().also { host.addView(it, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)) }
        return body
    }

    private fun icon(res: Int, color: Int, size: Int, round: Boolean) = ImageView(a).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(Color.WHITE)
        background = GradientDrawable().apply {
            setColor(color)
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
    }

    private fun stat(s: StorageSnapshot?, vararg k: Kind): String? = s?.let { snap ->
        Formatters.size(k.sumOf { snap.bytesByKind[it.ordinal] }) + " | " + k.sumOf { snap.countByKind[it.ordinal] }
    }

    private class Cat(val label: Int, val icon: Int, val color: Long, val stat: String?, val click: () -> Unit)

    fun showRecent(advanced: Boolean, bookmarks: List<String>) {
        val body = page()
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
                        addView(text(a.getString(c.label), 13f).apply { setPadding(0, dp(8), 0, 0) })
                        if (advanced) c.stat?.let { addView(text(it, 10f, true)) }
                        setOnClickListener { c.click() }
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                }
            })
        }
        gap(body)
        Volumes.list(a).forEach { v ->
            val total = v.root.totalSpace
            if (total <= 0L) return@forEach
            val used = a.getString(R.string.storage_used_of, Formatters.size(total - v.root.freeSpace), Formatters.size(total))
            body.addView(row(icon(R.drawable.ic_storage, 0xFF2E9FB5.toInt(), 44, false), v.label, used) { onFolder(v.root.path) })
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
            recent.removeAllViews()
            if (files.isEmpty()) recent.addView(text(a.getString(R.string.empty_folder), 14f, true))
            files.groupBy { it.file.parent ?: "" }.entries.take(6).forEach { (dir, list) ->
                val name = File(dir).name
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
                                setPadding(dp(2), dp(2), dp(2), dp(2))
                                contentDescription = e.name
                                selectable(this, e)
                            }
                            addView(v, LinearLayout.LayoutParams(side, side))
                            Thumbs.load(a, e, side) { v.setImageBitmap(it) }
                        }
                    })
                } else list.take(3).forEach { e ->
                    recent.addView(fileRow(e))
                }
            }
        }
    }

    fun showClean() {
        val body = page()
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
        body.addView(FrameLayout(a).apply {
            addView(ring)
            addView(column().apply {
                gravity = Gravity.CENTER
                addView(text("${(part * 100).toInt()}%", 40f))
                addView(text(a.getString(R.string.storage_used_of, Formatters.size(used), Formatters.size(total)), 12f, true))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(220), dp(220)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        body.addView(text(a.getString(R.string.storage), 18f).apply {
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
