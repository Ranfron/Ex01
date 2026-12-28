// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Application
import android.os.FileObserver
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.ArchiveEdit
import com.example.explorerpro.fs.archive.ArchiveFileSource
import com.example.explorerpro.fs.ArchivePasswordRequired
import com.example.explorerpro.fs.Archives
import com.example.explorerpro.fs.EncryptedZip
import com.example.explorerpro.fs.Category
import com.example.explorerpro.fs.Conflict
import com.example.explorerpro.fs.Duplicates
import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.ContentSearch
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.JunkFinder
import com.example.explorerpro.fs.JunkKind
import com.example.explorerpro.fs.Location
import com.example.explorerpro.fs.MediaQuery
import com.example.explorerpro.fs.ImageTools
import com.example.explorerpro.fs.NameMatch
import com.example.explorerpro.fs.OrganizeBy
import com.example.explorerpro.fs.Organizer
import com.example.explorerpro.fs.SearchFilter
import com.example.explorerpro.fs.Shred
import com.example.explorerpro.fs.SortBy
import com.example.explorerpro.fs.Vault
import com.example.explorerpro.fs.SevenZip
import com.example.explorerpro.fs.Tar
import com.example.explorerpro.fs.TrashBin
import com.example.explorerpro.fs.TypeGroup
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.encode
import com.example.explorerpro.fs.sortEntries
import com.example.explorerpro.fs.FolderView
import com.example.explorerpro.util.AllFiles
import com.example.explorerpro.util.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Everything the main screen shows, in one immutable [State]. All disk work runs on a background
 * thread; long operations (copy, move, delete, zip...) can be cancelled and report progress.
 */
class MainViewModel(private val app: Application) : AndroidViewModel(app) {

    /** [fraction] below 0 means "unknown" (indeterminate bar). */
    data class Progress(val labelRes: Int, val name: String, val fraction: Float)

    /** A short message for the user. It carries a string resource, so the screen words it in its own language. */
    class Msg(val res: Int, val args: List<Any> = emptyList())

    /** An archive wants a password. The screen asks, stores it in ArchivePasswords and then calls [retry]. */
    class PasswordRequest(val archive: File, val wrong: Boolean, val retry: () -> Unit)

    data class State(
        val tabs: List<Location>,
        val active: Int,
        val entries: List<Entry> = emptyList(),
        val loaded: Boolean = false,
        val loading: Boolean = false,
        val selected: Set<String> = emptySet(),
        val query: String? = null,
        /** Type / size / date conditions of the open search (see [SearchFilter]). */
        val filter: SearchFilter = SearchFilter.NONE,
        val clipboard: List<File> = emptyList(),
        val cut: Boolean = false,
        val progress: Progress? = null,
        val sortBy: SortBy = SortBy.NAME,
        val desc: Boolean = false,
        val grid: Boolean = false,
        val hidden: Boolean = false,
        val thumbs: Boolean = true,
        val confirmDelete: Boolean = true,
        val foldersFirst: Boolean = true,
        val bookmarks: List<String> = emptyList(),
        val allFiles: Boolean = false,
        /** The open folder has its own sort and view ("This folder only"); [sortBy], [desc] and [grid] are then its own. */
        val folderOwn: Boolean = false
    ) {
        val location: Location get() = tabs[active]
    }

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _events = Channel<Msg>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private val _passwordRequests = Channel<PasswordRequest>(Channel.BUFFERED)
    val passwordRequests = _passwordRequests.receiveAsFlow()

    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var opJob: Job? = null

    private val _undoOffer = MutableStateFlow<UndoOffer?>(null)

    /** The last change that can be taken back: rename, or move to trash. Cleared by a tap on Undo. */
    val undoOffer: StateFlow<UndoOffer?> = _undoOffer.asStateFlow()

    /** Items inside granted folders, read through the DocStore of their own tree. */
    private val safVfs = com.example.explorerpro.fs.vfs.SafVfs({ treeUri ->
        com.example.explorerpro.fs.DocumentsStore(app.contentResolver, android.net.Uri.parse(treeUri))
    })

    private fun initialState(): State {
        val home: Location = Location.Dir(Volumes.primaryRoot().path)
        val saved = Prefs.tabs(app).mapNotNull { Location.decode(it) }
            .filter {
                when (it) {
                    is Location.Dir -> File(it.path).isDirectory
                    is Location.Arc -> File(it.archive).isFile
                    else -> true
                }
            }
        val tabs = if (saved.isEmpty()) listOf(home) else saved
        return State(
            tabs = tabs,
            active = Prefs.activeTab(app).coerceIn(0, tabs.size - 1),
            sortBy = Prefs.sortBy(app),
            desc = Prefs.sortDesc(app),
            grid = Prefs.grid(app),
            hidden = Prefs.showHidden(app),
            thumbs = Prefs.thumbs(app),
            confirmDelete = Prefs.confirmDelete(app),
            foldersFirst = Prefs.foldersFirst(app),
            bookmarks = Prefs.bookmarks(app),
            allFiles = AllFiles.granted(app)
        )
    }

    private fun emit(res: Int, vararg args: Any) {
        _events.trySend(Msg(res, args.toList()))
    }

    private fun persistTabs() {
        val s = _state.value
        // a duplicate or junk scan is never restarted by itself at the next launch: that tab comes back as the folder
        Prefs.setTabs(app, s.tabs.map { loc ->
            val saved: Location = when (loc) {
                is Location.Dupes -> Location.Dir(loc.root)
                is Location.Junk -> Location.Dir(loc.root)
                is Location.Saf -> Location.Dir(Volumes.primaryRoot().path)
                else -> loc
            }
            saved.encode()
        })
        Prefs.setActiveTab(app, s.active)
    }

    // ───────────────────────────── loading ─────────────────────────────

    fun reload() {
        val s = _state.value
        val q = s.query
        // a filter alone (empty search box) is a search too
        if (q != null && (q.isNotBlank() || s.filter.active)) search(q) else loadPlain()
    }

    /** [silent] = a refresh the user did not ask for (the folder changed on its own): no spinner, no error message. */
    private fun loadPlain(silent: Boolean = false) {
        loadJob?.cancel()
        searchJob?.cancel()
        syncFolderView()
        val s = _state.value
        val loc = s.location
        watch(loc)
        if (!silent) _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            var reported = false
            val result: List<Entry>? = try {
                withContext(Dispatchers.IO) { loadEntries(loc, s) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ArchivePasswordRequired) {
                reported = true
                if (!silent) _passwordRequests.trySend(PasswordRequest(e.archive, e.wrong) { reload() })
                null
            } catch (e: Exception) {
                reported = true
                if (!silent) emit(R.string.error_fmt, e.message ?: e.javaClass.simpleName)
                null
            } finally {
                if (loc is Location.Dupes || loc is Location.Junk) _state.update { it.copy(progress = null) }
            }
            if (result == null) {
                if (silent) return@launch // the list on screen stays as it is
                if (s.allFiles && !reported) emit(R.string.cannot_open)
                _state.update { cur ->
                    if (cur.location != loc) cur else cur.copy(entries = emptyList(), loaded = true, loading = false)
                }
                return@launch
            }
            val paths = HashSet<String>()
            for (e in result) paths.add(e.path)
            _state.update { cur ->
                if (cur.location != loc) {
                    cur // the user already went somewhere else
                } else {
                    cur.copy(
                        entries = result,
                        loaded = true,
                        loading = false,
                        selected = cur.selected.filterTo(HashSet<String>()) { it in paths }
                    )
                }
            }
        }
    }

