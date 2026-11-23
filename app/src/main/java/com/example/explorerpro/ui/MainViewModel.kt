package com.example.explorerpro.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.Category
import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.Location
import com.example.explorerpro.fs.MediaQuery
import com.example.explorerpro.fs.SortBy
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.encode
import com.example.explorerpro.fs.sortEntries
import com.example.explorerpro.util.AllFiles
import com.example.explorerpro.util.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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

    data class State(
        val tabs: List<Location>,
        val active: Int,
        val entries: List<Entry> = emptyList(),
        val loaded: Boolean = false,
        val loading: Boolean = false,
        val selected: Set<String> = emptySet(),
        val query: String? = null,
        val clipboard: List<File> = emptyList(),
        val cut: Boolean = false,
        val progress: Progress? = null,
        val sortBy: SortBy = SortBy.NAME,
        val desc: Boolean = false,
        val grid: Boolean = false,
        val hidden: Boolean = false,
        val thumbs: Boolean = true,
        val confirmDelete: Boolean = true,
        val bookmarks: List<String> = emptyList(),
        val allFiles: Boolean = false
    ) {
        val location: Location get() = tabs[active]
    }

    private val _state = MutableStateFlow(initialState())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _events = Channel<Msg>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var opJob: Job? = null

    private fun initialState(): State {
        val home: Location = Location.Dir(Volumes.primaryRoot().path)
        val saved = Prefs.tabs(app).mapNotNull { Location.decode(it) }
            .filter { it !is Location.Dir || File(it.path).isDirectory }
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
            bookmarks = Prefs.bookmarks(app),
            allFiles = AllFiles.granted(app)
        )
    }

    private fun emit(res: Int, vararg args: Any) {
        _events.trySend(Msg(res, args.toList()))
    }

    private fun persistTabs() {
        val s = _state.value
        Prefs.setTabs(app, s.tabs.map { it.encode() })
        Prefs.setActiveTab(app, s.active)
    }

    // ───────────────────────────── loading ─────────────────────────────

    fun reload() {
        val q = _state.value.query
        if (!q.isNullOrBlank()) search(q) else loadPlain()
    }

    private fun loadPlain() {
        loadJob?.cancel()
        searchJob?.cancel()
        val s = _state.value
        val loc = s.location
        _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { loadEntries(loc, s) }
            if (result == null) {
                if (s.allFiles) emit(R.string.cannot_open)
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

    private fun loadEntries(loc: Location, s: State): List<Entry>? = when (loc) {
        is Location.Dir -> {
            val files = File(loc.path).listFiles()
            if (files == null) {
                null
            } else {
                val list = ArrayList<Entry>(files.size)
                for (f in files) {
                    if (!s.hidden && f.name.startsWith(".")) continue
                    list.add(Entry.of(f))
                }
                sortEntries(list, s.sortBy, s.desc)
            }
        }

        is Location.Cat -> {
            val list = MediaQuery.query(app, loc.category, s.hidden)
            when (loc.category) {
                Category.RECENT -> list // already newest first
                Category.LARGE -> list.sortedByDescending { it.size }
                else -> sortEntries(list, s.sortBy, s.desc)
            }
        }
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
            is Location.Cat -> {
                openLocation(Location.Dir(Volumes.primaryRoot().path))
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
        Prefs.setSortBy(app, by)
        _state.update { it.copy(sortBy = by) }
        reload()
    }

    fun toggleDesc() {
        val value = !_state.value.desc
        Prefs.setSortDesc(app, value)
        _state.update { it.copy(desc = value) }
        reload()
    }

    fun setGrid(value: Boolean) {
        Prefs.setGrid(app, value)
        _state.update { it.copy(grid = value) }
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
        _state.update {
            it.copy(
                grid = Prefs.grid(app),
                thumbs = Prefs.thumbs(app),
                confirmDelete = Prefs.confirmDelete(app),
                hidden = hidden,
                bookmarks = Prefs.bookmarks(app)
            )
        }
        if (hidden != before.hidden) reload()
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

    fun toggle(path: String) {
        _state.update { s -> s.copy(selected = if (path in s.selected) s.selected - path else s.selected + path) }
    }

    fun startSelection(path: String) {
        _state.update { it.copy(selected = it.selected + path) }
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

    fun toClipboard(move: Boolean) {
        val files = selectedEntries().map { it.file }
        _state.update { it.copy(clipboard = files, cut = move, selected = emptySet()) }
    }

    fun clearClipboard() {
        _state.update { it.copy(clipboard = emptyList()) }
    }

    // ───────────────────────────── search (this folder and everything below it) ─────────────────────────────

    fun startSearch() {
        _state.update { it.copy(query = "") }
    }

    fun endSearch() {
        searchJob?.cancel()
        _state.update { it.copy(query = null) }
        loadPlain()
    }

    fun search(q: String) {
        searchJob?.cancel()
        loadJob?.cancel()
        _state.update { it.copy(query = q, selected = emptySet()) }
        if (q.isBlank()) {
            loadPlain()
            return
        }
        searchJob = viewModelScope.launch {
            delay(300) // wait until the user stops typing
            val s = _state.value
            val loc = s.location
            _state.update { it.copy(loading = true) }
            val found = withContext(Dispatchers.IO) { runSearch(loc, q.trim(), s) }
            _state.update { cur -> if (cur.query != q) cur else cur.copy(entries = found, loaded = true, loading = false) }
        }
    }

    private fun CoroutineScope.runSearch(loc: Location, q: String, s: State): List<Entry> {
        val out = ArrayList<Entry>()
        when (loc) {
            is Location.Dir -> {
                val root = File(loc.path)
                val walk = root.walkTopDown().onEnter {
                    !FileOps.isSymlink(it) && (s.hidden || it == root || !it.name.startsWith("."))
                }
                for (f in walk) {
                    ensureActive()
                    if (f == root) continue
                    if (!s.hidden && f.name.startsWith(".")) continue
                    if (f.name.contains(q, ignoreCase = true)) {
                        out.add(Entry.of(f))
                        if (out.size >= 1000) break
                    }
                }
            }

            is Location.Cat -> {
                for (e in MediaQuery.query(app, loc.category, s.hidden)) {
                    ensureActive()
                    if (e.name.contains(q, ignoreCase = true)) out.add(e)
                }
            }
        }
        return sortEntries(out, s.sortBy, s.desc)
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

    private fun launchOp(labelRes: Int, announce: Boolean, total: () -> Long, work: (FileOps.Ticker) -> Unit) {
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
            } catch (e: Exception) {
                emit(R.string.error_fmt, e.message ?: e.javaClass.simpleName)
            } finally {
                _state.update { it.copy(progress = null) }
                reload()
            }
        }
    }

    fun cancelOp() {
        opJob?.cancel()
    }

    fun paste() {
        val s = _state.value
        val dir = (s.location as? Location.Dir)?.let { File(it.path) } ?: return
        val files = s.clipboard
        val move = s.cut
        if (files.isEmpty()) return
        if (move) _state.update { it.copy(clipboard = emptyList()) }
        launchOp(
            labelRes = if (move) R.string.moving else R.string.copying,
            announce = true,
            total = { files.sumOf { FileOps.size(it) } }
        ) { ticker ->
            for (f in files) {
                ticker.label(f.name)
                if (move) FileOps.move(f, dir, ticker) else FileOps.copy(f, dir, ticker)
            }
        }
    }

    fun deleteSelected() {
        val files = selectedEntries().map { it.file }
        if (files.isEmpty()) return
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.deleting, false, { 0L }) { ticker ->
            for (f in files) {
                ticker.label(f.name)
                if (!FileOps.delete(f, ticker)) throw java.io.IOException("Could not delete ${f.name}")
            }
        }
    }

    fun create(name: String, folder: Boolean) {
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
            if (!ok) emit(R.string.rename_failed)
            reload()
        }
    }

    fun zipSelected(name: String) {
        val files = selectedEntries().map { it.file }
        val folder = files.firstOrNull()?.parentFile ?: return
        val clean = name.trim().ifEmpty { "archive" }
        val out = FileOps.uniqueTarget(folder, if (clean.endsWith(".zip", ignoreCase = true)) clean else "$clean.zip")
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.compressing, true, { files.sumOf { FileOps.size(it) } }) { ticker ->
            try {
                FileOps.zip(files, out, ticker)
            } catch (e: Throwable) {
                out.delete() // no half-finished archive
                throw e
            }
        }
    }

    fun unzipSelected() {
        val zip = selectedEntries().singleOrNull()?.file ?: return
        val folder = zip.parentFile ?: return
        val dst = FileOps.uniqueTarget(folder, zip.nameWithoutExtension)
        _state.update { it.copy(selected = emptySet()) }
        launchOp(R.string.extracting, true, { 0L }) { ticker -> FileOps.unzip(zip, dst, ticker) }
    }

    init {
        loadPlain()
    }
}
