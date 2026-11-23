package com.example.explorerpro.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.GravityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityMainBinding
import com.example.explorerpro.fs.Category
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.Location
import com.example.explorerpro.fs.SortBy
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.encode
import com.example.explorerpro.fs.isUnder
import com.example.explorerpro.util.AllFiles
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var vm: MainViewModel
    private lateinit var adapter: FileAdapter

    private var last: MainViewModel.State? = null
    private var menuMode = 0 // 0 = not built yet, 1 = normal menu, 2 = selection menu
    private var lastTabsKey = ""
    private var lastPathKey = ""
    private var gridApplied: Boolean? = null
    private var ignoreSearchText = false

    // Android 10 and older: the normal storage permission dialog.
    private val legacyPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { checkAccess() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.content.applySystemBarPadding()
        binding.drawerPanel.applySystemBarPadding()

        vm = ViewModelProvider(this)[MainViewModel::class.java]
        adapter = FileAdapter(
            onClick = { onEntryClick(it) },
            onLong = { vm.startSelection(it.path) }
        )
        binding.rvFiles.layoutManager = LinearLayoutManager(this)
        binding.rvFiles.adapter = adapter
        binding.rvFiles.itemAnimator = null // rows only change their check mark or thumbnail: no flicker wanted

        setupToolbar()
        setupSearch()
        setupButtons()
        setupDrawer()
        setupBackHandling()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.state.collect { render(it) } }
                launch { vm.events.collect { showMessage(it) } }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.syncPrefs() // the settings screen may have changed something
        checkAccess()
        renderDrawer()
    }

    // ───────────────────────────── setup ─────────────────────────────

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener {
            if (vm.state.value.selected.isNotEmpty()) {
                vm.clearSelection()
            } else {
                renderDrawer()
                binding.drawer.openDrawer(GravityCompat.START)
            }
        }
        binding.toolbar.setOnMenuItemClickListener { onMenuItem(it) }
    }

    private fun setupSearch() {
        binding.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            }

            override fun afterTextChanged(s: Editable?) {
                if (!ignoreSearchText) vm.search(s?.toString() ?: "")
            }
        })
        binding.etSearch.setOnEditorActionListener { view, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                hideKeyboard(view)
                true
            } else {
                false
            }
        }
        binding.btnSearchClose.setOnClickListener { vm.endSearch() }
    }

    private fun setupButtons() {
        binding.btnBannerAction.setOnClickListener { requestAccess() }
        binding.fabNew.setOnClickListener { showNewDialog() }
        binding.btnNewTab.setOnClickListener { vm.newTab() }
        binding.btnOpCancel.setOnClickListener { vm.cancelOp() }
        binding.btnPaste.setOnClickListener { vm.paste() }
        binding.btnPasteCancel.setOnClickListener { vm.clearClipboard() }
    }

    private fun setupDrawer() {
        binding.navRecent.setOnClickListener { openCategory(Category.RECENT) }
        binding.navImages.setOnClickListener { openCategory(Category.IMAGES) }
        binding.navVideos.setOnClickListener { openCategory(Category.VIDEOS) }
        binding.navAudio.setOnClickListener { openCategory(Category.AUDIO) }
        binding.navDocs.setOnClickListener { openCategory(Category.DOCS) }
        binding.navArchives.setOnClickListener { openCategory(Category.ARCHIVES) }
        binding.navApks.setOnClickListener { openCategory(Category.APKS) }
        binding.navLarge.setOnClickListener { openCategory(Category.LARGE) }
        binding.navDownloads.setOnClickListener { openFolder(File(Volumes.primaryRoot(), "Download").path) }
        binding.navRoot.setOnClickListener { openFolder("/") }
        binding.navSettings.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val s = vm.state.value
                if (binding.drawer.isDrawerOpen(GravityCompat.START)) {
                    binding.drawer.closeDrawer(GravityCompat.START)
                } else if (s.selected.isNotEmpty()) {
                    vm.clearSelection()
                } else if (s.query != null) {
                    vm.endSearch()
                } else if (!vm.goUp()) {
                    finish()
                }
            }
        })
    }

    // ───────────────────────────── drawing the state ─────────────────────────────

    private fun render(s: MainViewModel.State) {
        val prev = last
        last = s

        val selecting = s.selected.isNotEmpty()
        val searching = s.query != null
        val inFolder = s.location is Location.Dir

        renderToolbar(s, selecting)
        renderSearchBar(s, prev, searching)
        renderTabs(s)
        renderPath(s)

        // list or grid
        if (gridApplied != s.grid) {
            gridApplied = s.grid
            adapter.grid = s.grid
            binding.rvFiles.layoutManager = if (s.grid) GridLayoutManager(this, gridSpan()) else LinearLayoutManager(this)
            binding.rvFiles.adapter = adapter // rows are created again for the other layout
        }
        val showPath = searching || s.location is Location.Cat
        if (adapter.thumbs != s.thumbs || adapter.showPath != showPath) {
            adapter.thumbs = s.thumbs
            adapter.showPath = showPath
            adapter.notifyDataSetChanged()
        }
        if (prev?.selected != s.selected) adapter.setSelection(s.selected)
        if (prev?.entries !== s.entries) {
            val newPlace = prev == null || prev.location != s.location || prev.active != s.active
            adapter.submitList(s.entries) {
                if (newPlace) binding.rvFiles.scrollToPosition(0)
            }
        }

        // empty state, loading, banner
        val empty = s.loaded && s.entries.isEmpty() && s.allFiles
        binding.tvEmpty.showIf(empty)
        if (empty) {
            binding.tvEmpty.setText(
                when {
                    !s.query.isNullOrBlank() -> R.string.empty_search
                    s.location is Location.Cat -> R.string.empty_category
                    else -> R.string.empty_folder
                }
            )
        }
        binding.loading.showIf(s.loading)
        binding.bannerAccess.showIf(!s.allFiles)
        binding.fabNew.showIf(inFolder && !selecting && !searching)

        // running operation / paste bar
        val progress = s.progress
        binding.opCard.showIf(progress != null)
        if (progress != null) {
            val label = getString(progress.labelRes)
            binding.tvOp.text = if (progress.name.isEmpty()) label else label + " " + progress.name
            val bar = binding.opBar
            if (progress.fraction < 0f) {
                if (!bar.isIndeterminate) bar.isIndeterminate = true
            } else {
                if (bar.isIndeterminate) bar.isIndeterminate = false
                bar.setProgressCompat((progress.fraction * 100f).toInt(), false)
            }
        }
        val hasClipboard = s.clipboard.isNotEmpty()
        binding.pasteCard.showIf(hasClipboard && progress == null)
        if (hasClipboard) {
            binding.tvPaste.text = getString(if (s.cut) R.string.paste_move else R.string.paste_copy, s.clipboard.size)
        }
        binding.btnPaste.isEnabled = inFolder

        if (prev?.bookmarks != s.bookmarks) renderDrawer()
    }

    private fun renderToolbar(s: MainViewModel.State, selecting: Boolean) {
        val mode = if (selecting) 2 else 1
        if (mode != menuMode) {
            menuMode = mode
            binding.toolbar.menu.clear()
            binding.toolbar.inflateMenu(if (selecting) R.menu.menu_selection else R.menu.menu_main)
            binding.toolbar.setNavigationIcon(if (selecting) R.drawable.ic_close else R.drawable.ic_menu)
            binding.toolbar.setNavigationContentDescription(if (selecting) R.string.close else R.string.nav_open)
        }
        val menu = binding.toolbar.menu
        if (selecting) {
            binding.toolbar.title = getString(R.string.selected_count, s.selected.size)
            val chosen = vm.selectedEntries()
            val one = if (chosen.size == 1) chosen[0] else null
            menu.findItem(R.id.actRename).isVisible = one != null
            menu.findItem(R.id.actExtract).isVisible =
                one != null && one.kind == Kind.ARCHIVE && FileKinds.ext(one.name) == "zip"
            menu.findItem(R.id.actOpenWith).isVisible = one != null && !one.dir
            val bookmarkItem = menu.findItem(R.id.actBookmarkSel)
            bookmarkItem.isVisible = one != null && one.dir
            if (one != null) {
                bookmarkItem.setTitle(if (one.path in s.bookmarks) R.string.bookmark_remove else R.string.bookmark_add)
            }
        } else {
            val inFolder = s.location is Location.Dir
            binding.toolbar.title = tabTitle(s.location)
            val viewItem = menu.findItem(R.id.actView)
            viewItem.setIcon(if (s.grid) R.drawable.ic_list else R.drawable.ic_grid)
            viewItem.setTitle(if (s.grid) R.string.view_list else R.string.view_grid)
            val sortItem = when (s.sortBy) {
                SortBy.NAME -> R.id.sortName
                SortBy.SIZE -> R.id.sortSize
                SortBy.DATE -> R.id.sortDate
                SortBy.TYPE -> R.id.sortType
            }
            menu.findItem(sortItem).isChecked = true
            menu.findItem(R.id.sortDesc).isChecked = s.desc
            menu.findItem(R.id.actHidden).isChecked = s.hidden
            menu.findItem(R.id.actNewFolder).isVisible = inFolder
            menu.findItem(R.id.actNewFile).isVisible = inFolder
            val bookmarkItem = menu.findItem(R.id.actBookmark)
            bookmarkItem.isVisible = inFolder
            val here = s.location
            if (here is Location.Dir) {
                bookmarkItem.setTitle(if (here.path in s.bookmarks) R.string.bookmark_remove else R.string.bookmark_add)
            }
            menu.findItem(R.id.actCloseTab).isVisible = s.tabs.size > 1
        }
    }

    private fun renderSearchBar(s: MainViewModel.State, prev: MainViewModel.State?, searching: Boolean) {
        binding.searchBar.showIf(searching)
        val text = s.query ?: ""
        if (binding.etSearch.text.toString() != text) {
            ignoreSearchText = true
            binding.etSearch.setText(text)
            binding.etSearch.setSelection(text.length)
            ignoreSearchText = false
        }
        val wasSearching = prev?.query != null
        if (searching && !wasSearching) {
            binding.etSearch.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                .showSoftInput(binding.etSearch, InputMethodManager.SHOW_IMPLICIT)
        } else if (!searching && wasSearching) {
            hideKeyboard(binding.etSearch)
        }
    }

    private fun renderTabs(s: MainViewModel.State) {
        val key = s.tabs.joinToString("|") { it.encode() } + "#" + s.active
        if (key == lastTabsKey) return
        lastTabsKey = key
        binding.tabStrip.removeAllViews()
        s.tabs.forEachIndexed { index, loc ->
            val tab = layoutInflater.inflate(R.layout.item_tab, binding.tabStrip, false)
            tab.findViewById<TextView>(R.id.tvTabTitle).text = tabTitle(loc)
            tab.isActivated = index == s.active
            val close = tab.findViewById<ImageView>(R.id.ivTabClose)
            close.showIf(s.tabs.size > 1)
            close.setOnClickListener { vm.closeTab(index) }
            tab.setOnClickListener { vm.selectTab(index) }
            binding.tabStrip.addView(tab)
        }
        binding.tabScroll.post {
            val active = binding.tabStrip.getChildAt(s.active)
            if (active != null) binding.tabScroll.smoothScrollTo(active.left - 24, 0)
        }
    }

    private fun renderPath(s: MainViewModel.State) {
        val key = s.location.encode()
        if (key == lastPathKey) return
        lastPathKey = key
        val box = binding.pathContainer
        box.removeAllViews()

        fun addCrumb(label: String, target: Location?) {
            val view = layoutInflater.inflate(R.layout.item_crumb, box, false) as TextView
            view.text = label
            if (target != null) {
                view.setOnClickListener { vm.openLocation(target) }
            } else {
                view.isClickable = false
            }
            box.addView(view)
        }

        when (val loc = s.location) {
            is Location.Cat -> addCrumb(catLabel(loc.category), null)
            is Location.Dir -> {
                val volumes = Volumes.list(this)
                val file = File(loc.path)
                val base = volumes.filter { file.isUnder(it.root) }.maxByOrNull { it.root.path.length }
                val chain = ArrayList<File>()
                var cur: File? = file
                while (cur != null) {
                    chain.add(cur)
                    if (base != null && cur.path == base.root.path) break
                    cur = cur.parentFile
                }
                chain.reverse()
                chain.forEachIndexed { index, f ->
                    if (index > 0) box.addView(layoutInflater.inflate(R.layout.item_crumb_sep, box, false))
                    val label = if (base != null && f.path == base.root.path) base.label else f.name.ifEmpty { "/" }
                    addCrumb(label, Location.Dir(f.path))
                }
            }
        }
        binding.pathScroll.post { binding.pathScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    /** Storage volumes (with free space) and bookmarks in the navigation drawer. */
    private fun renderDrawer() {
        val s = vm.state.value
        val volumeBox = binding.volumeContainer
        volumeBox.removeAllViews()
        for (v in Volumes.list(this)) {
            val row = layoutInflater.inflate(R.layout.item_drawer_volume, volumeBox, false)
            row.findViewById<ImageView>(R.id.ivVolIcon)
                .setImageResource(if (v.removable) R.drawable.ic_storage else R.drawable.ic_phone)
            row.findViewById<TextView>(R.id.tvVolName).text = v.label
            val total = v.total
            val free = v.free
            row.findViewById<TextView>(R.id.tvVolInfo).text =
                getString(R.string.storage_free, Formatters.size(free), Formatters.size(total))
            val used = if (total > 0) ((total - free) * 1000L / total).toInt() else 0
            row.findViewById<LinearProgressIndicator>(R.id.volBar).setProgressCompat(used, false)
            row.setOnClickListener { openFolder(v.root.path) }
            volumeBox.addView(row)
        }

        val bookmarkBox = binding.bookmarkContainer
        bookmarkBox.removeAllViews()
        binding.tvBookmarksTitle.showIf(s.bookmarks.isNotEmpty())
        for (path in s.bookmarks) {
            val row = layoutInflater.inflate(R.layout.item_drawer_row, bookmarkBox, false) as TextView
            row.text = File(path).name.ifEmpty { path }
            row.setOnClickListener { openFolder(path) }
            row.setOnLongClickListener {
                vm.toggleBookmark(path) // long press removes it
                true
            }
            bookmarkBox.addView(row)
        }
    }

    // ───────────────────────────── actions ─────────────────────────────

    private fun onEntryClick(e: com.example.explorerpro.fs.Entry) {
        when {
            vm.state.value.selected.isNotEmpty() -> vm.toggle(e.path)
            e.dir -> vm.openLocation(Location.Dir(e.path))
            else -> FileOpener.open(this, e.file)
        }
    }

    private fun openFolder(path: String) {
        binding.drawer.closeDrawer(GravityCompat.START)
        vm.openLocation(Location.Dir(path))
    }

    private fun openCategory(category: Category) {
        binding.drawer.closeDrawer(GravityCompat.START)
        vm.openLocation(Location.Cat(category))
    }

    private fun onMenuItem(item: MenuItem): Boolean {
        val s = vm.state.value
        when (item.itemId) {
            // normal toolbar
            R.id.actSearch -> vm.startSearch()
            R.id.actView -> vm.setGrid(!s.grid)
            R.id.sortName -> vm.setSort(SortBy.NAME)
            R.id.sortSize -> vm.setSort(SortBy.SIZE)
            R.id.sortDate -> vm.setSort(SortBy.DATE)
            R.id.sortType -> vm.setSort(SortBy.TYPE)
            R.id.sortDesc -> vm.toggleDesc()
            R.id.actHidden -> vm.setHidden(!s.hidden)
            R.id.actBookmark -> (s.location as? Location.Dir)?.let { vm.toggleBookmark(it.path) }
            R.id.actNewFolder -> Dialogs.input(this, R.string.new_folder_title, "") { vm.create(it, true) }
            R.id.actNewFile -> Dialogs.input(this, R.string.new_file_title, "") { vm.create(it, false) }
            R.id.actCloseTab -> vm.closeTab(s.active)
            R.id.actRefresh -> vm.reload()
            R.id.actSettings -> startActivity(Intent(this, SettingsActivity::class.java))

            // selection toolbar
            R.id.actCopy -> vm.toClipboard(false)
            R.id.actCut -> vm.toClipboard(true)
            R.id.actDelete -> confirmDelete()
            R.id.actShare -> FileOpener.share(this, vm.selectedEntries().map { it.file })
            R.id.actSelectAll -> vm.selectAll()
            R.id.actInvert -> vm.invertSelection()
            R.id.actRename -> vm.selectedEntries().singleOrNull()?.let { e ->
                Dialogs.input(this, R.string.rename_title, e.name) { vm.rename(e.path, it) }
            }
            R.id.actCompress -> {
                val chosen = vm.selectedEntries()
                val base = if (chosen.size == 1) chosen[0].file.nameWithoutExtension else "archive"
                Dialogs.input(this, R.string.zip_title, "$base.zip") { vm.zipSelected(it) }
            }
            R.id.actExtract -> vm.unzipSelected()
            R.id.actOpenWith -> vm.selectedEntries().singleOrNull()?.let { FileOpener.view(this, it.file, true) }
            R.id.actBookmarkSel -> vm.selectedEntries().singleOrNull()?.let { vm.toggleBookmark(it.path) }
            R.id.actProps -> Dialogs.properties(this, vm.selectedEntries().map { it.file })
            else -> return false
        }
        return true
    }

    private fun showNewDialog() {
        MaterialAlertDialogBuilder(this)
            .setItems(arrayOf(getString(R.string.new_folder), getString(R.string.new_file))) { _, which ->
                if (which == 0) {
                    Dialogs.input(this, R.string.new_folder_title, "") { vm.create(it, true) }
                } else {
                    Dialogs.input(this, R.string.new_file_title, "") { vm.create(it, false) }
                }
            }
            .show()
    }

    private fun confirmDelete() {
        val s = vm.state.value
        if (!s.confirmDelete) {
            vm.deleteSelected()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.delete_title, s.selected.size))
            .setMessage(R.string.delete_message)
            .setPositiveButton(R.string.delete) { _, _ -> vm.deleteSelected() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            AllFiles.openSettings(this)
        } else {
            legacyPermission.launch(AllFiles.legacyPermissions())
        }
    }

    private fun checkAccess() {
        vm.setAllFiles(AllFiles.granted(this))
    }

    private fun showMessage(m: MainViewModel.Msg) {
        Toast.makeText(this, getString(m.res, *m.args.toTypedArray()), Toast.LENGTH_SHORT).show()
    }

    // ───────────────────────────── small helpers ─────────────────────────────

    private fun catLabel(c: Category): String = getString(
        when (c) {
            Category.RECENT -> R.string.cat_recent
            Category.IMAGES -> R.string.cat_images
            Category.VIDEOS -> R.string.cat_videos
            Category.AUDIO -> R.string.cat_audio
            Category.DOCS -> R.string.cat_docs
            Category.ARCHIVES -> R.string.cat_archives
            Category.APKS -> R.string.cat_apks
            Category.LARGE -> R.string.cat_large
        }
    )

    private fun tabTitle(loc: Location): String = when (loc) {
        is Location.Cat -> catLabel(loc.category)
        is Location.Dir -> {
            val volume = Volumes.list(this).firstOrNull { it.root.path == loc.path }
            volume?.label ?: File(loc.path).name.ifEmpty { "/" }
        }
    }

    private fun gridSpan(): Int {
        val dm = resources.displayMetrics
        return maxOf(3, (dm.widthPixels / dm.density / 112f).toInt())
    }

    private fun hideKeyboard(view: View) {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken, 0)
    }
}