    private suspend fun CoroutineScope.loadEntries(loc: Location, s: State): List<Entry>? = when (loc) {
        is Location.Dir -> {
            val files = File(loc.path).listFiles()
            if (files == null) {
                null
            } else {
                val list = ArrayList<Entry>(files.size)
                for (f in files) {
                    ensureActive()
                    if (!s.hidden && f.name.startsWith(".")) continue
                    list.add(Entry.of(f))
                }
                sortEntries(list, s.sortBy, s.desc, s.foldersFirst)
            }
        }

        is Location.Cat -> {
            val list = MediaQuery.query(app, loc.category, s.hidden)
            when (loc.category) {
                Category.RECENT -> list // already newest first
                Category.LARGE -> list.sortedByDescending { it.size }
                else -> sortEntries(list, s.sortBy, s.desc, s.foldersFirst)
            }
        }

        is Location.Saf -> {
            val rows = safVfs.list(loc.source) // suspends, so leaving the folder cancels it
            sortEntries(rows.filter { s.hidden || !it.name.startsWith(".") }, s.sortBy, s.desc, s.foldersFirst)
        }

        is Location.Arc -> sortEntries(Archives.list(File(loc.archive), loc.inner), s.sortBy, s.desc, s.foldersFirst)

        is Location.Trash -> TrashBin.list(Volumes.list(app)).sortedByDescending { it.modified }

        is Location.Dupes -> scanDuplicates(loc, s)

        is Location.Junk -> scanJunk(loc, s)
    }

    /**
     * Groups of identical files below the folder; a group stays together in the list. Groups appear as they are confirmed
     * (numbered in that order) and are put in order of wasted space when the search is over.
     */
    private fun CoroutineScope.scanDuplicates(loc: Location.Dupes, s: State): List<Entry> {
        val ticker = Tick(this, R.string.scanning, 0L)
        ticker.label("")
        fun rows(files: List<File>, number: Int) = files.map { Entry.of(it).copy(group = number, note = it.parent) }
        val soFar = ArrayList<Entry>()
        var shown = 0
        var shownAt = 0L
        val groups = Duplicates.find(File(loc.root), s.hidden, ticker) { found ->
            val now = SystemClock.elapsedRealtime()
            // the first ones at once; when they come by the hundred, only a few times a second
            if (found.size > shown && (found.size <= 40 || now - shownAt >= 400)) {
                while (shown < found.size) {
                    soFar.addAll(rows(found[shown], shown + 1))
                    shown++
                }
                shownAt = now
                showPartial(loc, ArrayList(soFar))
            }
        }
        val out = ArrayList<Entry>()
        groups.forEachIndexed { index, files -> out.addAll(rows(files, index + 1)) }
        return stillThere(loc, out) // something may have been deleted while the search went on
    }

    /** Junk below the folder, the biggest first. Each row says why it is listed and where it lives. */
    private fun CoroutineScope.scanJunk(loc: Location.Junk, s: State): List<Entry> {
        val ticker = Tick(this, R.string.scanning, 0L)
        ticker.label("")
        val rows = ArrayList<Entry>() // in the order found; sorted by size when the walk is over
        var shownAt = 0L
        fun take(found: List<JunkFinder.Item>) {
            while (rows.size < found.size) {
                ensureActive()
                val item = found[rows.size]
                val base = Entry.of(item.file)
                val size = if (item.kind == JunkKind.THUMBNAILS) FileOps.size(item.file) else base.size
                val note = app.getString(junkReason(item.kind)) + " • " + (item.file.parent ?: "")
                rows.add(base.copy(size = size, note = note))
            }
        }
        val all = JunkFinder.find(File(loc.root), s.hidden, ticker) { found ->
            val now = SystemClock.elapsedRealtime()
            if (found.size > rows.size && now - shownAt >= 500) {
                shownAt = now
                take(found)
                showPartial(loc, ArrayList(rows))
            }
        }
        take(all)
        return stillThere(loc, rows).sortedByDescending { it.size }
    }

    /** Shows what a long scan has found so far. The scan goes on, so the loading and progress bars stay. */
    private fun CoroutineScope.showPartial(loc: Location, rows: List<Entry>) {
        if (!isActive) return // left, or a newer load has taken over
        val live = stillThere(loc, rows)
        _state.update { cur ->
            if (cur.location != loc || !cur.loading) cur else cur.copy(entries = live, loaded = true)
        }
    }

    /**
     * The rows of a scan list that still exist. A duplicate group with a single file left is no duplicate any more and goes
     * too, so the last copy is never shown as one to delete.
     */
    private fun stillThere(loc: Location, rows: List<Entry>): List<Entry> {
        val left = rows.filter { it.localFileOrNull?.exists() ?: true }
        if (loc !is Location.Dupes) return left
        val perGroup = left.groupingBy { it.group }.eachCount()
        return left.filter { (perGroup[it.group] ?: 0) > 1 }
    }

    private fun junkReason(kind: JunkKind): Int = when (kind) {
        JunkKind.EMPTY_FOLDER -> R.string.junk_empty_folder
        JunkKind.EMPTY_FILE -> R.string.junk_empty_file
        JunkKind.TEMP_FILE -> R.string.junk_temp_file
        JunkKind.THUMBNAILS -> R.string.junk_thumbnails
        JunkKind.INSTALLER -> R.string.junk_installer
    }

    // ───────────────────────────── navigation and tabs ─────────────────────────────

    fun openLocation(loc: Location) {
        searchJob?.cancel()
        _state.update { s ->
            val tabs = s.tabs.toMutableList()
            tabs[s.active] = loc
            s.copy(tabs = tabs, selected = emptySet(), query = null, entries = emptyList(), loaded = false)
        }
        persistTabs()
        loadPlain()
    }

    /** One step up. Returns false when there is nowhere to go (the screen then closes). */
    fun goUp(): Boolean {
        return when (val loc = _state.value.location) {
            is Location.Cat, is Location.Trash -> {
                openLocation(Location.Dir(Volumes.primaryRoot().path))
                true
            }

            is Location.Dupes -> {
                openLocation(Location.Dir(loc.root))
                true
            }

            is Location.Junk -> {
                openLocation(Location.Dir(loc.root))
                true
            }

            is Location.Saf -> {
                val up = com.example.explorerpro.fs.SafNav.parentOf(loc)
                if (up == null) openLocation(Location.Dir(Volumes.primaryRoot().path)) else openLocation(up)
                true
            }

            is Location.Arc -> {
                if (loc.inner.isEmpty()) {
                    openLocation(Location.Dir(File(loc.archive).parent ?: Volumes.primaryRoot().path))
                } else {
                    openLocation(Location.Arc(loc.archive, loc.inner.substringBeforeLast('/', "")))
                }
                true
            }

            is Location.Dir -> {
                val dir = File(loc.path)
                val stops = Volumes.list(app).map { it.root.path } + "/"
                val parent = dir.parentFile
                if (dir.path in stops || parent == null) {
                    false
                } else {
                    openLocation(Location.Dir(parent.path))
                    true
                }
            }
        }
    }

