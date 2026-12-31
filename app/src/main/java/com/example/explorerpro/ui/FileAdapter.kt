// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import kotlinx.coroutines.launch
import android.content.res.ColorStateList
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.explorerpro.R
import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.util.FileLabels
import kotlinx.coroutines.Job

/**
 * One adapter for the list view and the grid view (two row layouts with the same view ids).
 * Selection is kept here and only repaints the checkmarks, so it never reloads a thumbnail.
 */
class FileAdapter(
    private val onClick: (Entry) -> Unit,
    private val onLong: (Entry) -> Unit
) : ListAdapter<Entry, FileAdapter.Holder>(DIFF) {

    var grid: Boolean = false

    /** Smaller rows, for the narrow panes of the dual-pane screen. */
    var compact: Boolean = false

    /** Width of a grid tile in pixels: previews are decoded at this size. */
    var tilePx: Int = 0
    var thumbs: Boolean = true

    /** Search results and category lists mix folders, so each row shows where the file is. */
    var showPath: Boolean = false

    /** Colour labels by path (see FileLabels). Changing them repaints the rows. */
    var labels: Map<String, Int> = emptyMap()
        set(value) {
            if (field != value) {
                field = value
                notifyItemRangeChanged(0, itemCount)
            }
        }

    private var selected: Set<String> = emptySet()

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.ivIcon)
        val name: TextView = view.findViewById(R.id.tvName)
        val info: TextView = view.findViewById(R.id.tvInfo)
        val chevron: TextView? = view.findViewById(R.id.tvChevron)
        val check: ImageView = view.findViewById(R.id.ivCheck)
        val iconPadding: Int = icon.paddingLeft
        var job: Job? = null
        var boundPath: String = ""

        init {
            // a text too long for its row runs from side to side (marquee); Android only moves a selected text
            name.isSelected = true
            info.isSelected = true
        }
    }

    fun setSelection(items: Set<String>) {
        selected = items
        notifyItemRangeChanged(0, itemCount, SELECTION)
    }

    override fun getItemViewType(position: Int): Int = if (grid) 1 else if (compact) 2 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val layout = when (viewType) {
            1 -> R.layout.item_file_grid
            2 -> R.layout.item_file_compact
            else -> R.layout.item_file
        }
        val holder = Holder(LayoutInflater.from(parent.context).inflate(layout, parent, false))
        Effects.press(holder.itemView)
        holder.itemView.setOnClickListener {
            val index = holder.bindingAdapterPosition
            if (index != RecyclerView.NO_POSITION) onClick(getItem(index))
        }
        holder.itemView.setOnLongClickListener {
            val index = holder.bindingAdapterPosition
            if (index != RecyclerView.NO_POSITION) onLong(getItem(index))
            true
        }
        return holder
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val e = getItem(position)
        holder.job?.cancel()
        holder.job = null
        holder.boundPath = e.path
        holder.name.text = e.name
        holder.info.text = infoText(e)
        showCount(holder, e)
        // the line no longer says "Folder" (the icon does), so a screen reader hears it from the icon
        holder.icon.importantForAccessibility =
            if (e.dir) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO
        holder.icon.contentDescription = if (e.dir) holder.itemView.context.getString(R.string.folder_label) else null
        bindSelection(holder, e)
        bindIcon(holder, e)
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) {
            onBindViewHolder(holder, position)
        } else {
            bindSelection(holder, getItem(position))
        }
    }

    override fun onViewRecycled(holder: Holder) {
        holder.job?.cancel()
        holder.job = null
        super.onViewRecycled(holder)
    }

    /** Size (once known) and date, path or note. A folder is told apart by its icon, so no word for it here. */
    private val counts = HashMap<String, Int>()
    private val scope = kotlinx.coroutines.MainScope()

    /** Adds "12 items" to a folder row, counted off the main thread. */
    private fun showCount(holder: Holder, e: Entry) {
        val key = e.path + e.modified
        holder.info.tag = key
        val folder = e.localFileOrNull ?: return
        if (!e.dir || showPath || e.note != null) return
        scope.launch {
            val n = counts[key] ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { folder.list()?.size } ?: return@launch
            counts[key] = n
            if (holder.info.tag == key) {
                holder.info.text = holder.info.resources.getQuantityString(R.plurals.row_items, n, n) + "  |  " + infoText(e)
            }
        }
    }

    private fun infoText(e: Entry): String {
        val size = if (e.dir && e.size <= 0L) null else Formatters.size(e.size)
        val tail = when {
            e.note != null -> e.note
            showPath -> e.localFileOrNull?.parent ?: ""
            else -> Formatters.date(e.modified)
        }
        val group = if (e.group > 0) "#${e.group} • " else ""
        return group + listOfNotNull(size, tail.takeIf { it.isNotEmpty() }).joinToString("  |  ")
    }

    private fun bindSelection(holder: Holder, e: Entry) {
        val on = e.path in selected
        holder.itemView.isActivated = on
        holder.check.showIf(on)
        holder.chevron?.showIf(e.dir && selected.isEmpty())
    }

    private fun bindIcon(holder: Holder, e: Entry) {
        val context = holder.itemView.context
        val icon = holder.icon
        if (icon is SquareImageView) {
            icon.inset = if (e.dir) 0.04f else 0.24f // a grid tile: the icon grows with the tile
            icon.scaleType = ImageView.ScaleType.FIT_CENTER
        } else {
            val pad = if (e.dir) holder.iconPadding / 5 else holder.iconPadding
            icon.setPadding(pad, pad, pad, pad)
            icon.scaleType = if (e.dir) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_INSIDE
        }
        icon.setImageResource(Icons.icon(e.kind))
        val kindColor = ContextCompat.getColor(context, Icons.color(e.kind))
        ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(kindColor))
        // The badge behind the icon gets the same colour at low strength.
        // A labelled file gets its badge in the label colour; the others keep the colour of their kind.
        val label = labels[e.path]
        val badge = if (label != null) FileLabels.colorOf(label) else kindColor
        val strength = if (label != null) 0x66 else if (e.dir) 0 else 0x26
        ViewCompat.setBackgroundTintList(icon, ColorStateList.valueOf(ColorUtils.setAlphaComponent(badge, strength)))
        if (!thumbs || e.virtual || !e.isLocal || !Thumbs.supports(e.kind)) return

        val px = if (grid && tilePx > 0) tilePx else (context.resources.displayMetrics.density * (if (grid) 72 else 48)).toInt()
        val key = Thumbs.key(e, px)
        val cached = Thumbs.cached(key)
        if (cached != null) {
            showThumb(holder, cached)
        } else {
            holder.job = Thumbs.load(context, e, px) { bitmap ->
                if (holder.boundPath == e.path) showThumb(holder, bitmap)
            }
        }
    }

    private fun showThumb(holder: Holder, bitmap: android.graphics.Bitmap) {
        val icon = holder.icon
        if (icon is SquareImageView) icon.inset = 0f else icon.setPadding(0, 0, 0, 0)
        icon.scaleType = ImageView.ScaleType.CENTER_CROP
        ImageViewCompat.setImageTintList(holder.icon, null)
        holder.icon.setImageBitmap(bitmap)
    }

    private companion object {
        val SELECTION = Any()

        val DIFF = object : DiffUtil.ItemCallback<Entry>() {
            override fun areItemsTheSame(oldItem: Entry, newItem: Entry): Boolean = oldItem.path == newItem.path

            override fun areContentsTheSame(oldItem: Entry, newItem: Entry): Boolean = oldItem == newItem
        }
    }
}
