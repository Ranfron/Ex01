// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.ClipData
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityExternalBinding
import com.example.explorerpro.fs.Archives
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.Incoming
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.naturalCompare
import com.example.explorerpro.util.AllFiles
import com.example.explorerpro.util.AppLock
import com.example.explorerpro.util.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * The one door for other apps:
 * - "Share" to Explorer Pro: pick a folder, the files are saved there.
 * - "Open with" Explorer Pro: a file on this phone opens; one that exists only inside another app is saved first.
 * - "Choose a file": another app gets a read-only link to what the user picks.
 * The app lock applies here exactly as on the main screen.
 */
class ExternalActivity : AppCompatActivity() {

    private class Item(val uri: Uri?, val text: String?, val name: String, val size: Long)

    /** One line of the list; [file] is null for the step up to the list of storage volumes. */
    private class Row(val label: String, val file: File?, val up: Boolean = false)

    private lateinit var binding: ActivityExternalBinding
    private var folder: File? = null // null = the list of storage volumes
    private var rows: List<Row> = emptyList()
    private val picked = LinkedHashSet<File>()
    private var items: List<Item> = emptyList()
    private var picking = false
    private var openAfterSave = false
    private var routed = false
    private var saveJob: Job? = null

    private val unlockLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            AppLock.asking = false
            if (result.resultCode == RESULT_OK) {
                AppLock.markUnlocked()
                binding.root.visibility = View.VISIBLE
            } else {
                finish()
            }
        }

    private val legacyPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityExternalBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.list.setOnItemClickListener { _, _, position, _ -> rows.getOrNull(position)?.let { onRow(it) } }
        binding.btnNewFolder.setOnClickListener { newFolder() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val parent = folder?.let { parentOf(it) }
                if (parent != null && saveJob?.isActive != true) show(parent) else finish()
            }
        })
    }

    override fun onStart() {
        super.onStart()
        if (!AppLock.needed(this)) return
        val ask = AppLock.intent(this)
        if (ask == null) {
            AppLock.markUnlocked() // the phone has no screen lock: nothing to ask, as on the main screen
            return
        }
        AppLock.asking = true
        binding.root.visibility = View.INVISIBLE
        unlockLauncher.launch(ask)
    }

    override fun onResume() {
        super.onResume()
        if (AppLock.asking || AppLock.needed(this)) return
        if (!AllFiles.granted(this)) {
            askForAccess()
        } else if (!routed) {
            routed = true
            route()
        }
    }

    private fun askForAccess() {
        binding.note.setText(R.string.ext_no_access)
        binding.note.showIf(true)
        binding.btnNewFolder.showIf(false)
        binding.btnPrimary.showIf(true)
        binding.btnPrimary.setText(R.string.ext_allow)
        binding.btnPrimary.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) AllFiles.openSettings(this)
            else legacyPermission.launch(AllFiles.legacyPermissions())
        }
    }

    private fun route() {
        binding.note.showIf(false)
        binding.btnPrimary.showIf(false)
        binding.btnNewFolder.showIf(false)
        when (intent.action) {
            Intent.ACTION_GET_CONTENT -> startPicking()
            Intent.ACTION_VIEW -> open(intent.data)
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> receive()
            else -> finish()
        }
    }

    // ───────────────────────────── open with ─────────────────────────────

    private fun open(uri: Uri?) {
        // our own links come back when no other app can open a file: opening them again would loop
        if (uri == null || isOwn(uri)) {
            toast(getString(R.string.no_app))
            finish()
            return
        }
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) { localFile(uri) }
            if (file != null) {
                openLocal(file)
            } else if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
                val item = withContext(Dispatchers.IO) { describe(uri) }
                openAfterSave = true
                startSaving(listOf(item), R.string.ext_save_first)
            } else {
                toast(getString(R.string.ext_nothing))
                finish()
            }
        }
    }

    private fun openLocal(file: File) {
        if (file.isDirectory || Archives.opensOnTap(file.name)) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_OPEN_IN_TAB, file.path)
            )
        } else {
            FileOpener.open(this, file)
        }
        finish()
    }

    /** The real file behind a link, when it is one on this phone's shared storage. */
    private fun localFile(uri: Uri): File? = runCatching {
        val path = when {
            uri.scheme == ContentResolver.SCHEME_FILE -> uri.path
            uri.authority == "com.android.externalstorage.documents" ->
                Incoming.documentPath(DocumentsContract.getDocumentId(uri), Volumes.primaryRoot().path)
            uri.authority == "com.android.providers.downloads.documents" ->
                DocumentsContract.getDocumentId(uri).takeIf { it.startsWith("raw:") }?.removePrefix("raw:")
            uri.authority == MediaStore.AUTHORITY -> column(uri, MediaStore.MediaColumns.DATA)
            else -> null
        }
        path?.let { File(it).canonicalFile }?.takeIf { Incoming.onStorage(it.path) && it.exists() && it.canRead() }
    }.getOrNull()

    private fun column(uri: Uri, name: String): String? =
        contentResolver.query(uri, arrayOf(name), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }

    // ───────────────────────────── share to ─────────────────────────────

    private fun isOwn(uri: Uri): Boolean {
        val authority = uri.authority?.substringAfter('@') ?: return false
        return authority == packageName || authority.startsWith("$packageName.")
    }

    /** A sender must not be able to make us copy our own private files out to shared storage. */
    private fun acceptable(uri: Uri): Boolean = when (uri.scheme) {
        ContentResolver.SCHEME_CONTENT -> !isOwn(uri)
        ContentResolver.SCHEME_FILE ->
            uri.path?.let { runCatching { Incoming.onStorage(File(it).canonicalPath) }.getOrDefault(false) } == true
        else -> false
    }

    private fun receive() {
        val uris: List<Uri> = if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                if (uris.isEmpty() && !text.isNullOrEmpty()) {
                    listOf(Item(null, text, "shared_text.txt", text.length.toLong()))
                } else {
                    uris.filter { acceptable(it) }.map { describe(it) }
                }
            }
            if (found.isEmpty()) {
                toast(getString(R.string.ext_nothing))
                finish()
            } else {
                startSaving(found, 0)
            }
        }
    }

    private fun describe(uri: Uri): Item {
        var name: String? = null
        var size = -1L
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        if (!c.isNull(0)) name = c.getString(0)
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
        }
        val type = runCatching { contentResolver.getType(uri) }.getOrNull()
        val ext = type?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        val fallback = if (ext != null) "shared_file.$ext" else "shared_file"
        return Item(uri, null, Incoming.safeName(name ?: uri.lastPathSegment, fallback), size)
    }

    private fun startSaving(list: List<Item>, noteRes: Int) {
        items = list
        binding.toolbar.title = getString(R.string.ext_save_title, list.size)
        if (noteRes != 0) binding.note.setText(noteRes)
        binding.note.showIf(noteRes != 0)
        binding.btnNewFolder.showIf(true)
        binding.btnPrimary.showIf(true)
        binding.btnPrimary.setText(R.string.ext_save_here)
        binding.btnPrimary.setOnClickListener { save() }
        val downloads = File(Volumes.primaryRoot(), "Download")
        show(if (downloads.isDirectory) downloads else Volumes.primaryRoot())
    }

    private fun save() {
        val dir = folder ?: return
        if (saveJob?.isActive == true) return
        busy(true)
        saveJob = lifecycleScope.launch {
            var done = 0
            var last: File? = null
            var error: String? = null
            val list = items
            withContext(Dispatchers.IO) {
                for (item in list) {
                    ensureActive()
                    try {
                        last = write(item, dir)
                        done++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = "${item.name}: ${e.message ?: e.javaClass.simpleName}"
                        break
                    }
                }
            }
            busy(false)
            val failure = error
            val saved = last
            if (failure != null) {
                items = list.drop(done) // a second try does not save the first files again
                toast(getString(R.string.error_fmt, failure))
                show(dir)
            } else {
                toast(getString(R.string.ext_saved, done))
                if (openAfterSave && saved != null) openLocal(saved) else finish()
            }
        }
    }

    /** Written under a temporary name first, so a broken transfer never leaves half a file under the real one. */
    private fun CoroutineScope.write(item: Item, dir: File): File {
        if (item.size > dir.usableSpace) throw IOException(getString(R.string.ext_no_room))
        val part = File(dir, ".ep-${System.nanoTime()}.part")
        val scope = this
        val ticker = object : FileOps.Ticker {
            override fun tick(bytes: Long) {
                scope.ensureActive()
            }

            override fun label(name: String) {
            }
        }
        try {
            part.outputStream().use { out ->
                val uri = item.uri
                if (uri == null) {
                    out.write(item.text.orEmpty().toByteArray(Charsets.UTF_8))
                } else {
                    val input = contentResolver.openInputStream(uri) ?: throw IOException(item.name)
                    input.use { FileOps.pump(it, out, ticker) }
                }
            }
            val target = FileOps.uniqueTarget(dir, item.name)
            if (!part.renameTo(target)) throw IOException(target.name)
            return target
        } finally {
            part.delete() // nothing left after a successful rename
        }
    }

    private fun busy(on: Boolean) {
        binding.progress.showIf(on)
        binding.btnPrimary.isEnabled = !on
        binding.btnNewFolder.isEnabled = !on
        binding.list.isEnabled = !on
    }

    // ───────────────────────────── choose a file ─────────────────────────────

    private val wanted: List<String> by lazy {
        intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList() ?: listOfNotNull(intent.type)
    }

    private fun startPicking() {
        picking = true
        binding.toolbar.setTitle(R.string.ext_pick_title)
        if (intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)) {
            binding.btnPrimary.showIf(true)
            binding.btnPrimary.setOnClickListener { deliver(picked.toList()) }
            updatePicked()
        }
        show(Volumes.primaryRoot())
    }

    private fun updatePicked() {
        binding.btnPrimary.text = getString(R.string.ext_select, picked.size)
        binding.btnPrimary.isEnabled = picked.isNotEmpty()
    }

    private fun deliver(files: List<File>) {
        val uris = runCatching {
            files.map { FileProvider.getUriForFile(this, "$packageName.fileprovider", it) }
        }.getOrNull()
        if (uris.isNullOrEmpty()) {
            toast(getString(R.string.cannot_open))
            return
        }
        val result = Intent()
            .setDataAndType(uris[0], FileKinds.mime(files[0].name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)) {
            val clip = ClipData.newRawUri("", uris[0])
            for (i in 1 until uris.size) clip.addItem(ClipData.Item(uris[i]))
            result.clipData = clip
        }
        setResult(RESULT_OK, result)
        finish()
    }

    // ───────────────────────────── the folder list ─────────────────────────────

    private fun parentOf(dir: File): File? =
        if (Volumes.list(this).any { it.root.path == dir.path }) null else dir.parentFile

    private fun onRow(row: Row) {
        if (saveJob?.isActive == true) return
        val file = row.file
        if (row.up || file == null || file.isDirectory) {
            show(file)
        } else if (intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)) {
            if (!picked.remove(file)) picked.add(file)
            updatePicked()
            (binding.list.adapter as? ArrayAdapter<*>)?.notifyDataSetChanged()
        } else {
            deliver(listOf(file))
        }
    }

    private fun show(dir: File?) {
        folder = dir
        binding.path.text = dir?.path.orEmpty()
        binding.btnNewFolder.isEnabled = dir != null
        if (!picking) binding.btnPrimary.isEnabled = dir != null
        val hidden = Prefs.showHidden(this)
        lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) { listing(dir, hidden) }
            if (folder != dir) return@launch // already somewhere else
            rows = found
            binding.list.adapter = object : ArrayAdapter<String>(
                this@ExternalActivity, android.R.layout.simple_list_item_1, found.map { it.label }
            ) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val view = super.getView(position, convertView, parent) as TextView
                    val row = found[position]
                    val icon = when {
                        row.file != null && row.file in picked -> R.drawable.ic_check_circle
                        row.up -> R.drawable.ic_arrow_back
                        row.file?.isDirectory != false -> R.drawable.ic_folder
                        else -> R.drawable.ic_file
                    }
                    view.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
                    view.compoundDrawablePadding = (16 * resources.displayMetrics.density).toInt()
                    return view
                }
            }
        }
    }

    private fun listing(dir: File?, hidden: Boolean): List<Row> {
        val volumes = Volumes.list(this)
        if (dir == null) return volumes.map { Row(it.label, it.root) }
        val out = ArrayList<Row>()
        out.add(Row("..", if (volumes.any { it.root.path == dir.path }) null else dir.parentFile, up = true))
        val children = dir.listFiles().orEmpty()
            .filter { hidden || !it.name.startsWith(".") }
            .filter { it.isDirectory || (picking && Incoming.accepts(wanted, FileKinds.mime(it.name))) }
            .sortedWith { a, b ->
                if (a.isDirectory != b.isDirectory) (if (a.isDirectory) -1 else 1) else naturalCompare(a.name, b.name)
            }
        for (f in children) out.add(Row(f.name, f))
        return out
    }

    private fun newFolder() {
        val dir = folder ?: return
        Dialogs.input(this, R.string.new_folder, "") { typed ->
            val name = typed.trim()
            val target = File(dir, name)
            when {
                name.isEmpty() || name.contains('/') || name == "." || name == ".." -> toast(getString(R.string.name_invalid))
                target.exists() -> toast(getString(R.string.name_exists, name))
                !target.mkdir() -> toast(getString(R.string.create_failed, name))
                else -> show(target)
            }
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