    fun newTab() {
        _state.update { s ->
            s.copy(
                tabs = s.tabs + s.location,
                active = s.tabs.size,
                selected = emptySet(),
                query = null
            )
        }
        persistTabs()
        loadPlain()
    }

    fun selectTab(index: Int) {
        val s = _state.value
        if (index == s.active || index !in s.tabs.indices) return
        _state.update {
            it.copy(active = index, selected = emptySet(), query = null, entries = emptyList(), loaded = false)
        }
        persistTabs()
        loadPlain()
    }

    fun closeTab(index: Int) {
        val s = _state.value
        if (s.tabs.size <= 1 || index !in s.tabs.indices) return
        val tabs = s.tabs.toMutableList()
        tabs.removeAt(index)
        val closedActive = index == s.active
        val active = when {
            index < s.active -> s.active - 1
            closedActive -> minOf(index, tabs.size - 1)
            else -> s.active
        }
        _state.update {
            if (closedActive) {
                it.copy(tabs = tabs, active = active, selected = emptySet(), query = null, entries = emptyList(), loaded = false)
            } else {
                it.copy(tabs = tabs, active = active)
            }
        }
        persistTabs()
        if (closedActive) loadPlain()
    }

    // ───────────────────────────── settings that change the list ─────────────────────────────

    fun setSort(by: SortBy) {
        val s = _state.value
        if (s.folderOwn) saveFolderView(s.location, FolderView(by, s.desc, s.grid)) else Prefs.setSortBy(app, by)
        _state.update { it.copy(sortBy = by) }
        reload()
    }

    fun toggleDesc() {
        val s = _state.value
        val value = !s.desc
        if (s.folderOwn) saveFolderView(s.location, FolderView(s.sortBy, value, s.grid)) else Prefs.setSortDesc(app, value)
        _state.update { it.copy(desc = value) }
        reload()
    }

    fun setGrid(value: Boolean) {
        val s = _state.value
        if (s.folderOwn) saveFolderView(s.location, FolderView(s.sortBy, s.desc, value)) else Prefs.setGrid(app, value)
        _state.update { it.copy(grid = value) }
    }

    /**
     * "This folder only" in the sort menu. On: the sort and view now on screen are kept for this folder alone, and later
     * changes in it stay in it. Off: the folder forgets them and the app-wide choice applies again.
     */
    fun setFolderOwn(on: Boolean) {
        val s = _state.value
        val dir = s.location as? Location.Dir ?: return
        if (on) {
            Prefs.setFolderView(app, dir.path, FolderView(s.sortBy, s.desc, s.grid))
            _state.update { it.copy(folderOwn = true) }
        } else {
            Prefs.clearFolderView(app, dir.path)
            syncFolderView()
            reload()
        }
    }

    private fun saveFolderView(loc: Location, view: FolderView) {
        val dir = loc as? Location.Dir ?: return
        Prefs.setFolderView(app, dir.path, view)
    }

    /**
     * Puts the sort and view that belong to the open place into the state: the folder's own when it has one, otherwise the
     * app-wide choice (which is also what every other place, such as a category or an archive, uses). Called before every
     * load, so each way of getting to a folder (opening, going up, a tab, a refresh) shows it the way it was left.
     */
    private fun syncFolderView() {
        val s = _state.value
        val own = (s.location as? Location.Dir)?.let { Prefs.folderView(app, it.path) }
        val by = own?.sortBy ?: Prefs.sortBy(app)
        val desc = own?.desc ?: Prefs.sortDesc(app)
        val grid = own?.grid ?: Prefs.grid(app)
        val has = own != null
        if (s.sortBy != by || s.desc != desc || s.grid != grid || s.folderOwn != has) {
            _state.update { it.copy(sortBy = by, desc = desc, grid = grid, folderOwn = has) }
        }
    }

    fun setHidden(value: Boolean) {
        Prefs.setShowHidden(app, value)
        _state.update { it.copy(hidden = value) }
        reload()
    }

    /** The settings screen writes the preferences directly; the main screen picks them up when it returns. */
    fun syncPrefs() {
        val before = _state.value
        val hidden = Prefs.showHidden(app)
        val foldersFirst = Prefs.foldersFirst(app)
        _state.update {
            it.copy(
                grid = if (it.folderOwn) it.grid else Prefs.grid(app), // a folder with its own view keeps it
                thumbs = Prefs.thumbs(app),
                confirmDelete = Prefs.confirmDelete(app),
                foldersFirst = foldersFirst,
                hidden = hidden,
                bookmarks = Prefs.bookmarks(app)
            )
        }
        if (hidden != before.hidden || foldersFirst != before.foldersFirst) reload()
    }

    fun setAllFiles(granted: Boolean) {
        if (_state.value.allFiles == granted) return
        _state.update { it.copy(allFiles = granted) }
        if (granted) reload()
    }

    fun toggleBookmark(path: String) {
        val list = _state.value.bookmarks.toMutableList()
        val added = if (list.remove(path)) {
            false
        } else {
            list.add(path)
            true
        }
        Prefs.setBookmarks(app, list)
        _state.update { it.copy(bookmarks = list) }
        emit(if (added) R.string.bookmark_added else R.string.bookmark_removed)
    }

    // ───────────────────────────── selection and clipboard ─────────────────────────────

    fun selectedEntries(): List<Entry> {
        val s = _state.value
        return s.entries.filter { it.path in s.selected }
    }

    /** The row picked last: a long press on another row selects everything from here to there. */
    private var anchor: String? = null

    fun toggle(path: String) {
        if (path !in _state.value.selected) anchor = path
        _state.update { s -> s.copy(selected = if (path in s.selected) s.selected - path else s.selected + path) }
    }

    /** Long press: starts a selection; with one already open, selects the whole range up to this row. */
    fun startSelection(path: String) {
        val from = anchor
        _state.update { s -> s.copy(selected = SelectionRange.extend(s.entries.map { it.path }, s.selected, from, path)) }
        anchor = path
    }

    fun selectAll() {
        _state.update { s -> s.copy(selected = s.entries.mapTo(LinkedHashSet<String>()) { it.path }) }
    }

