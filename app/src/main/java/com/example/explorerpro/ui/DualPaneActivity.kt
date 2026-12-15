// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Environment
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityDualPaneBinding
import com.example.explorerpro.databinding.ViewPaneBinding
import com.example.explorerpro.fs.Archives
import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.PaneRules
import com.example.explorerpro.fs.SortBy
import com.example.explorerpro.fs.TrashBin
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.remote.FileItem
import com.example.explorerpro.fs.remote.FileSource
import com.example.explorerpro.fs.remote.LocalFileSource
import com.example.explorerpro.fs.remote.ProfileStore
import com.example.explorerpro.fs.remote.RemotePaths
import com.example.explorerpro.fs.remote.RemoteProfile
import com.example.explorerpro.fs.remote.RemoteSources
import com.example.explorerpro.fs.remote.Transfer
import com.example.explorerpro.fs.sortEntries
import com.example.explorerpro.util.FileLabels
import com.example.explorerpro.util.Prefs
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** What a pane shows: a folder of this phone, the inside of an archive (read-only), or a folder on a saved network connection. */
private sealed interface Place {
    class Folder(val dir: File) : Place
    class Archive(val file: File, val inner: String) : Place
    class Remote(val profile: RemoteProfile, val source: FileSource, val path: String) : Place
}

/** What a running operation can use: the ticker of local file operations and the progress of network copies. */
private class Op(val ticker: FileOps.Ticker, val progress: Transfer.Progress)

/**
 * Two places side by side (one above the other on a portrait phone). Each pane can show a folder of the phone, the inside of an
 * archive, or a folder of a saved network connection. Tap a folder to open it, long-press to select. Copy and Move send the
 * selection of the pane you touched last to the place shown in the other pane: between folders, up to and down from a network
 * connection, between two connections, and out of an archive. An archive is read-only. Delete follows the trash setting for
 * folders of the phone and removes for good on a network connection (after asking).
 */
class DualPaneActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_LEFT = "left"
        private const val PREFS = "dual_pane"
        private const val KEY_RIGHT = "right"
        private const val MENU_ALL = 1
        private const val MENU_REFRESH = 2
        private const val MENU_SWAP = 3
        private const val MENU_CONNECT = 4
        private const val MENU_PHONE = 5

        /** [leftDir] is the folder the first pane opens in; the second pane opens where it was left last time. */
        fun start(context: Context, leftDir: String?) {
            context.startActivity(Intent(context, DualPaneActivity::class.java).putExtra(EXTRA_LEFT, leftDir))
        }
    }

    private lateinit var b: ActivityDualPaneBinding
    private lateinit var left: Pane
    private lateinit var right: Pane
    private lateinit var active: Pane
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityDualPaneBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        b.toolbar.setTitle(R.string.dual_title)

        val root = Environment.getExternalStorageDirectory()
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        left = Pane(b.paneA, startDir(intent.getStringExtra(EXTRA_LEFT), root))
        right = Pane(b.paneB, startDir(prefs.getString(KEY_RIGHT, null), root))
        active = left

        applyOrientation()
        setupMenu()
        b.btnCopy.setOnClickListener { transfer(move = false) }
        b.btnMove.setOnClickListener { transfer(move = true) }
        b.btnDelete.setOnClickListener { deleteSelected() }
        b.btnNewFolder.setOnClickListener { newFolder() }
        left.load()
        right.load()
        highlight()
    }

    override fun onPause() {
        // the second pane is remembered when it shows a folder of the phone
        (right.place as? Place.Folder)?.let {
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_RIGHT, it.dir.path).apply()
        }
        super.onPause()
    }

    override fun onDestroy() {
        for (pane in listOf(left, right)) (pane.place as? Place.Remote)?.let { closeLater(it.source) }
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientation()
    }

    private fun startDir(path: String?, fallback: File): File =
        path?.let { File(it) }?.takeIf { it.isDirectory && it.canRead() } ?: fallback

    /** Side by side when the screen is wide, one above the other when it is tall. */
    private fun applyOrientation() {
        val wide = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        b.panes.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val margin = (4 * resources.displayMetrics.density).toInt()
        for (card in listOf(b.paneA.root, b.paneB.root)) {
            val lp = LinearLayout.LayoutParams(
                if (wide) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                if (wide) ViewGroup.LayoutParams.MATCH_PARENT else 0,
                1f
            )
            lp.setMargins(margin, margin, margin, margin)
            card.layoutParams = lp
        }
    }

    private fun setupMenu() {
        val menu = b.toolbar.menu
        menu.add(Menu.NONE, MENU_CONNECT, Menu.NONE, R.string.dual_connect).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_PHONE, Menu.NONE, R.string.dual_this_phone).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_ALL, Menu.NONE, R.string.dual_select_all).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_SWAP, Menu.NONE, R.string.dual_swap).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_REFRESH, Menu.NONE, R.string.dual_refresh).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        b.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_CONNECT -> chooseConnection()
                MENU_PHONE -> active.load(Place.Folder(active.lastFolder))
                MENU_ALL -> selectAll()
                MENU_SWAP -> swapPanes()
                MENU_REFRESH -> reloadBoth()
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
    }

    // ───────────────────────── the panes ─────────────────────────

    /** The listing of a place: archive entries and folders as [entries], network rows as [items]. */
    private class Listing(val entries: List<Entry>, val items: List<FileItem>)

    private inner class Pane(val ui: ViewPaneBinding, start: File) {
        var place: Place = Place.Folder(start)
        var lastFolder: File = start
        var entries: List<Entry> = emptyList()
        var items: List<FileItem> = emptyList()
        val selected = LinkedHashSet<String>()
        private var token = 0
        val adapter = FileAdapter({ e -> onTap(this, e) }, { e -> toggle(this, e.path, makeActive = true) })

        init {
            ui.list.layoutManager = LinearLayoutManager(this@DualPaneActivity)
            ui.list.adapter = adapter
            ui.btnUp.setOnClickListener {
                activate(this)
                up()
            }
            ui.paneCard.setOnClickListener { activate(this) }
        }

        /** Shows [target] (this place again when none is given). The pane only moves there once it has been read. */
        fun load(target: Place = place) {
            val mine = ++token
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { read(target) } }
                if (mine != token) {
                    // a newer request has taken over: a connection opened for this one is not needed
                    if (target is Place.Remote && (place as? Place.Remote)?.source !== target.source) closeLater(target.source)
                    return@launch
                }
                val listing = result.getOrNull()
                if (listing == null) {
                    if (target is Place.Remote && (place as? Place.Remote)?.source !== target.source) closeLater(target.source)
                    val reason = result.exceptionOrNull()?.message
                    Toast.makeText(this@DualPaneActivity, reason ?: getString(R.string.dual_cannot_open), Toast.LENGTH_LONG).show()
                    return@launch
                }
                val old = place
                if (old is Place.Remote && (target !is Place.Remote || target.source !== old.source)) closeLater(old.source)
                place = target
                if (target is Place.Folder) lastFolder = target.dir
                entries = listing.entries
                items = listing.items
                selected.clear()
                render()
                ui.list.scrollToPosition(0)
                refreshBar()
            }
        }

        fun up() {
            when (val p = place) {
                is Place.Folder -> p.dir.parentFile?.takeIf { it.canRead() }?.let { load(Place.Folder(it)) }
                is Place.Archive ->
                    if (p.inner.isEmpty()) {
                        p.file.parentFile?.let { load(Place.Folder(it)) }
                    } else {
                        load(Place.Archive(p.file, p.inner.substringBeforeLast('/', "")))
                    }
                is Place.Remote -> {
                    val top = RemotePaths.normalize(p.profile.basePath).trimEnd('/').ifEmpty { "/" }
                    if (p.path.trimEnd('/').ifEmpty { "/" } == top) {
                        load(Place.Folder(lastFolder)) // above the top of the connection: back to the phone
                    } else {
                        load(Place.Remote(p.profile, p.source, RemotePaths.parentOf(p.path)))
                    }
                }
            }
        }

        fun render() {
            when (val p = place) {
                is Place.Remote -> {
                    ui.list.adapter = RowAdapter(items.map { rowOf(this, it) })
                    ui.tvPath.text = p.profile.name + p.path
                }
                is Place.Folder -> {
                    showEntries()
                    ui.tvPath.text = p.dir.path
                }
                is Place.Archive -> {
                    showEntries()
                    ui.tvPath.text = p.file.name + "/" + p.inner
                }
            }
            ui.tvEmpty.showIf(entries.isEmpty() && items.isEmpty())
        }

        private fun showEntries() {
            if (ui.list.adapter !== adapter) ui.list.adapter = adapter
            adapter.submitList(entries)
            adapter.setSelection(selected.toSet())
        }

        fun selectedEntries(): List<Entry> = entries.filter { it.path in selected }

        fun selectedFiles(): List<File> = selectedEntries().map { it.file }

        fun selectedItems(): List<FileItem> = items.filter { it.path in selected }

        /** A short name for the place, for the status line. */
        fun label(): String = when (val p = place) {
            is Place.Folder -> p.dir.name.ifEmpty { p.dir.path }
            is Place.Archive -> p.file.name
            is Place.Remote -> p.profile.name
        }

        fun mark(on: Boolean) {
            val width = if (on) (3 * resources.displayMetrics.density).toInt() else 0
            ui.paneCard.setStrokeWidth(width)
            ui.paneCard.setStrokeColor(MaterialColors.getColor(ui.paneCard, androidx.appcompat.R.attr.colorPrimary))
        }
    }

    /** Reads a place. Runs off the main thread. */
    private fun read(place: Place): Listing = when (place) {
        is Place.Folder -> Listing(readDir(place.dir) ?: throw IOException(getString(R.string.dual_cannot_open)), emptyList())
        is Place.Archive -> Listing(sortEntries(Archives.list(place.file, place.inner), SortBy.NAME, false), emptyList())
        is Place.Remote -> Listing(
            emptyList(),
            place.source.list(place.path).sortedWith(compareBy<FileItem>({ !it.isDir }, { it.name.lowercase() }))
        )
    }

    private fun readDir(dir: File): List<Entry>? {
        val files = dir.listFiles() ?: return null
        val hidden = Prefs.showHidden(this)
        val list = files.filter { hidden || !it.name.startsWith(".") }.map { Entry.of(it) }
        return sortEntries(list, SortBy.NAME, false)
    }

    private fun rowOf(pane: Pane, item: FileItem): Row {
        val mark = if (item.path in pane.selected) "\u2713 " else ""
        return Row(
            icon = if (item.isDir) R.drawable.ic_folder else R.drawable.ic_file,
            title = mark + item.name,
            subtitle = if (item.isDir) "" else Formatters.size(item.size),
            onTap = { onTapRemote(pane, item) },
            onLong = { toggle(pane, item.path, makeActive = true) }
        )
    }

    private fun closeLater(source: FileSource) {
        Thread { runCatching { source.close() } }.start()
    }

    private fun other(): Pane = if (active === left) right else left

    private fun activate(pane: Pane) {
        active = pane
        highlight()
        refreshBar()
    }

    private fun highlight() {
        left.mark(active === left)
        right.mark(active === right)
    }

    // ───────────────────────── taps and selection ─────────────────────────

    private fun onTap(pane: Pane, e: Entry) {
        activate(pane)
        if (pane.selected.isNotEmpty()) {
            toggle(pane, e.path)
            return
        }
        when (val p = pane.place) {
            is Place.Folder -> when {
                e.dir -> pane.load(Place.Folder(e.file))
                Archives.opensOnTap(e.name) -> pane.load(Place.Archive(e.file, ""))
                else -> FileOpener.open(this, e.file, pane.entries.filter { !it.dir }.map { it.file })
            }
            is Place.Archive ->
                if (e.dir) pane.load(Place.Archive(p.file, Archives.innerOf(p.file.path, e.path))) else openFromArchive(p, e)
            is Place.Remote -> Unit // network rows have their own handler
        }
    }

    private fun onTapRemote(pane: Pane, item: FileItem) {
        activate(pane)
        val p = pane.place as? Place.Remote ?: return
        if (pane.selected.isNotEmpty() || !item.isDir) toggle(pane, item.path) else pane.load(Place.Remote(p.profile, p.source, item.path))
    }

    private fun openFromArchive(p: Place.Archive, e: Entry) {
        val inner = Archives.innerOf(p.file.path, e.path)
        lifecycleScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { Archives.extractToCache(this@DualPaneActivity, p.file, inner) } }
            result.onSuccess { FileOpener.open(this@DualPaneActivity, it, listOf(it)) }
                .onFailure { toast(getString(R.string.dual_failed, it.message ?: it.javaClass.simpleName)) }
        }
    }

    private fun toggle(pane: Pane, key: String, makeActive: Boolean = false) {
        if (makeActive) activate(pane)
        if (!pane.selected.add(key)) pane.selected.remove(key)
        pane.render()
        refreshBar()
    }

    private fun selectAll() {
        val pane = active
        pane.selected.clear()
        pane.selected.addAll(if (pane.place is Place.Remote) pane.items.map { it.path } else pane.entries.map { it.path })
        pane.render()
        refreshBar()
    }

    private fun swapPanes() {
        if (busy) return
        val a = left.place
        val c = right.place
        if (a !is Place.Folder || c !is Place.Folder) {
            toast(getString(R.string.dual_swap_local_only))
            return
        }
        left.load(c)
        right.load(a)
    }

    private fun reloadBoth() {
        left.load()
        right.load()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun refreshBar() {
        if (busy) return
        val n = active.selected.size
        b.tvStatus.text = if (n == 0) getString(R.string.dual_select_hint) else getString(R.string.dual_selected, n, other().label())
        b.btnCopy.isEnabled = n > 0
        b.btnMove.isEnabled = n > 0
        b.btnDelete.isEnabled = n > 0
        b.btnNewFolder.isEnabled = true
    }

    // ───────────────────────── connections ─────────────────────────

    private fun chooseConnection() {
        val profiles = ProfileStore.all(this)
        if (profiles.isEmpty()) {
            toast(getString(R.string.dual_no_connections))
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dual_connect)
            .setItems(profiles.map { it.name }.toTypedArray()) { _, which -> connectPane(active, profiles[which]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun connectPane(pane: Pane, profile: RemoteProfile) {
        b.progress.showIf(true)
        lifecycleScope.launch {
            val opened = runCatching { withContext(Dispatchers.IO) { RemoteSources.open(applicationContext, profile) } }
            b.progress.showIf(busy)
            opened.onSuccess { source -> pane.load(Place.Remote(profile, source, RemotePaths.normalize(profile.basePath))) }
                .onFailure { toast(getString(R.string.dual_failed, it.message ?: it.javaClass.simpleName)) }
        }
    }

    // ───────────────────────── the actions ─────────────────────────

    private fun transfer(move: Boolean) {
        val from = active
        val to = other()
        if (from.selected.isEmpty() || busy) return
        when (val src = from.place) {
            is Place.Folder -> when (val dst = to.place) {
                is Place.Folder -> localToLocal(from.selectedFiles(), dst.dir, move)
                is Place.Remote -> localToRemote(from.selectedFiles(), dst, move)
                is Place.Archive -> toast(getString(R.string.dual_read_only))
            }
            is Place.Archive -> when (val dst = to.place) {
                is Place.Folder -> extractOut(src, from.selectedEntries(), dst.dir)
                else -> toast(getString(R.string.dual_not_supported))
            }
            is Place.Remote -> when (val dst = to.place) {
                is Place.Folder -> remoteToLocal(src, from.selectedItems(), dst.dir, move)
                is Place.Remote -> remoteToRemote(src, from.selectedItems(), dst, move)
                is Place.Archive -> toast(getString(R.string.dual_read_only))
            }
        }
    }

    private fun localToLocal(files: List<File>, dest: File, move: Boolean) {
        runOp(if (move) R.string.dual_moving else R.string.dual_copying) { op ->
            for (f in files) {
                if (f.isDirectory && PaneRules.isInsideOrSame(f, dest)) throw IOException(getString(R.string.dual_inside))
                if (move && f.parentFile?.canonicalPath == dest.canonicalPath) continue // already there
                op.ticker.label(f.name)
                op.ticker.tick(0)
                if (move) FileOps.move(f, dest, op.ticker) else FileOps.copy(f, dest, op.ticker)
            }
        }
    }

    private fun localToRemote(files: List<File>, dst: Place.Remote, move: Boolean) {
        runOp(R.string.dual_uploading) { op ->
            for (f in files) {
                if (dst.source.stat(RemotePaths.childOf(dst.path, f.name)) != null) throw IOException(getString(R.string.dual_exists_there, f.name))
            }
            val local = LocalFileSource()
            for (f in files) {
                Transfer.copy(local, f.path, dst.source, RemotePaths.childOf(dst.path, f.name), op.progress)
                if (move) FileOps.delete(f, op.ticker)
            }
        }
    }

    private fun remoteToLocal(src: Place.Remote, items: List<FileItem>, dest: File, move: Boolean) {
        runOp(R.string.dual_downloading) { op ->
            val local = LocalFileSource()
            for (item in items) {
                val target = FileOps.uniqueTarget(dest, item.name) // a local file is never overwritten
                Transfer.copy(src.source, item.path, local, target.path, op.progress)
                if (move) src.source.delete(item.path, true)
            }
        }
    }

    private fun remoteToRemote(src: Place.Remote, items: List<FileItem>, dst: Place.Remote, move: Boolean) {
        runOp(if (move) R.string.dual_moving else R.string.dual_copying) { op ->
            for (item in items) {
                if (dst.source.stat(RemotePaths.childOf(dst.path, item.name)) != null) throw IOException(getString(R.string.dual_exists_there, item.name))
            }
            for (item in items) {
                Transfer.copy(src.source, item.path, dst.source, RemotePaths.childOf(dst.path, item.name), op.progress)
                if (move) src.source.delete(item.path, true)
            }
        }
    }

    /** Takes the selected entries out of an archive into a new folder named after it, so nothing there is overwritten. */
    private fun extractOut(src: Place.Archive, entries: List<Entry>, dest: File) {
        val inners = entries.map { Archives.innerOf(src.file.path, it.path) }
        runOp(R.string.dual_extracting) { op ->
            val target = FileOps.uniqueTarget(dest, Archives.baseName(src.file.name))
            Archives.extract(src.file, inners, src.inner, target, op.ticker)
        }
    }

    private fun deleteSelected() {
        val from = active
        if (from.selected.isEmpty() || busy) return
        when (val p = from.place) {
            is Place.Folder -> deleteLocal(from.selectedFiles())
            is Place.Archive -> toast(getString(R.string.dual_archive_delete))
            is Place.Remote -> {
                val items = from.selectedItems()
                confirmDelete(items.size, R.string.dual_forever) {
                    runOp(R.string.dual_deleting) { for (item in items) p.source.delete(item.path, true) }
                }
            }
        }
    }

    private fun deleteLocal(files: List<File>) {
        val toTrash = Prefs.useTrash(this) && files.none { TrashBin.isInTrash(it) }
        confirmDelete(files.size, if (toTrash) R.string.dual_to_trash else R.string.dual_forever) {
            if (toTrash) {
                val volumes = Volumes.list(this)
                runOp(R.string.dual_trashing) { op ->
                    for (f in files) {
                        op.ticker.label(f.name)
                        op.ticker.tick(0)
                        val item = TrashBin.moveToTrashAt(volumes, f) ?: throw IOException(f.name)
                        FileLabels.migrate(applicationContext, f.path, item.path)
                    }
                }
            } else {
                runOp(R.string.dual_deleting) { op -> for (f in files) FileOps.delete(f, op.ticker) }
            }
        }
    }

    private fun confirmDelete(count: Int, messageRes: Int, onYes: () -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.dual_delete_q, count))
            .setMessage(messageRes)
            .setPositiveButton(R.string.dual_delete) { _, _ -> onYes() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun newFolder() {
        val pane = active
        when (val p = pane.place) {
            is Place.Archive -> toast(getString(R.string.dual_archive_delete))
            is Place.Folder -> Dialogs.input(this, R.string.new_folder_title, "") { name ->
                val clean = name.trim()
                if (!PaneRules.isValidFolderName(clean)) {
                    toast(getString(R.string.dual_bad_name))
                } else {
                    val target = File(p.dir, clean)
                    when {
                        target.exists() -> toast(getString(R.string.dual_exists))
                        target.mkdir() -> pane.load()
                        else -> toast(getString(R.string.dual_cannot_open))
                    }
                }
            }
            is Place.Remote -> Dialogs.input(this, R.string.new_folder_title, "") { name ->
                val clean = name.trim()
                if (!PaneRules.isValidFolderName(clean) || !RemotePaths.isSafeName(clean)) {
                    toast(getString(R.string.dual_bad_name))
                } else {
                    runOp(R.string.dual_new_folder) { p.source.mkdir(RemotePaths.childOf(p.path, clean)) }
                }
            }
        }
    }

    /**
     * Runs [block] off the main thread, shows its progress, and reads both places again when it ends. Leaving the screen
     * cancels it: local operations check the job at every step, and a network copy is told to stop at its next read.
     */
    private fun runOp(labelRes: Int, block: (Op) -> Unit) {
        if (busy) return
        busy = true
        b.progress.showIf(true)
        b.tvStatus.text = getString(labelRes)
        for (button in listOf(b.btnCopy, b.btnMove, b.btnDelete, b.btnNewFolder)) button.isEnabled = false
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val scope = this
                    val ticker = object : FileOps.Ticker {
                        override fun tick(bytes: Long) {
                            scope.ensureActive()
                        }

                        override fun label(name: String) {
                            runOnUiThread { b.tvStatus.text = getString(labelRes) + ": " + name }
                        }
                    }
                    val progress = Transfer.Progress { name -> ticker.label(name) }
                    val watch = scope.coroutineContext[Job]?.invokeOnCompletion { cause -> if (cause != null) progress.cancelled = true }
                    try {
                        block(Op(ticker, progress))
                    } finally {
                        watch?.dispose()
                    }
                }
                Toast.makeText(this@DualPaneActivity, R.string.dual_done, Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@DualPaneActivity, getString(R.string.dual_failed, e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
            } finally {
                busy = false
                b.progress.showIf(false)
                reloadBoth()
                refreshBar()
            }
        }
    }
}
