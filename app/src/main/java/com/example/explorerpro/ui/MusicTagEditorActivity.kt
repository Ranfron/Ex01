// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityTagsBinding
import com.example.explorerpro.tags.Cover
import com.example.explorerpro.tags.CoverChange
import com.example.explorerpro.tags.SongTagIo
import com.example.explorerpro.tags.SongTags
import com.example.explorerpro.tags.TagField
import com.example.explorerpro.tags.TagProblem
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.BaseTransientBottomBar
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Edits the tags of one song or of several at once. With several, a field that differs shows an empty box with "different"
 * under it; a value typed there is set on every song. Only what changed is written, numbers and years are checked before
 * saving, and Undo restores every song after a save (the backups are kept until the message goes away).
 */
class MusicTagEditorActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATHS = "paths"
        private const val MAX_COVER_BYTES = 4 * 1024 * 1024

        fun start(context: Context, files: List<File>) {
            context.startActivity(
                Intent(context, MusicTagEditorActivity::class.java)
                    .putStringArrayListExtra(EXTRA_PATHS, ArrayList(files.map { it.path }))
            )
        }
    }

    private lateinit var b: ActivityTagsBinding
    private var files: List<File> = emptyList()
    private var original: Map<TagField, String> = emptyMap()
    private var differing: Set<TagField> = emptySet()
    private val inputs = LinkedHashMap<TagField, TextInputLayout>()
    private var coverChange: CoverChange = CoverChange.Keep
    private var coverPreview: ImageView? = null

    private val pickCover = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) readCover(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        b = ActivityTagsBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        files = intent.getStringArrayListExtra(EXTRA_PATHS).orEmpty().map { File(it) }
        if (files.isEmpty() || files.any { !it.isFile || !SongTagIo.isEditableFormat(it) }) {
            Toast.makeText(this, R.string.tag_not_editable, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        b.toolbar.subtitle = if (files.size == 1) files[0].name else getString(R.string.tag_multi, files.size)
        createCoverBlock()
        createFields()
        b.btnSave.setOnClickListener { save() }
        load()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    /** The cover picture with its pick and remove buttons, shown above the fields. */
    private fun createCoverBlock() {
        val preview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = getString(R.string.tag_f_cover)
            layoutParams = LinearLayout.LayoutParams(dp(160), dp(160)).apply { gravity = Gravity.CENTER_HORIZONTAL }
            setBackgroundColor(0x22808080)
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(8) }
        }
        val pick = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.tag_cover_pick)
            setOnClickListener { pickCover.launch("image/*") }
        }
        val remove = MaterialButton(this).apply {
            text = getString(R.string.tag_cover_remove)
            setOnClickListener {
                coverChange = CoverChange.Remove
                preview.setImageDrawable(null)
                preview.visibility = View.GONE
            }
        }
        row.addView(pick)
        row.addView(remove)
        b.fields.addView(preview)
        b.fields.addView(row)
        coverPreview = preview
    }

    private fun createFields() {
        for (field in TagField.entries) {
            val layout = TextInputLayout(this).apply {
                hint = getString(labelRes(field))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(8) }
            }
            val edit = TextInputEditText(layout.context).apply {
                inputType = when {
                    field.numeric -> InputType.TYPE_CLASS_NUMBER
                    field == TagField.LYRICS -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    else -> InputType.TYPE_CLASS_TEXT
                }
                minLines = if (field == TagField.LYRICS) 4 else 1
            }
            layout.addView(edit)
            inputs[field] = layout
            b.fields.addView(layout)
        }
    }

    private fun labelRes(field: TagField): Int = when (field) {
        TagField.TITLE -> R.string.tag_f_title
        TagField.ARTIST -> R.string.tag_f_artist
        TagField.ALBUM -> R.string.tag_f_album
        TagField.ALBUM_ARTIST -> R.string.tag_f_album_artist
        TagField.TRACK -> R.string.tag_f_track
        TagField.TRACK_TOTAL -> R.string.tag_f_track_total
        TagField.DISC -> R.string.tag_f_disc
        TagField.YEAR -> R.string.tag_f_year
        TagField.GENRE -> R.string.tag_f_genre
        TagField.LYRICS -> R.string.tag_f_lyrics
    }

    private fun problemRes(problem: TagProblem): Int = when (problem) {
        TagProblem.YEAR -> R.string.tag_problem_year
        TagProblem.NUMBER -> R.string.tag_problem_number
        TagProblem.TRACK_ABOVE_TOTAL -> R.string.tag_problem_track_total
    }

    private fun edited(): Map<TagField, String> = inputs.mapValues { it.value.editText?.text?.toString().orEmpty() }

    /** Shows a cover picture, scaled down so a large image cannot run the phone out of memory. */
    private fun showCover(data: ByteArray?) {
        val preview = coverPreview ?: return
        if (data == null) {
            preview.setImageDrawable(null)
            preview.visibility = View.GONE
            return
        }
        val options = BitmapFactory.Options().apply { inSampleSize = 4 }
        val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, options)
        preview.setImageBitmap(bitmap)
        preview.visibility = if (bitmap != null) View.VISIBLE else View.GONE
    }

    private fun readCover(uri: Uri) {
        lifecycleScope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { input ->
                        val data = input.readBytes()
                        if (data.size > MAX_COVER_BYTES) throw IllegalArgumentException(getString(R.string.tag_cover_too_big))
                        data
                    } ?: throw IllegalArgumentException(getString(R.string.tag_cover_unreadable))
                }
                val mime = contentResolver.getType(uri)?.takeIf { it.startsWith("image/") }
                    ?: SongTagIo.imageMime(bytes)
                    ?: throw IllegalArgumentException(getString(R.string.tag_cover_unreadable))
                coverChange = CoverChange.Set(Cover(bytes, mime))
                showCover(bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@MusicTagEditorActivity, e.message ?: getString(R.string.tag_cover_unreadable), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun load() {
        b.progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val all: List<SongTags> = withContext(Dispatchers.IO) { files.map { SongTagIo.read(it) } }
                val merged = SongTagIo.merge(all)
                original = merged.fields
                differing = TagField.entries.filter { SongTagIo.differs(all, it) }.toSet()
                inputs.forEach { (field, layout) ->
                    layout.editText?.setText(merged[field])
                    layout.helperText = if (field in differing) getString(R.string.tag_differs) else null
                }
                coverChange = CoverChange.Keep
                showCover(merged.cover?.data)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@MusicTagEditorActivity, getString(R.string.tag_read_error, e.message ?: ""), Toast.LENGTH_LONG).show()
                finish()
            } finally {
                b.progress.visibility = View.GONE
            }
        }
    }

    private fun save() {
        val values = edited()
        val problems = SongTagIo.validate(values)
        inputs.forEach { (field, layout) -> layout.error = problems[field]?.let { getString(problemRes(it)) } }
        if (problems.isNotEmpty()) return
        val changes = SongTagIo.changes(original, values, coverChange)
        if (changes.isEmpty) {
            Toast.makeText(this, R.string.tag_nothing, Toast.LENGTH_SHORT).show()
            return
        }
        b.progress.visibility = View.VISIBLE
        b.btnSave.isEnabled = false
        lifecycleScope.launch {
            val written = ArrayList<Pair<File, File>>() // song and its backup
            try {
                withContext(Dispatchers.IO) {
                    for (f in files) {
                        val backup = SongTagIo.write(f, changes, File(cacheDir, "tag-backups"))
                        written.add(f to backup)
                    }
                }
                for (f in files) MediaScannerConnection.scanFile(this@MusicTagEditorActivity, arrayOf(f.path), null, null)
                original = values.mapValues { it.value.trim() }
                differing = emptySet()
                coverChange = CoverChange.Keep
                offerUndo(written)
            } catch (e: CancellationException) {
                // a cancelled save keeps what it wrote; the backups of those songs are still offered
                if (written.isNotEmpty()) offerUndo(written)
                throw e
            } catch (e: Exception) {
                // undo what was already written, so a batch is either all there or not at all
                withContext(Dispatchers.IO) {
                    for ((song, backup) in written) runCatching { SongTagIo.restore(song, backup) }.onSuccess { backup.delete() }
                }
                Toast.makeText(this@MusicTagEditorActivity, getString(R.string.tag_failed, e.message ?: ""), Toast.LENGTH_LONG).show()
            } finally {
                b.progress.visibility = View.GONE
                b.btnSave.isEnabled = true
            }
        }
    }

    private fun offerUndo(written: List<Pair<File, File>>) {
        var undone = false
        Snackbar.make(b.root, R.string.tag_saved, Snackbar.LENGTH_LONG)
            .setAction(R.string.tag_undo) {
                undone = true
                lifecycleScope.launch {
                    val failed = withContext(Dispatchers.IO) {
                        written.count { (song, backup) ->
                            !runCatching { SongTagIo.restore(song, backup) }.onSuccess { backup.delete() }.isSuccess
                        }
                    }
                    for (f in files) MediaScannerConnection.scanFile(this@MusicTagEditorActivity, arrayOf(f.path), null, null)
                    if (failed == 0) {
                        Snackbar.make(b.root, R.string.tag_undone, Snackbar.LENGTH_SHORT).show()
                        load()
                    } else {
                        Snackbar.make(b.root, getString(R.string.tag_failed, getString(R.string.tag_restore_error)), Snackbar.LENGTH_LONG).show()
                    }
                }
            }
            .addCallback(object : BaseTransientBottomBar.BaseCallback<Snackbar>() {
                override fun onDismissed(transientBottomBar: Snackbar, event: Int) {
                    if (!undone) written.forEach { it.second.delete() }
                }
            })
            .show()
    }
}