    fun invertSelection() {
        _state.update { s ->
            s.copy(selected = s.entries.map { it.path }.filterTo(LinkedHashSet<String>()) { it !in s.selected })
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selected = emptySet()) }
    }

    /** Opens a folder of a granted folder that is shown in the main screen. */
    fun openSafFolder(entry: Entry) {
        val src = entry.source as? com.example.explorerpro.fs.Source.Saf ?: return
        val here = _state.value.location as? Location.Saf
        val target = if (here != null && here.treeUri == src.treeUri) {
            com.example.explorerpro.fs.SafNav.childOf(here, src.documentId, src.displayName)
        } else {
            Location.Saf(src.treeUri, src.documentId, src.displayName, emptyList())
        }
        openLocation(target)
    }

    /** Opens the top folder of a granted folder (from the Folder access screen). */
    fun openGrant(treeUri: String) {
        viewModelScope.launch {
            val root = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = android.net.Uri.parse(treeUri)
                    val id = android.provider.DocumentsContract.getTreeDocumentId(uri)
                    val name = com.example.explorerpro.util.SafGrants.displayName(app, uri) ?: uri.lastPathSegment.orEmpty()
                    Location.Saf(treeUri, id, name, emptyList())
                }.getOrNull()
            }
            if (root != null) openLocation(root) else emit(R.string.error_fmt, treeUri)
        }
    }

    /** A granted-folder file is copied into the app's cache, then handed to [onReady]. The previous copy is removed first. */
    fun openSafFile(entry: Entry, onReady: (File) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(app.cacheDir, "saf-open").apply { deleteRecursively(); mkdirs() }
                    val target = File(dir, entry.name)
                    safVfs.read(entry.source).use { input -> target.outputStream().use { input.copyTo(it) } }
                    target
                }
            }
            result.onSuccess(onReady).onFailure { emit(R.string.error_fmt, it.message ?: it.javaClass.simpleName) }
        }
    }

    /** Deletes the selected items of a granted folder through SafVfs. Nothing goes to the trash. */
    private fun deleteGranted() {
        val targets = selectedEntries().filter { !it.isLocal }.map { it.source }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            val failed = withContext(Dispatchers.IO) {
                targets.count { !runCatching { safVfs.delete(it) }.getOrDefault(false) }
            }
            _state.update { it.copy(selected = emptySet()) }
            if (failed == 0) emit(R.string.saf_deleted, targets.size) else emit(R.string.saf_delete_failed, failed)
            reload()
        }
    }

    /** Renames one item of a granted folder through SafVfs. */
    private fun renameGranted(path: String, newName: String) {
        val source = _state.value.entries.firstOrNull { it.path == path }?.source ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { safVfs.rename(source, newName) } }
            result.onSuccess { reload() }.onFailure { emit(R.string.error_fmt, it.message ?: it.javaClass.simpleName) }
        }
    }

    /** Copies the selected granted-folder items into [destination] on the phone, through CopyOut. */
    fun copyOutSelected(destination: File) {
        val items = selectedEntries().filter { !it.isLocal }.map { it.source }
        if (items.isEmpty()) {
            emit(R.string.saf_copy_out_none)
            return
        }
        emit(R.string.saf_copying_out)
        viewModelScope.launch {
            val report = withContext(Dispatchers.IO) {
                com.example.explorerpro.fs.vfs.CopyOut(safVfs).copyAll(items, destination) { false }
            }
            _state.update { it.copy(selected = emptySet()) }
            emit(R.string.saf_copied_out, report.verified.size + report.unverified.size, report.failed.size)
        }
    }

    /** Offers a change for undo: the snackbar shows it, and a tap runs [run]. */
    private fun offerUndo(message: Int, run: () -> Boolean) {
        _undoOffer.value = UndoOffer(message, run)
    }

    /** Puts trashed items back and moves their labels back with them. False when any item did not come back. */
    private fun undoTrash(moved: List<Pair<File, File>>): Boolean {
        var allBack = true
        for ((_, item) in moved) {
            val back = TrashBin.restoreTo(item)
            if (back == null) {
                allBack = false
            } else {
                com.example.explorerpro.util.FileLabels.migrate(app, item.path, back.path)
            }
        }
        return allBack
    }

    /** Runs the offered undo, if it is still there. */
    fun undo() {
        val offer = _undoOffer.value ?: return
        _undoOffer.value = null
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { offer.run() }.getOrDefault(false) }
            emit(if (ok) R.string.undo_done else R.string.undo_failed)
            reload()
        }
    }

    /** Granted folders are read-only for now: a change is refused with a message. */
    private fun refuseGranted(): Boolean {
        val grantedHere = _state.value.location is Location.Saf
        val grantedSelected = selectedEntries().any { !it.isLocal }
        if (grantedHere || grantedSelected) {
            emit(R.string.saf_readonly_here)
            return true
        }
        return false
    }

    fun toClipboard(move: Boolean) {
        if (refuseGranted()) return
        val files = selectedFiles()
        _state.update { it.copy(clipboard = files, cut = move, selected = emptySet()) }
    }

    /** Files picked on the Home page use the same clipboard as a folder selection. */
    fun toClipboard(files: List<File>, move: Boolean) {
        _state.update { it.copy(clipboard = files, cut = move, selected = emptySet()) }
    }

    fun clearClipboard() {
        _state.update { it.copy(clipboard = emptyList()) }
    }

    // ───────────────────────────── search (this folder and everything below it) ─────────────────────────────

    fun startSearch() {
        _state.update { it.copy(query = "", filter = SearchFilter.NONE) }
    }

    fun endSearch() {
        searchJob?.cancel()
        _state.update { it.copy(query = null, filter = SearchFilter.NONE) }
        loadPlain()
    }

    /** Applies the type / size / date conditions to the open search (works with an empty search box too). */
    fun setFilter(filter: SearchFilter) {
        if (_state.value.query == null) return
        _state.update { it.copy(filter = filter) }
        search(_state.value.query ?: "")
    }

    fun search(q: String) {
        searchJob?.cancel()
        loadJob?.cancel()
        _state.update { it.copy(query = q, selected = emptySet()) }
        if (q.isBlank() && !_state.value.filter.active) {
            loadPlain()
            return
        }
        searchJob = viewModelScope.launch {
            delay(300) // wait until the user stops typing
            val s = _state.value
            val loc = s.location
            _state.update { it.copy(loading = true) }
            val found = try {
                withContext(Dispatchers.IO) {
                    runSearch(loc, q.trim(), s) { rows ->
                        _state.update { cur ->
                            if (cur.query != q || cur.location != loc) cur else cur.copy(entries = rows, loaded = true)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ArchivePasswordRequired) {
                _passwordRequests.trySend(PasswordRequest(e.archive, e.wrong) { reload() })
                emptyList()
            } catch (e: Exception) {
                // a damaged archive or a refused media query must end the search, not the app
                emit(R.string.error_fmt, e.message ?: e.javaClass.simpleName)
                emptyList()
            }
            _state.update { cur -> if (cur.query != q) cur else cur.copy(entries = found, loaded = true, loading = false) }
        }
    }

    private fun CoroutineScope.runSearch(
        loc: Location,
        q: String,
        s: State,
        onPartial: (List<Entry>) -> Unit
    ): List<Entry> {
        val out = ArrayList<Entry>()
        var shown = 0
        var shownAt = SystemClock.elapsedRealtime()
        val match = NameMatch.of(q) // plain text, wildcards (*.jpg) or re:regex
        val filter = s.filter
        // "search inside files": the typed words are looked for in the text files, and the first match is shown
        val inside = if (filter.inContent && q.isNotBlank()) ContentSearch.matcher(q) else null
        when (loc) {
            is Location.Saf -> Unit // searching inside granted folders comes later

            is Location.Dir -> {
                val root = File(loc.path)
                val walk = root.walkTopDown().onEnter {
                    !FileOps.isSymlink(it) && (s.hidden || it == root || !it.name.startsWith("."))
                }
                for (f in walk) {
                    ensureActive()
                    // matches appear while a big tree is still being walked, a few times a second at most
                    if (out.size > shown && SystemClock.elapsedRealtime() - shownAt >= 400) {
                        shown = out.size
                        shownAt = SystemClock.elapsedRealtime()
                        onPartial(sortEntries(ArrayList(out), s.sortBy, s.desc, s.foldersFirst))
                    }
                    if (f == root) continue
                    if (!s.hidden && f.name.startsWith(".")) continue
                    if (inside != null) {
                        if (!f.isFile || !ContentSearch.looksLikeText(f)) continue
                        val hit = ContentSearch.find(f, inside) ?: continue
                        val e = Entry.of(f)
                        if (filter.accept(e)) {
                            out.add(e.copy(note = "L${hit.line}: ${hit.snippet}"))
                            if (out.size >= 1000) break
                        }
                        continue
                    }
                    if (match(f.name)) {
                        val e = Entry.of(f)
                        if (filter.accept(e)) {
                            out.add(e)
                            if (out.size >= 1000) break
                        }
                    }
                }
            }

            is Location.Cat -> {
                for (e in MediaQuery.query(app, loc.category, s.hidden)) {
                    ensureActive()
                    if (inside != null) {
                        val local = e.localFileOrNull ?: continue
                        if (!filter.accept(e) || !ContentSearch.looksLikeText(local)) continue
                        val hit = ContentSearch.find(local, inside) ?: continue
                        out.add(e.copy(note = "L${hit.line}: ${hit.snippet}"))
                    } else if (match(e.name) && filter.accept(e)) {
                        out.add(e)
                    }
                }
            }

            is Location.Arc -> {
                for (e in Archives.search(File(loc.archive), match, 1000)) {
                    if (filter.accept(e)) out.add(e)
                }
            }

            is Location.Trash -> {
                for (e in TrashBin.list(Volumes.list(app))) {
                    ensureActive()
                    if (match(e.name) && filter.accept(e)) out.add(e)
                }
            }

            is Location.Dupes, is Location.Junk -> {
                // these lists are not searchable (the menu hides the search button)
            }
        }
        return sortEntries(out, s.sortBy, s.desc, s.foldersFirst)
    }

    // ───────────────────────────── file operations ─────────────────────────────

    private inner class Tick(
        private val scope: CoroutineScope,
        private val labelRes: Int,
        private val total: Long
    ) : FileOps.Ticker {
        private var done = 0L
        private var last = 0L
        private var name = ""

        override fun label(name: String) {
            this.name = name
            publish(true)
        }

        override fun tick(bytes: Long) {
            scope.ensureActive() // a cancelled operation stops here
            done += bytes
            publish(false)
        }

        private fun publish(force: Boolean) {
            val now = SystemClock.elapsedRealtime()
            if (!force && now - last < 100) return
            last = now
            val fraction = if (total > 0) (done.toDouble() / total).toFloat().coerceIn(0f, 1f) else -1f
            _state.update { it.copy(progress = Progress(labelRes, name, fraction)) }
        }
    }

    private fun launchOp(
        labelRes: Int,
        announce: Boolean,
        total: () -> Long,
        refresh: Boolean = true,
        work: (FileOps.Ticker) -> Unit
    ) {
        if (opJob?.isActive == true) {
            emit(R.string.busy)
            return
        }
        opJob = viewModelScope.launch {
            _state.update { it.copy(progress = Progress(labelRes, "", -1f)) }
            try {
                withContext(Dispatchers.IO) { work(Tick(this, labelRes, total())) }
                if (announce) emit(R.string.done)
            } catch (e: CancellationException) {
                emit(R.string.cancelled)
            } catch (e: ArchivePasswordRequired) {
                _passwordRequests.trySend(
                    PasswordRequest(e.archive, e.wrong) { launchOp(labelRes, announce, total, refresh, work) }
                )
            } catch (e: Exception) {
                emit(R.string.error_fmt, e.message ?: e.javaClass.simpleName)
            } finally {
                _state.update { it.copy(progress = null) }
                if (refresh) afterOperation()
            }
        }
    }

    /** The duplicate and junk lists are only pruned (a new scan would take long); everything else is read again. */
    private fun afterOperation() {
        if (isScanList(_state.value.location)) {
            _state.update { cur -> cur.copy(entries = stillThere(cur.location, cur.entries), selected = emptySet()) }
        } else {
            reload()
        }
    }

    private fun isScanList(loc: Location): Boolean = loc is Location.Dupes || loc is Location.Junk

    fun cancelOp() {
        opJob?.cancel()
        if (isScanList(_state.value.location) && loadJob?.isActive == true) {
            loadJob?.cancel() // a duplicate or junk scan that is still running
            _state.update { it.copy(loading = false, loaded = true, progress = null) }
        }
    }

    private fun conflictPolicy(): Conflict = when (Prefs.conflict(app)) {
        1 -> Conflict.REPLACE
        2 -> Conflict.SKIP
        else -> Conflict.KEEP_BOTH
    }

    /** How many clipboard items have a namesake in the open folder (pasting a file into its own folder is not one). */
    fun pasteClashes(): Int {
        val s = _state.value
        val dir = (s.location as? Location.Dir)?.let { File(it.path) } ?: return 0
        return s.clipboard.count { it.parentFile != dir && File(dir, it.name).exists() }
    }

    /** [choice] is the answer to the "already exists" question; without one the setting applies. */
    fun paste(choice: Conflict? = null) {
        if (refuseGranted()) return
        val s = _state.value
        val files = s.clipboard
        val move = s.cut
        if (files.isEmpty()) return
        val here = s.location
        if (here is Location.Arc) {
            pasteIntoArchive(here, files, move, choice ?: conflictPolicy())
            return
        }
        val dir = (s.location as? Location.Dir)?.let { File(it.path) } ?: return
        if (opJob?.isActive == true) {
            emit(R.string.busy) // and the clipboard stays, so the move can be pasted later
            return
        }
        if (move) _state.update { it.copy(clipboard = emptyList()) }
        val policy = choice ?: conflictPolicy()
        launchOp(
            labelRes = if (move) R.string.moving else R.string.copying,
            announce = true,
            total = { files.sumOf { FileOps.size(it) } }
        ) { ticker ->
            var incomplete: FileOps.IncompleteCopy? = null
            for (f in files) {
                ticker.label(f.name)
                try {
                    if (move) FileOps.move(f, dir, ticker, policy) else FileOps.copy(f, dir, ticker, policy)
                } catch (e: FileOps.IncompleteCopy) {
                    incomplete = e // the other items are still pasted; this is reported at the end
                }
            }
            incomplete?.let { throw it }
        }
    }

    /**
     * Copies or moves items into an archive. The archive is rewritten once for all of them (the archive editor), with progress
     * on the job screen; a move then removes the originals. An archive cannot hold two entries with one name, so a clash
     * replaces the old entry, or is skipped when the answer is Skip.
     */
    private fun pasteIntoArchive(loc: Location.Arc, files: List<File>, move: Boolean, policy: Conflict) {
        if (opJob?.isActive == true) {
            emit(R.string.busy)
            return
        }
        val archive = File(loc.archive)
        if (!ArchiveEdit.canAdd(archive)) {
            emit(R.string.archive_read_only)
            return
        }
        val inner = loc.inner.trim('/')
        val existing = Archives.list(archive, inner).map { it.name }.toSet()
        val chosen = if (policy == Conflict.SKIP) files.filter { it.name !in existing } else files
        if (move) _state.update { it.copy(clipboard = emptyList()) }
        if (chosen.isEmpty()) {
            emit(R.string.done)
            return
        }
        launchOp(
            labelRes = if (move) R.string.moving else R.string.copying,
            announce = true,
            total = { chosen.sumOf { FileOps.size(it) } }
        ) { ticker ->
            ArchiveEdit.add(archive, chosen, inner, ticker)
            if (move) {
                for (f in chosen) {
                    ticker.label(f.name)
                    if (!FileOps.delete(f, ticker)) throw java.io.IOException("Copied, but could not remove ${f.name}")
                }
            }
        }
    }

    /** Removes the selected entries of the archive (a folder takes everything inside it). */
    private fun deleteFromArchive(loc: Location.Arc) {
        val archive = File(loc.archive)
        val inners = _state.value.selected.map { Archives.innerOf(loc.archive, it) }
        if (inners.isEmpty()) return
        if (!ArchiveEdit.canRemove(archive)) {
            emit(R.string.archive_read_only)
            return
        }
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.deleting, false, { 0L }) { ticker ->
            ArchiveEdit.remove(archive, inners, ticker)
        }
    }

    /** Renames an entry inside its folder of the archive, through the archive file source (add the new name, remove the old). */
    private fun renameInArchive(loc: Location.Arc, path: String, newName: String) {
        val n = newName.trim()
        if (n.isEmpty() || n.contains('/') || n == "." || n == "..") {
            emit(R.string.name_invalid)
            return
        }
        val from = Archives.innerOf(loc.archive, path)
        val parent = from.substringBeforeLast('/', "")
        val to = if (parent.isEmpty()) n else "$parent/$n"
        if (to == from) return
        if (!ArchiveEdit.canRemove(File(loc.archive))) {
            emit(R.string.archive_read_only)
            return
        }
        launchOp(R.string.moving, true, { 0L }) { ticker ->
            val source = ArchiveFileSource(File(loc.archive), File(app.cacheDir, "archive-work"), ticker)
            try {
                source.rename("/$from", "/$to")
            } finally {
                source.close()
            }
        }
    }

    /** A new file (empty) or folder inside the archive's open folder. */
    private fun createInArchive(loc: Location.Arc, name: String, folder: Boolean) {
        val archive = File(loc.archive)
        if (!ArchiveEdit.canAdd(archive)) {
            emit(R.string.archive_read_only)
            return
        }
        val parent = loc.inner.trim('/')
        val target = if (parent.isEmpty()) name else "$parent/$name"
        launchOp(R.string.archive_creating, false, { 0L }) { ticker ->
            val source = ArchiveFileSource(archive, File(app.cacheDir, "archive-work"), ticker)
            try {
                if (source.stat("/$target") != null) throw java.io.IOException("$name already exists")
                if (folder) {
                    source.mkdir("/$target")
                } else {
                    source.write("/$target", java.io.ByteArrayInputStream(ByteArray(0)), 0L)
                }
            } finally {
                source.close()
            }
        }
    }

    /** Moves the chosen rows to the trash (when it is on) or deletes them for good. */
    fun deleteSelected() {
        if (_state.value.location is Location.Saf) {
            deleteGranted()
            return
        }
        val inArchive = _state.value.location
        if (inArchive is Location.Arc) {
            deleteFromArchive(inArchive)
            return
        }
        if (refuseGranted()) return
        val files = selectedFiles()
        if (files.isEmpty()) return
        val inTrash = _state.value.location is Location.Trash || files.any { TrashBin.isInTrash(it) }
        _state.update { it.copy(selected = emptySet()) }
        if (Prefs.useTrash(app) && !inTrash) {
            val volumes = Volumes.list(app)
            launchOp(R.string.trashing, false, { 0L }) { ticker ->
                val moved = ArrayList<Pair<File, File>>()
                for (f in files) {
                    ticker.label(f.name)
                    ticker.tick(0)
                    val item = TrashBin.moveToTrashAt(volumes, f)
                        ?: throw java.io.IOException("Could not move to trash: ${f.name}")
                    com.example.explorerpro.util.FileLabels.migrate(app, f.path, item.path)
                    moved.add(f to item)
                }
                if (moved.isNotEmpty()) offerUndo(R.string.undo_trashed) { undoTrash(moved) }
            }
        } else {
            launchOp(R.string.deleting, false, { 0L }) { ticker ->
                for (f in files) {
                    ticker.label(f.name)
                    val ok = if (inTrash) TrashBin.deleteForever(f, ticker) else FileOps.delete(f, ticker)
                    if (!ok) throw java.io.IOException("Could not delete ${f.name}")
                }
            }
        }
    }

    fun create(name: String, folder: Boolean) {
        val here = _state.value.location
        if (here is Location.Arc) {
            val n = name.trim()
            if (n.isEmpty() || n.contains('/') || n == "." || n == "..") {
                emit(R.string.name_invalid)
                return
            }
            createInArchive(here, n, folder)
            return
        }
        val dir = (_state.value.location as? Location.Dir)?.let { File(it.path) } ?: return
        val n = name.trim()
        if (n.isEmpty() || n.contains('/') || n == "." || n == "..") {
            emit(R.string.name_invalid)
            return
        }
        val target = File(dir, n)
        if (target.exists()) {
            emit(R.string.name_exists, n)
            return
        }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                if (folder) target.mkdirs() else runCatching { target.createNewFile() }.getOrDefault(false)
            }
            if (!ok) emit(R.string.create_failed, n)
            reload()
        }
    }

    fun rename(path: String, newName: String) {
        val inArchive = _state.value.location
        if (inArchive is Location.Arc) {
            renameInArchive(inArchive, path, newName)
            return
        }
        if (path.startsWith("saf|")) {
            renameGranted(path, newName)
            return
        }
        if (refuseGranted()) return
        val file = File(path)
        val n = newName.trim()
        if (n.isEmpty() || n.contains('/') || n == "." || n == "..") {
            emit(R.string.name_invalid)
            return
        }
        if (n == file.name) return
        val target = File(file.parentFile, n)
        if (target.exists() && !n.equals(file.name, ignoreCase = true)) {
            emit(R.string.name_exists, n)
            return
        }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { file.renameTo(target) }
            if (!ok) {
                emit(R.string.rename_failed)
            } else {
                com.example.explorerpro.util.FileLabels.migrate(app, file.path, target.path)
                offerUndo(R.string.undo_renamed) {
                    val back = !file.exists() && target.renameTo(file)
                    if (back) com.example.explorerpro.util.FileLabels.migrate(app, target.path, file.path)
                    back
                }
            }
            reload()
        }
    }

    /**
     * The name decides the format: .7z, .tar.gz / .tgz, .tar.bz2, .tar.xz, .tar.lz4, .tar, or ZIP (the default).
     * [password] makes a ZIP with every file encrypted (AES-256); the name then always ends up as a ZIP.
     */
    fun zipSelected(name: String, password: String? = null) {
        if (refuseGranted()) return
        val files = selectedFiles()
        val folder = files.firstOrNull()?.parentFile ?: return
        val clean = name.trim().ifEmpty { "archive" }
        val lower = clean.lowercase()
        val packing = if (password != null) null else Tar.packingFor(clean)
        val sevenZ = password == null && lower.endsWith(".7z")
        val plainZip = packing == null && !sevenZ
        val out = FileOps.uniqueTarget(folder, if (!plainZip || lower.endsWith(".zip")) clean else "$clean.zip")
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.compressing, true, { files.sumOf { FileOps.size(it) } }) { ticker ->
            try {
                when {
                    password != null -> EncryptedZip.create(files, out, password.toCharArray(), ticker)
                    packing != null -> Tar.create(files, out, packing, ticker)
                    sevenZ -> SevenZip.create(files, out, ticker)
                    else -> FileOps.zip(files, out, ticker)
                }
            } catch (e: Throwable) {
                out.delete() // no half-finished archive
                throw e
            }
        }
    }

    /** A ZIP in pieces (name.z01, name.z02 ... name.zip): one folder, or only files; [pieceBytes] each. */
    fun splitZipSelected(name: String, pieceBytes: Long) {
        if (refuseGranted()) return
        val files = selectedFiles()
        val folder = files.firstOrNull()?.parentFile ?: return
        if (files.size > 1 && files.any { it.isDirectory }) {
            emit(R.string.split_needs)
            return
        }
        val clean = name.trim().ifEmpty { "archive" }
        val out = FileOps.uniqueTarget(folder, if (clean.lowercase().endsWith(".zip")) clean else "$clean.zip")
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.compressing, true, { files.sumOf { FileOps.size(it) } }) { _ ->
            EncryptedZip.createSplit(files, out, pieceBytes)
        }
    }

    fun unzipSelected() {
        val zip = selectedEntries().singleOrNull()?.localFileOrNull ?: return
        val folder = zip.parentFile ?: return
        val dst = FileOps.uniqueTarget(folder, Archives.baseName(zip.name))
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.extracting, true, { 0L }) { ticker ->
            // A plain ZIP keeps its own fast path. Everything else (tar, 7z, RAR, a password-protected ZIP) goes
            // through Archives, which knows each format; 7z and RAR used to land in the ZIP code and unpack nothing.
            val plainZip = Archives.isZipLike(zip.name) && !EncryptedZip.needsZip4j(zip)
            if (plainZip) Archives.checkSpace(zip, emptyList(), dst)
            extractCleaning(dst) {
                if (plainZip) FileOps.unzip(zip, dst, ticker) else Archives.extract(zip, emptyList(), "", dst, ticker)
            }
        }
    }

    // ───────────────────────────── trash, archives, tools ─────────────────────────────

    fun restoreSelected() {
        val files = selectedFiles()
        if (files.isEmpty()) return
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.restoring, false, { 0L }) { ticker ->
            var failed = 0
            for (f in files) {
                ticker.label(f.name)
                ticker.tick(0)
                val back = TrashBin.restoreTo(f)
                if (back == null) failed++ else com.example.explorerpro.util.FileLabels.migrate(app, f.path, back.path)
            }
            if (failed > 0) throw java.io.IOException("Could not restore $failed item(s)")
        }
    }

    fun emptyTrash() {
        val volumes = Volumes.list(app)
        launchOp(R.string.deleting, false, { 0L }) { ticker -> TrashBin.empty(volumes, ticker) }
    }

    /** Unpacks the chosen rows (or everything) of the open archive into a new folder next to it. */
    fun extractFromArchive(all: Boolean) {
        val loc = _state.value.location as? Location.Arc ?: return
        val archive = File(loc.archive)
        val folder = archive.parentFile ?: return
        val inners: List<String> =
            if (all) emptyList() else selectedEntries().map { Archives.innerOf(loc.archive, it.path) }
        if (!all && inners.isEmpty()) return
        val dst = FileOps.uniqueTarget(folder, Archives.baseName(archive.name))
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.extracting, true, { 0L }, false) { ticker ->
            extractCleaning(dst) { Archives.extract(archive, inners, loc.inner, dst, ticker) }
        }
    }

    /** If the password is missing or wrong, the folder that was made for the files must not stay behind empty. */
    private inline fun extractCleaning(dst: File, block: () -> Unit) {
        try {
            block()
        } catch (e: ArchivePasswordRequired) {
            if (dst.isDirectory && dst.list()?.isEmpty() == true) dst.delete()
            throw e
        }
    }

    // ───────────────────────────── the open folder refreshes itself ─────────────────────────────

    private var observer: FileObserver? = null
    private var observedPath: String? = null
    @Volatile
    private var refreshJob: Job? = null

    /** Watches the open folder, so a new download, a deleted file or a file another app saved shows up by itself. */
    private fun watch(loc: Location) {
        val path = (loc as? Location.Dir)?.path
        if (path == observedPath) return
        observer?.stopWatching()
        observer = null
        observedPath = path
        if (path == null) return
        val mask = FileObserver.CREATE or FileObserver.DELETE or FileObserver.MOVED_FROM or FileObserver.MOVED_TO or
            FileObserver.CLOSE_WRITE or FileObserver.DELETE_SELF or FileObserver.MOVE_SELF
        @Suppress("DEPRECATION") // the File constructor needs Android 10; this one works on all versions
        val o = object : FileObserver(path, mask) {
            override fun onEvent(event: Int, name: String?) {
                scheduleAutoRefresh(path)
            }
        }
        o.startWatching()
        observer = o
    }

    /** Many events arrive together (a file being copied in): one refresh after things have calmed down. */
    private fun scheduleAutoRefresh(path: String) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            delay(700)
            val s = _state.value
            val here = (s.location as? Location.Dir)?.path == path
            if (here && s.query == null && !s.loading && opJob?.isActive != true) loadPlain(silent = true)
        }
    }

    override fun onCleared() {
        observer?.stopWatching()
        super.onCleared()
    }

    // ───────────────────────────── organize, shred, pictures ─────────────────────────────

    /** The folder names "Organize by type" uses. Fixed English names, so two runs never make two sets of folders. */
    private fun typeFolder(g: TypeGroup): String = when (g) {
        TypeGroup.IMAGES -> "Images"
        TypeGroup.VIDEOS -> "Videos"
        TypeGroup.AUDIO -> "Audio"
        TypeGroup.DOCUMENTS -> "Documents"
        TypeGroup.ARCHIVES -> "Archives"
        TypeGroup.APPS -> "Apps"
        TypeGroup.OTHER -> "Other"
    }

    /** Works out what "organize" would do with the open folder, and hands the plan to [onPlan] (on the main thread). */
    fun planOrganize(by: OrganizeBy, onPlan: (Organizer.Plan) -> Unit) {
        val dir = (_state.value.location as? Location.Dir)?.let { File(it.path) } ?: return
        val hidden = _state.value.hidden
        viewModelScope.launch {
            val plan = withContext(Dispatchers.IO) { Organizer.plan(dir, by, hidden, ::typeFolder) }
            onPlan(plan)
        }
    }

    fun organize(plan: Organizer.Plan) {
        val dir = (_state.value.location as? Location.Dir)?.let { File(it.path) } ?: return
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.organizing, true, { 0L }) { ticker -> Organizer.apply(dir, plan, ticker) }
    }

    /** Overwrites and then deletes the chosen files and folders for good (the trash is not used). */
    fun shredSelected() {
        val files = selectedFiles()
        if (files.isEmpty()) return
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.shredding, true, { files.sumOf { FileOps.size(it) } }) { ticker ->
            for (f in files) {
                ticker.label(f.name)
                if (!Shred.delete(f, ticker)) throw java.io.IOException("Could not shred ${f.name}")
            }
        }
    }

    /** Makes a resized / converted copy of each picture next to the original. */
    fun convertImages(files: List<File>, maxSide: Int, format: ImageTools.Format, quality: Int) {
        if (files.isEmpty()) return
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.converting_images, true, { files.size.toLong() }) { ticker ->
            for (f in files) {
                ticker.label(f.name)
                ticker.tick(0)
                val folder = f.parentFile ?: continue
                ImageTools.convert(f, FileOps.uniqueTarget(folder, ImageTools.outputName(f, maxSide, format)), maxSide, format, quality)
                ticker.tick(1)
            }
        }
    }

    /**
     * Encrypts the chosen files (a folder is packed into a .tar first) next to the originals, as "name.epro".
     * With [deleteOriginals] the originals are deleted for good: a copy in the trash would defeat the point.
     */
    fun encryptSelected(password: String, deleteOriginals: Boolean) {
        val files = selectedFiles()
        if (files.isEmpty() || password.isEmpty()) return
        val chars = password.toCharArray()
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.encrypting, true, { files.sumOf { FileOps.size(it) } }) { ticker ->
            try {
                for (f in files) {
                    ticker.label(f.name)
                    val folder = f.parentFile ?: continue
                    if (f.isDirectory) {
                        val tmp = File(app.cacheDir, "vault-" + System.nanoTime() + ".tar")
                        try {
                            Tar.create(listOf(f), tmp, false, ticker)
                            Vault.encrypt(tmp, FileOps.uniqueTarget(folder, f.name + ".tar." + Vault.EXT), chars, ticker)
                        } finally {
                            tmp.delete()
                        }
                    } else {
                        Vault.encrypt(f, FileOps.uniqueTarget(folder, f.name + "." + Vault.EXT), chars, ticker)
                    }
                    if (deleteOriginals && !FileOps.delete(f, ticker)) throw java.io.IOException("Could not delete ${f.name}")
                }
            } finally {
                chars.fill('\u0000')
            }
        }
    }

    /** Decrypts ".epro" files next to themselves. A wrong password or a damaged file gets its own message. */
    fun decryptFiles(files: List<File>, password: String) {
        if (files.isEmpty() || password.isEmpty()) return
        val chars = password.toCharArray()
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.decrypting, true, { files.sumOf { it.length() } }) { ticker ->
            try {
                for (f in files) {
                    ticker.label(f.name)
                    val folder = f.parentFile ?: continue
                    Vault.decrypt(f, FileOps.uniqueTarget(folder, Vault.plainName(f.name)), chars, ticker)
                }
            } catch (_: Vault.WrongPasswordException) {
                throw java.io.IOException(app.getString(R.string.vault_wrong_password))
            } catch (_: Vault.DamagedException) {
                throw java.io.IOException(app.getString(R.string.vault_damaged))
            } finally {
                chars.fill('\u0000')
            }
        }
    }

    fun openInNewTab(path: String) {
        openInNewTab(Location.Dir(path))
    }

    fun openInNewTab(loc: Location) {
        _state.update { s ->
            s.copy(
                tabs = s.tabs + loc,
                active = s.tabs.size,
                selected = emptySet(),
                query = null,
                entries = emptyList(),
                loaded = false
            )
        }
        persistTabs()
        loadPlain()
    }

    /** Measures every sub-folder of the open folder and shows the size in its row. */
    fun computeFolderSizes() {
        val s = _state.value
        if (s.location !is Location.Dir) return
        val dirs = s.entries.filter { it.dir && !it.virtual }.mapNotNull { it.localFileOrNull }
        if (dirs.isEmpty()) return
        launchOp(R.string.calculating_sizes, false, { 0L }, false) { ticker ->
            for (d in dirs) {
                ticker.label(d.name)
                val size = FileOps.size(d, ticker)
                _state.update { cur ->
                    val updated = cur.entries.map { if (it.path == d.path) it.copy(size = size) else it }
                    cur.copy(entries = if (cur.sortBy == SortBy.SIZE) sortEntries(updated, cur.sortBy, cur.desc, cur.foldersFirst) else updated)
                }
            }
        }
    }

    /** Selects every duplicate except the first (oldest) file of each group. */
    fun selectDuplicates() {
        val seen = HashSet<Int>()
        val pick = LinkedHashSet<String>()
        for (e in _state.value.entries) {
            if (e.group > 0 && !seen.add(e.group)) pick.add(e.path)
        }
        _state.update { it.copy(selected = pick) }
    }

    /** [plans] pairs each file with its new name. Names that are taken or invalid are skipped. */
    fun bulkRename(plans: List<Pair<File, String>>) {
        if (plans.isEmpty()) return
        _state.update { it.copy(selected = emptySet()) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                var done = 0
                var skipped = 0
                for ((file, newName) in plans) {
                    val target = File(file.parentFile, newName)
                    val invalid = newName.isEmpty() || newName.contains('/') || newName == file.name
                    if (invalid || target.exists() || !file.renameTo(target)) {
                        skipped++
                    } else {
                        done++
                        com.example.explorerpro.util.FileLabels.migrate(app, file.path, target.path)
                    }
                }
                Pair(done, skipped)
            }
            emit(R.string.bulk_done, result.first, result.second)
            reload()
        }
    }

    init {
        loadPlain()
        viewModelScope.launch(Dispatchers.IO) { com.example.explorerpro.util.FileLabels.purge(app) }
        viewModelScope.launch(Dispatchers.IO) {
            Archives.clearPreviews(app)
            try {
                TrashBin.purgeOld(Volumes.list(app))
            } catch (_: Exception) {
                // no storage access yet
            }
        }
    }
}
