// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView
import com.example.explorerpro.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The row of small pictures under the image viewer. Each one is decoded small, in the background, and kept in a
 * cache. The picture on screen is fully opaque; the others are dimmed, so the current place is easy to see.
 */
class FilmstripAdapter(
    private val paths: List<String>,
    private val scope: CoroutineScope,
    private val onPick: (Int) -> Unit
) : RecyclerView.Adapter<FilmstripAdapter.Holder>() {

    companion object {
        /** Cache size in kilobytes. Thumbnails are small, so this holds a good stretch of the row. */
        private const val CACHE_KB = 4 * 1024
        private const val THUMB_PX = 320
    }

    class Holder(val image: ImageView) : RecyclerView.ViewHolder(image) {
        var path: String? = null
    }

    private var selected = 0

    private val cache = object : LruCache<String, Bitmap>(CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val image = LayoutInflater.from(parent.context).inflate(R.layout.item_filmstrip, parent, false) as ImageView
        return Holder(image)
    }

    override fun getItemCount(): Int = paths.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val path = paths[position]
        holder.path = path
        holder.image.alpha = if (position == selected) 1f else 0.5f
        val cached = cache.get(path)
        if (cached != null) {
            holder.image.setImageBitmap(cached)
        } else {
            holder.image.setImageDrawable(null)
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) { decode(path) }
                if (bitmap != null) cache.put(path, bitmap)
                if (holder.path == path) holder.image.setImageBitmap(bitmap)
            }
        }
        holder.itemView.setOnClickListener { onPick(holder.bindingAdapterPosition) }
    }

    /** Marks [position] as the picture on screen, and redraws only the two items that changed. */
    fun select(position: Int) {
        val previous = selected
        selected = position
        if (previous in paths.indices) notifyItemChanged(previous)
        if (position in paths.indices) notifyItemChanged(position)
    }

    private fun decode(path: String): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > THUMB_PX || bounds.outHeight / sample > THUMB_PX) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}
