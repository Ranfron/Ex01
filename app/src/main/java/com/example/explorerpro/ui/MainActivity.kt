// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.MenuItem
import android.view.View
import android.view.ScaleGestureDetector
import android.view.MotionEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.view.GravityCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.SimpleItemAnimator
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityMainBinding
import com.example.explorerpro.fs.ArchivePasswordRequired
import com.example.explorerpro.fs.ArchivePasswords
import com.example.explorerpro.fs.Archives
import com.example.explorerpro.fs.Category
import com.example.explorerpro.fs.Conflict
import com.example.explorerpro.fs.Entry
import com.example.explorerpro.fs.FileKinds
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.Kind
import com.example.explorerpro.fs.Location
import com.example.explorerpro.fs.SortBy
import com.example.explorerpro.fs.TrashBin
import com.example.explorerpro.fs.OrganizeBy
import com.example.explorerpro.fs.Organizer
import com.example.explorerpro.fs.Vault
import com.example.explorerpro.media.MusicService
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.encode
import com.example.explorerpro.fs.isUnder
import com.example.explorerpro.util.AllFiles
import com.example.explorerpro.util.AppLock
import com.example.explorerpro.util.FileLabels
import com.example.explorerpro.util.Prefs
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {
    private var storageHome: StorageHomePanel? = null

    private lateinit var binding: ActivityMainBinding
    private lateinit var vm: MainViewModel
    private lateinit var adapter: FileAdapter

    private var last: MainViewModel.State? = null
    private var menuMode = 0 // 0 = not built yet, 1 = normal menu, 2 = selection menu
    private var lastTabsKey = ""
    private var lastPathKey = ""
    private var gridApplied: Boolean? = null
    private var resortPending = false // the sort order changed: the next list starts at the top
    private val scrollerRows = 30 // a list longer than this many rows gets the scroll line
    private var ignoreSearchText = false
    private var pendingTool: String? = null

    // Android 10 and older: the normal storage permission dialog.
    private val legacyPermission =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { checkAccess() }

    // App lock: the phone's own screen lock (PIN / pattern / fingerprint) has to be passed first.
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

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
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
        setupGridPinch()
        setupFastScroll()
        binding.rvFiles.adapter = adapter
        binding.rvFiles.edgeEffectFactory = BounceEdges()
        binding.rvFiles.addItemDecoration(RowDivider(resources.displayMetrics.density))
        binding.rvFiles.setHasFixedSize(true)
        binding.rvFiles.setItemViewCacheSize(16)
        (binding.rvFiles.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false // selecting must not flash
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
                launch { vm.passwordRequests.collect { askArchivePassword(it) } }
                launch {
                    vm.undoOffer.collect { offer ->
                        if (offer != null && !offer.shown) {
                            offer.shown = true
                            com.google.android.material.snackbar.Snackbar
                                .make(binding.root, offer.message, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                                .setAction(R.string.undo_action) { vm.undo() }
                                .show()
                        }
                    }
                }
            }
        }
        if (savedInstanceState == null) handleIntent(intent)
        val fresh = savedInstanceState == null && intent.action == Intent.ACTION_MAIN && intent.extras == null
        showPage(savedInstanceState?.getInt("page", 2) ?: if (fresh && com.example.explorerpro.util.AllFiles.granted(this)) 1 else 2)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Long-press the app icon: Downloads, Recent files, Images. */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        // The storage analyzer sends the folder that should open.
        intent.getStringExtra(EXTRA_OPEN_PATH)?.let { path ->
            intent.removeExtra(EXTRA_OPEN_PATH)
            if (File(path).isDirectory) vm.openLocation(Location.Dir(path))
        }
        // The Folder access screen asks for one of its granted folders to be browsed.
        intent.getStringExtra(EXTRA_OPEN_GRANT)?.let { treeUri ->
            intent.removeExtra(EXTRA_OPEN_GRANT)
            vm.openGrant(treeUri)
        }
        // Another app asked to open a folder or an archive (see ExternalActivity).
        intent.getStringExtra(EXTRA_OPEN_IN_TAB)?.let { path ->
            intent.removeExtra(EXTRA_OPEN_IN_TAB)
            val file = File(path)
            if (file.isDirectory) vm.openInNewTab(path)
            else if (file.isFile && Archives.canBrowse(file.name)) vm.openInNewTab(Location.Arc(path, ""))
        }
        val key = intent.getStringExtra("open") ?: return
        intent.removeExtra("open")
        when (key) {
            "downloads" -> vm.openLocation(Location.Dir(File(Volumes.primaryRoot(), "Download").path))
            "recent" -> vm.openLocation(Location.Cat(Category.RECENT))
            "images" -> vm.openLocation(Location.Cat(Category.IMAGES))
            "storage", "terminal", "transfers" -> pendingTool = key
        }
    }

    override fun onStart() {
        super.onStart()
        if (AppLock.needed(this)) askUnlock()
    }

    private fun askUnlock() {
        val intent = AppLock.intent(this) ?: return // the phone has no screen lock: nothing to ask
        AppLock.asking = true
        binding.root.visibility = View.INVISIBLE
        unlockLauncher.launch(intent)
    }

    override fun onResume() {
        super.onResume()
        vm.syncPrefs() // the settings screen may have changed something
        adapter.labels = FileLabels.all(this) // another screen may have given or removed a colour
        checkAccess()
        renderDrawer()
        runPendingTool()
    }

    /** A shortcut or the Quick Settings tile asked for a screen: it opens once the app lock has been passed. */
    private fun runPendingTool() {
        val tool = pendingTool ?: return
        if (AppLock.needed(this)) return
        pendingTool = null
        when (tool) {
            "storage" -> startActivity(Intent(this, StorageActivity::class.java))
            "terminal" -> TerminalActivity.start(this)
            "transfers" -> startActivity(Intent(this, TransfersActivity::class.java))
        }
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
        binding.btnSearchFilter.setOnClickListener {
            SearchFilterDialog.show(this, vm.state.value.filter) { vm.setFilter(it) }
        }
    }

    private fun setupButtons() {
        binding.btnBannerAction.setOnClickListener { requestAccess() }
        binding.fabNew.setOnClickListener { showNewDialog() }
        binding.btnNewTab.setOnClickListener { vm.newTab() }
        binding.btnOpCancel.setOnClickListener { vm.cancelOp() }
        binding.btnPaste.setOnClickListener { requestPaste() }
        binding.btnPasteCancel.setOnClickListener { vm.clearClipboard() }
    }

    /** Asks what to do about existing names before anything is written; without any, pastes straight away. */
    private fun requestPaste() {
        val clashes = vm.pasteClashes()
        if (clashes == 0) {
            vm.paste()
            return
        }
        val policies = arrayOf(Conflict.KEEP_BOTH, Conflict.REPLACE, Conflict.SKIP)
        val labels = arrayOf(
            getString(R.string.conflict_keep),
            getString(R.string.conflict_replace),
            getString(R.string.conflict_skip)
        )
        var picked = Prefs.conflict(this).coerceIn(0, 2) // the setting is the suggested answer
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.paste_conflict_title, clashes))
            .setSingleChoiceItems(labels, picked) { _, which -> picked = which }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.ok) { _, _ -> vm.paste(policies[picked]) }
            .show()
    }

    private fun setupDrawer() {
        storageHome = StorageHomePanel(this, binding.drawerPanel) { category -> openCategory(category) }
        NowPlayingBar.attach(this, binding.content)
        CrashReporter.offerReport(this)
        binding.drawer.addDrawerListener(object : androidx.drawerlayout.widget.DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(drawerView: View) {
                storageHome?.refresh(force = false)
            }
        })
        binding.navVault.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            openVault()
        }
        binding.navMore.setOnClickListener {
            val open = binding.moreTools.visibility != View.VISIBLE
            binding.moreTools.showIf(open)
            binding.navMore.setText(if (open) R.string.less_tools else R.string.more_tools)
        }
        home = HomePages(this, binding.pageHost,
            { c -> go { openCategory(c) } },
            { path -> go { openFolder(path) } },
            { e -> onEntryClick(e) },
            { id ->
                when (id) {
                    0 -> { renderDrawer(); binding.drawer.openDrawer(GravityCompat.START) }
                    R.id.navSimilar, R.id.navStorage, R.id.navApps -> findViewById<View>(id).performClick()
                    else -> go { findViewById<View>(id).performClick() }
                }
            })
        val px = resources.displayMetrics.density
        val nav = binding.topNav
        val stage = binding.pageHost.parent as android.view.ViewGroup
        (nav.parent as android.view.ViewGroup).removeView(nav)
        for (i in 0 until nav.childCount) {
            // Fits narrow phones too, and never drops under a 48dp touch target.
            val cell = minOf((66 * px).toInt(), (resources.displayMetrics.widthPixels - (40 * px).toInt()) / 5)
            nav.getChildAt(i).layoutParams = android.widget.LinearLayout.LayoutParams(cell, (60 * px).toInt())
        }
        val surface = com.google.android.material.color.MaterialColors.getColor(nav, com.google.android.material.R.attr.colorSurfaceVariant)
        val accent = com.google.android.material.color.MaterialColors.getColor(nav, androidx.appcompat.R.attr.colorPrimary)
        nav.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 32 * px
            setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(surface, 0xEB))
            setStroke(2, androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 0x66))
        }
        nav.elevation = 12 * px
        nav.setPadding((6 * px).toInt(), (2 * px).toInt(), (6 * px).toInt(), (2 * px).toInt())
        val place = android.widget.FrameLayout.LayoutParams(-2, -2, android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL)
        place.bottomMargin = (14 * px).toInt()
        stage.addView(nav, place)
        home.onScroll = { dy ->
            if (dy in 7..120) nav.animate().translationY(110 * px).setDuration(220L).start()
            else if (dy < -6) nav.animate().translationY(0f).setDuration(220L).start()
        }
        home.onClip = { files, move -> vm.toClipboard(files, move); showPage(2) }
        (binding.pathScroll.parent as android.view.ViewGroup).removeView(binding.pathScroll)
        binding.toolbar.addView(binding.pathScroll, androidx.appcompat.widget.Toolbar.LayoutParams(-1, -2))
        binding.btnMenu.setOnClickListener { renderDrawer(); applyAdvanced(); binding.drawer.openDrawer(GravityCompat.START) }
        binding.tabClean.setOnClickListener { showPage(0) }
        binding.tabRecent.setOnClickListener { showPage(1) }
        binding.tabFiles.setOnClickListener { fromHome = null; showPage(2) }
        listOf(binding.btnMenu, binding.tabClean, binding.tabRecent, binding.tabFiles, binding.btnFind).forEach { Effects.press(it) }
        binding.btnFind.setOnClickListener {
            showPage(2)
            tapMenu(R.id.actSearch)
            Effects.searchGlow(window.decorView as android.view.ViewGroup)
        }
        binding.bView.setOnClickListener { tapMenu(R.id.actView) }
        binding.bSearch.setOnClickListener { tapMenu(R.id.actSearch) }
        binding.bAll.setOnClickListener { vm.selectAll() }
        binding.bNew.setOnClickListener { showNewDialog() }
        binding.bTab.setOnClickListener { vm.newTab() }
        binding.bRefresh.setOnClickListener { tapMenu(R.id.actRefresh) }
        binding.bDual.setOnClickListener { tapMenu(R.id.actDualPane) }
        binding.bTerm.setOnClickListener { binding.navTerminal.performClick() }
        binding.swDrawerAdv.isChecked = Prefs.advanced(this)
        binding.swDrawerAdv.setOnCheckedChangeListener { _, checked -> Prefs.setAdvanced(this, checked); showPage(page) }
        listOf(binding.sShare to R.id.actShare, binding.sCopy to R.id.actCopy, binding.sMove to R.id.actCut, binding.sDelete to R.id.actDelete)
            .forEach { (button, id) -> button.setOnClickListener { tapMenu(id) } }
        binding.sMore.setOnClickListener { binding.toolbar.showOverflowMenu() }
        val night = android.content.res.Configuration.UI_MODE_NIGHT_MASK
        binding.swDrawerAdv.isSaveEnabled = false
        binding.swDark.isSaveEnabled = false
        binding.swDark.isChecked = resources.configuration.uiMode and night == android.content.res.Configuration.UI_MODE_NIGHT_YES
        binding.swDark.setOnCheckedChangeListener { _, dark ->
            val delegate = androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
            val mode = if (dark) delegate else androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
            Prefs.setThemeMode(this, mode)
            androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(mode)
        }
        applyAdvanced()
        binding.navRecent.setOnClickListener { openCategory(Category.RECENT) }
        binding.navLarge.setOnClickListener { openCategory(Category.LARGE) }
        binding.navDownloads.setOnClickListener { openFolder(File(Volumes.primaryRoot(), "Download").path) }
        binding.navServer.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            ServerActivity.start(this, Volumes.primaryRoot().path)
        }
        binding.navApps.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            startActivity(Intent(this, AppsActivity::class.java))
        }
        binding.navNetwork.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            startActivity(Intent(this, NetworkActivity::class.java))
        }
        binding.navNearby.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            startActivity(Intent(this, NearbyActivity::class.java))
        }
        binding.navSimilar.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            startActivity(Intent(this, SimilarPhotosActivity::class.java))
        }
        binding.navTerminal.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            startActivity(Intent(this, TerminalActivity::class.java))
        }
        binding.navFolderAccess.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            FolderAccessActivity.start(this)
        }
        binding.navIndex.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            startActivity(Intent(this, IndexSearchActivity::class.java))
        }
        binding.navRoot.setOnClickListener { openFolder("/") }
        binding.navTrash.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            vm.openLocation(Location.Trash)
        }
        binding.navDupes.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            vm.openLocation(Location.Dupes(Volumes.primaryRoot().path))
        }
        binding.navJunk.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            vm.openLocation(Location.Junk(Volumes.primaryRoot().path))
        }
        binding.navStorage.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            startActivity(Intent(this, StorageActivity::class.java))
        }
        binding.navSettings.setOnClickListener {
            binding.drawer.closeDrawer(GravityCompat.START)
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    /**
     * Hardware keyboard shortcuts (see [KeyShortcuts]). They are skipped while a text field has the focus, so typing and
     * the search box keep their keys, and while the navigation drawer is open.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            currentFocus !is EditText && !binding.drawer.isDrawerOpen(GravityCompat.START)
        ) {
            val shortcut = KeyShortcuts.match(event.keyCode, event.isCtrlPressed, event.isShiftPressed)
            if (shortcut != null) {
                runShortcut(shortcut)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Each shortcut does what the matching menu item does, and only where that item would be offered. */
    private fun runShortcut(shortcut: KeyShortcuts.Shortcut) {
        val s = vm.state.value
        val hasSelection = s.selected.isNotEmpty()
        val inFolder = s.location is Location.Dir
        when (shortcut) {
            KeyShortcuts.Shortcut.SELECT_ALL -> runAction(R.id.actSelectAll)
            KeyShortcuts.Shortcut.COPY -> if (hasSelection) runAction(R.id.actCopy)
            KeyShortcuts.Shortcut.CUT -> if (hasSelection) runAction(R.id.actCut)
            KeyShortcuts.Shortcut.PASTE -> requestPaste()
            KeyShortcuts.Shortcut.UNDO -> vm.undo()
            KeyShortcuts.Shortcut.FIND -> vm.startSearch()
            KeyShortcuts.Shortcut.HIDDEN -> runAction(R.id.actHidden)
            KeyShortcuts.Shortcut.GRID -> runAction(R.id.actView)
            KeyShortcuts.Shortcut.NEW_TAB -> vm.newTab()
            KeyShortcuts.Shortcut.CLOSE_TAB -> if (s.tabs.size > 1) vm.closeTab(s.active)
            KeyShortcuts.Shortcut.NEW_FILE -> if (inFolder) runAction(R.id.actNewFile)
            KeyShortcuts.Shortcut.NEW_FOLDER -> if (inFolder) runAction(R.id.actNewFolder)
            KeyShortcuts.Shortcut.RENAME -> if (s.selected.size == 1) runAction(R.id.actRename)
            KeyShortcuts.Shortcut.DELETE -> if (hasSelection) runAction(R.id.actDelete)
            KeyShortcuts.Shortcut.REFRESH -> vm.reload()
            KeyShortcuts.Shortcut.UP -> vm.goUp()
            KeyShortcuts.Shortcut.CLEAR -> if (hasSelection) vm.clearSelection() else if (s.query != null) vm.endSearch()
        }
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val s = vm.state.value
                if (binding.drawer.isDrawerOpen(GravityCompat.START)) {
                    binding.drawer.closeDrawer(GravityCompat.START)
                } else if (page != 2 && home.clearPicked()) {
                    // the selection on Home or Clean was dropped
                } else if (page == 0) {
                    showPage(1)
                } else if (page == 1) {
                    finish()
                } else if (s.selected.isNotEmpty()) {
                    vm.clearSelection()
                } else if (s.query != null) {
                    vm.endSearch()
                } else if (s.location.encode() == fromHome) {
                    fromHome = null
                    showPage(1)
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
        // a copy or a scan reports several times a second: when nothing else changed, only the card at the bottom is redrawn
        if (prev != null && prev.progress != s.progress && prev.copy(progress = s.progress) == s) {
            renderProgress(s)
            return
        }
        // read again only when the rows may differ
        if (prev == null || prev.entries !== s.entries || prev.selected != s.selected) adapter.labels = FileLabels.all(this)
        // a new order starts at the top; the sorted rows arrive with a later state, so remember it until then
        if (prev != null && (prev.sortBy != s.sortBy || prev.desc != s.desc || prev.foldersFirst != s.foldersFirst)) {
            resortPending = true
        }

        val selecting = s.selected.isNotEmpty()
        val searching = s.query != null
        val inFolder = s.location is Location.Dir

        renderToolbar(s, selecting)
        renderSearchBar(s, prev, searching)
        if (prev != null && prev.location != s.location) {
            showPage(2)
            binding.rvFiles.alpha = 0f
            binding.rvFiles.translationY = 24 * resources.displayMetrics.density
            binding.rvFiles.animate().alpha(1f).translationY(0f).setDuration(260L).start()
        }
        applyAdvanced()
        renderTabs(s)
        renderPath(s)

        // list or grid
        if (gridApplied != s.grid) {
            gridApplied = s.grid
            adapter.grid = s.grid
            val span = gridSpan()
            adapter.tilePx = tilePx(span)
            binding.rvFiles.layoutManager = if (s.grid) GridLayoutManager(this, span) else LinearLayoutManager(this)
            binding.rvFiles.adapter = adapter // rows are created again for the other layout
            binding.rvFiles.post { updateScroller() }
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
            // a list that was at the top stays there: otherwise the rows follow the first one as it moves down
            val toTop = newPlace || resortPending || !binding.rvFiles.canScrollVertically(-1)
            resortPending = false
            val appearing = prev?.entries?.isEmpty() == true && s.entries.isNotEmpty()
            adapter.submitList(s.entries) {
                if (toTop) binding.rvFiles.scrollToPosition(0)
                updateScroller()
                if (appearing) { // a folder's content fades in instead of popping up
                    binding.rvFiles.alpha = 0f
                    binding.rvFiles.animate().alpha(1f).setDuration(120L).start()
                }
            }
        }

        // empty state, loading, banner
        val empty = s.loaded && s.entries.isEmpty() && s.allFiles
        binding.tvEmpty.showIf(empty)
        if (empty) {
            binding.tvEmpty.setText(
                when {
                    !s.query.isNullOrBlank() || (searching && s.filter.active) -> R.string.empty_search
                    s.location is Location.Cat -> R.string.empty_category
                    s.location is Location.Trash -> R.string.empty_trash_list
                    s.location is Location.Dupes -> R.string.empty_dupes
                    s.location is Location.Junk -> R.string.empty_junk
                    s.location is Location.Arc -> R.string.empty_archive
                    else -> R.string.empty_folder
                }
            )
        }
        binding.loading.showIf(s.loading)
        binding.bannerAccess.showIf(!s.allFiles)
        binding.fabNew.showIf(inFolder && !selecting && !searching)

        renderProgress(s)
        binding.btnPaste.isEnabled = inFolder

        if (prev?.bookmarks != s.bookmarks) renderDrawer()
    }

    /** The card of the running operation, and the paste bar that it hides. */
    private fun renderProgress(s: MainViewModel.State) {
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
    }

    private fun renderToolbar(s: MainViewModel.State, selecting: Boolean) {
        val mode = if (selecting) 2 else 1
        if (mode != menuMode) {
            menuMode = mode
            binding.toolbar.menu.clear()
            binding.toolbar.inflateMenu(if (selecting) R.menu.menu_selection else R.menu.menu_main)
            binding.toolbar.setNavigationIcon(if (selecting) R.drawable.ic_close else R.drawable.ic_menu)
            binding.toolbar.setNavigationContentDescription(if (selecting) R.string.close else R.string.nav_open)
            if (!selecting) binding.toolbar.navigationIcon = null
        }
        val menu = binding.toolbar.menu
        if (selecting) {
            binding.pathScroll.showIf(false)
            binding.toolbar.title = getString(R.string.selected_count, s.selected.size)
            val chosen = vm.selectedEntries()
            val one = if (chosen.size == 1) chosen[0] else null
            val loc = s.location
            val inArc = loc is Location.Arc
            val inTrash = loc is Location.Trash
            val normal = !inArc && !inTrash // real files that can be shared and opened
            val editable = loc is Location.Dir || loc is Location.Cat // copy, cut, rename, compress
            fun vis(id: Int, visible: Boolean) {
                menu.findItem(id).isVisible = visible
            }
            vis(R.id.actCopy, editable)
            vis(R.id.actCut, editable)
            vis(R.id.actDelete, !inArc)
            vis(R.id.actShare, normal)
            vis(R.id.actRestore, inTrash)
            vis(R.id.actRename, editable && one != null)
            vis(R.id.actCompress, editable)
            vis(R.id.actCompressPw, editable)
            vis(R.id.actCompressSplit, editable)
            vis(
                R.id.actExtract,
                inArc || (editable && one != null && one.kind == Kind.ARCHIVE && Archives.canExtract(one.name))
            )
            vis(R.id.actOpenWith, normal && one != null && !one.dir)
            vis(R.id.actBookmarkSel, normal && one != null && one.dir)
            vis(R.id.actBulkRename, editable && chosen.size > 1)
            vis(R.id.actCopyPath, normal)
            vis(R.id.actPinHome, normal && one != null && one.dir && one.isLocal)
            vis(R.id.actNewTab, normal && one != null && one.dir)
            vis(R.id.actBrowseArchive, editable && one != null && !one.dir && Archives.canBrowse(one.name))
            vis(R.id.actCompare, editable && chosen.size == 2 && chosen.all { !it.dir && it.size <= DiffActivity.MAX_BYTES && FileKinds.ext(it.name) in FileKinds.textExt })
            vis(R.id.actPlayBg, normal && chosen.isNotEmpty() && chosen.all { !it.dir && it.kind == Kind.AUDIO })
            vis(R.id.actImageTools, editable && chosen.isNotEmpty() && chosen.all { !it.dir && it.kind == Kind.IMAGE && FileKinds.ext(it.name) != "gif" })
            vis(R.id.actHex, normal && one != null && !one.dir)
            vis(R.id.actAiAsk, normal && one != null && !one.dir && one.size <= AiAssistantActivity.MAX_BYTES)
            vis(R.id.actApkSign, normal && one != null && !one.dir && (one.name.endsWith(".apk", ignoreCase = true) || com.example.explorerpro.apk.ArchiveSigning.isArchive(one.name)))
            vis(R.id.actEditTags, normal && vm.selectedEntries().let { sel -> sel.isNotEmpty() && sel.all { !it.dir && com.example.explorerpro.tags.TagEditRules.isEditableFormat(it.name.substringAfterLast('.', "")) } })
            vis(R.id.actShred, editable && chosen.isNotEmpty())
            vis(R.id.actEncrypt, editable && chosen.isNotEmpty() && chosen.none { Vault.isEncrypted(it.name) })
            vis(R.id.actDecrypt, editable && chosen.isNotEmpty() && chosen.all { !it.dir && Vault.isEncrypted(it.name) })
            vis(R.id.actProps, !inArc)
            if (one != null) {
                menu.findItem(R.id.actBookmarkSel)
                    .setTitle(if (one.path in s.bookmarks) R.string.bookmark_remove else R.string.bookmark_add)
            }
        } else {
            val inFolder = s.location is Location.Dir
            binding.toolbar.title = if (inFolder) "" else tabTitle(s.location)
            binding.pathScroll.showIf(inFolder)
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
            menu.findItem(R.id.sortFolderOnly).apply {
                isVisible = inFolder
                isChecked = s.folderOwn
            }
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
            menu.findItem(R.id.actFolderSizes).isVisible = inFolder
            menu.findItem(R.id.actShareWifi).isVisible = inFolder
            menu.findItem(R.id.actFindDupes).isVisible = inFolder
            menu.findItem(R.id.actExtractAll).isVisible = s.location is Location.Arc
            menu.findItem(R.id.actEmptyTrash).isVisible = s.location is Location.Trash
            menu.findItem(R.id.actSelectDupes).isVisible = s.location is Location.Dupes
            menu.findItem(R.id.actSaveSearch).isVisible = vm.state.value.query != null
            menu.findItem(R.id.actFindJunk).isVisible = inFolder
            menu.findItem(R.id.actOrganize).isVisible = inFolder
            menu.findItem(R.id.actSelectJunk).isVisible = s.location is Location.Junk
            menu.findItem(R.id.actSearch).isVisible = s.location !is Location.Dupes && s.location !is Location.Junk
        }
        applyAdvanced()
    }

    private lateinit var home: HomePages
    private var page = 2 // 0 = clean, 1 = home, 2 = files
    private var fromHome: String? = null

    private fun tapMenu(id: Int) {
        binding.toolbar.menu.findItem(id)?.let { onMenuItem(it) }
    }

    private fun go(open: () -> Unit) {
        open()
        showPage(2)
        fromHome = vm.state.value.location.encode()
    }

    private fun showPage(target: Int) {
        binding.topNav.translationY = 0f
        if (target != page && target != 2) {
            binding.pageHost.alpha = 0f
            binding.pageHost.animate().alpha(1f).setDuration(220L).start()
        }
        page = target
        binding.pageHost.showIf(target != 2)
        if (target == 1) home.showRecent(Prefs.advanced(this), vm.state.value.bookmarks.toList())
        if (target == 0) home.showClean()
        listOf(binding.tabClean, binding.tabRecent, binding.tabFiles).forEachIndexed { i, b ->
            val attr = if (i == target) androidx.appcompat.R.attr.colorPrimary else com.google.android.material.R.attr.colorOnSurfaceVariant
            val px = resources.displayMetrics.density
            b.background = if (i != target) null else android.graphics.drawable.InsetDrawable(
                android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 40 * px
                    val accent = com.google.android.material.color.MaterialColors.getColor(b, androidx.appcompat.R.attr.colorPrimary)
                    setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 0x30))
                }, (3 * px).toInt(), (4 * px).toInt(), (3 * px).toInt(), (4 * px).toInt())
            val tone = com.google.android.material.color.MaterialColors.getColor(b, attr)
            b.setTextColor(tone)
            androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(b, android.content.res.ColorStateList.valueOf(tone))
        }
        applyAdvanced()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", page) // a theme change recreates the screen; stay where we were
    }

    override fun onRestart() {
        super.onRestart()
        if (page != 2) showPage(page) // files may have changed while we were away
    }

    @android.annotation.SuppressLint("RestrictedApi")
    private fun showMenuIcons() {
        val menu = binding.toolbar.menu as? androidx.appcompat.view.menu.MenuBuilder ?: return
        menu.setOptionalIconsVisible(true)
        for (i in 0 until menu.size()) {
            (menu.getItem(i).subMenu as? androidx.appcompat.view.menu.MenuBuilder)?.setOptionalIconsVisible(true)
        }
    }

    private fun openVault() {
        binding.toolbar.menu.findItem(R.id.actVault)?.let { onMenuItem(it) }
    }

    /** Keeps everyday screens simple: expert tools show only when switched on in Settings. */
    private fun applyAdvanced() {
        showMenuIcons()
        val on = Prefs.advanced(this)
        val st = vm.state.value
        val selecting = st.selected.isNotEmpty()
        binding.swDrawerAdv.isChecked = on
        // Everyday mode keeps the drawer short: these already live on the Home and Clean pages.
        listOf(binding.navRecent, binding.navDownloads, binding.navLarge, binding.navTrash, binding.navJunk, binding.navStorage)
            .forEach { it.showIf(on) }
        binding.secQuick.showIf(on)
        binding.secTools.showIf(on)
        listOf(R.id.homeRoot, R.id.homeRowTop, R.id.homeRowBottom).forEach { findViewById<View>(it)?.showIf(on) }
        binding.selectBar.showIf(selecting)
        if (selecting) {
            listOf(binding.sShare to R.id.actShare, binding.sCopy to R.id.actCopy, binding.sMove to R.id.actCut, binding.sDelete to R.id.actDelete)
                .forEach { (button, id) ->
                    val item = binding.toolbar.menu.findItem(id)
                    button.showIf(item?.isVisible == true)
                    button.text = item?.title
                }
        }
        binding.topNav.showIf(!selecting)
        val room = if (selecting) 0 else (88 * resources.displayMetrics.density).toInt()
        (binding.pageHost.parent as android.view.ViewGroup).getChildAt(0).setPadding(0, 0, 0, room)
        binding.tabRow.showIf(page == 2 && (on || st.tabs.size > 1))
        binding.bottomBar.showIf(on && page == 2 && !selecting)
        binding.advancedTools.showIf(on)
        val menu = binding.toolbar.menu
        // These stay reachable elsewhere: the + button, the tab close icon, the drawer.
        listOf(R.id.actNewFolder, R.id.actNewFile, R.id.actCloseTab, R.id.actVault, R.id.actSearch)
            .forEach { menu.findItem(it)?.isVisible = false }
        if (!on) listOf(R.id.actDualPane, R.id.actAiAgent).forEach { menu.findItem(it)?.isVisible = false }
        if (on) listOf(R.id.actDualPane, R.id.actAiAgent).forEach { menu.findItem(it)?.isVisible = true }
        listOf(R.id.grpClean, R.id.grpMore, R.id.grpProtect, R.id.grpAdv).forEach { id ->
            menu.findItem(id)?.let { it.isVisible = it.subMenu?.hasVisibleItems() == true && (id != R.id.grpAdv || on) }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyAdvanced()
    }

    private fun renderSearchBar(s: MainViewModel.State, prev: MainViewModel.State?, searching: Boolean) {
        binding.searchBar.showIf(searching)
        binding.btnSearchFilter.alpha = if (s.filter.anything) 1f else 0.6f // full strength = a filter is on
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
            is Location.Saf -> addCrumb(loc.name, null)
            is Location.Cat -> addCrumb(catLabel(loc.category), null)
            is Location.Trash -> addCrumb(getString(R.string.tool_trash), null)
            is Location.Dupes -> {
                addCrumb(getString(R.string.tool_dupes), null)
                box.addView(layoutInflater.inflate(R.layout.item_crumb_sep, box, false))
                addCrumb(File(loc.root).name.ifEmpty { "/" }, null)
            }
            is Location.Junk -> {
                addCrumb(getString(R.string.tool_junk), null)
                box.addView(layoutInflater.inflate(R.layout.item_crumb_sep, box, false))
                addCrumb(File(loc.root).name.ifEmpty { "/" }, null)
            }
            is Location.Arc -> {
                addCrumb(File(loc.archive).name, Location.Arc(loc.archive, ""))
                var walked = ""
                for (part in loc.inner.split('/').filter { it.isNotEmpty() }) {
                    walked = if (walked.isEmpty()) part else "$walked/$part"
                    box.addView(layoutInflater.inflate(R.layout.item_crumb_sep, box, false))
                    addCrumb(part, Location.Arc(loc.archive, walked))
                }
            }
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

    /** Granted-folder items cannot be opened yet (Tier 1.4); they get a message instead of a crash. */
    private fun notSupportedYet() {
        android.widget.Toast.makeText(this, R.string.saf_action_unsupported, android.widget.Toast.LENGTH_LONG).show()
    }

    private fun onEntryClick(e: Entry) {
        val state = vm.state.value
        when {
            state.selected.isNotEmpty() -> vm.toggle(e.path)
            e.virtual -> openArchiveRow(e)
            e.dir && !e.isLocal -> vm.openSafFolder(e)
            e.dir -> vm.openLocation(Location.Dir(e.path))
            Vault.isEncrypted(e.name) && (state.location is Location.Dir || state.location is Location.Cat) -> {
                val file = e.localFileOrNull
                if (file != null) PasswordDialog.decrypt(this, e.name) { vm.decryptFiles(listOf(file), it) }
                else notSupportedYet()
            }
            Archives.opensOnTap(e.name) -> vm.openLocation(Location.Arc(e.path, ""))
            else -> {
                val file = e.localFileOrNull
                if (file != null) FileOpener.open(this, file, state.entries.filter { !it.dir && !it.virtual }.mapNotNull { it.localFileOrNull })
                else vm.openSafFile(e) { FileOpener.open(this, it) }
            }
        }
    }

    private fun isMediaName(name: String): Boolean =
        FileKinds.of(name, false).let { it.name == "AUDIO" || it.name == "VIDEO" }

    /** Audio and video inside an archive play from the archive itself, through the stream server, so they can be sought. */
    private fun openArchiveMedia(loc: Location.Arc, e: Entry) {
        val archive = File(loc.archive)
        val source = com.example.explorerpro.fs.archive.ArchiveFileSource(
            archive,
            File(cacheDir, "archive-media"),
            com.example.explorerpro.fs.FileOps.NoTicker,
        )
        val media = vm.state.value.entries.filter { !it.dir && isMediaName(it.name) }
        val files = media.map { entry ->
            val inner = Archives.innerOf(loc.archive, entry.path)
            val virtual = Archives.virtualFile(archive, inner)
            com.example.explorerpro.net.MediaStreams.register(virtual.path, source, "/$inner", entry.name)
            virtual
        }
        val chosen = Archives.virtualFile(archive, Archives.innerOf(loc.archive, e.path))
        MediaPlayerActivity.start(this, chosen, files)
    }

    /** A folder inside an archive opens; a file is unpacked into the cache and then opened. */
    private fun openArchiveRow(e: Entry) {
        val loc = vm.state.value.location as? Location.Arc ?: return
        val inner = Archives.innerOf(loc.archive, e.path)
        if (e.dir) {
            vm.openLocation(Location.Arc(loc.archive, inner))
            return
        }
        if (isMediaName(e.name)) {
            openArchiveMedia(loc, e)
            return
        }
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    Archives.extractToCache(this@MainActivity, File(loc.archive), inner)
                }
                FileOpener.open(this@MainActivity, file)
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: ArchivePasswordRequired) {
                askArchivePassword(MainViewModel.PasswordRequest(ex.archive, ex.wrong) { openArchiveRow(e) })
            } catch (ex: Exception) {
                Toast.makeText(this@MainActivity, getString(R.string.error_fmt, ex.message ?: ""), Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Asks for an archive's password, remembers it until the app closes, and then repeats what was being done. */
    private fun askArchivePassword(request: MainViewModel.PasswordRequest) {
        PasswordDialog.archive(this, request.archive.name, request.wrong) { password ->
            ArchivePasswords.put(request.archive, password)
            request.retry()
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

    /** Selection actions that need a real file on the phone; a granted-folder item gets a message instead. */
    private val GRANT_BLOCKED = setOf(
        R.id.actCopy, R.id.actCut, R.id.actShare, R.id.actSendFolder, R.id.actMoveFolder,
        R.id.actReadQr, R.id.actVerifySum, R.id.actMakeSum, R.id.actFolderDiff, R.id.actCleanNames,
        R.id.actRestore, R.id.actCompress, R.id.actCompressPw, R.id.actCompressSplit, R.id.actExtract, R.id.actOpenWith, R.id.actBookmarkSel,
        R.id.actBulkRename, R.id.actCopyPath, R.id.actBrowseArchive, R.id.actCompare, R.id.actPlayBg,
        R.id.actImageTools, R.id.actHex, R.id.actShred, R.id.actEncrypt, R.id.actDecrypt, R.id.actProps,
        R.id.actPinHome, R.id.actAiAsk, R.id.actEditTags, R.id.actApkSign
    )

    private fun onMenuItem(item: MenuItem): Boolean = runAction(item.itemId)

    /** Runs the action of a toolbar or menu item by its id. The keyboard shortcuts use it too, so both behave alike. */
    private fun runAction(id: Int): Boolean {
        if (id in GRANT_BLOCKED && vm.selectedEntries().any { !it.isLocal }) {
            notSupportedYet()
            return true
        }
        val s = vm.state.value
        when (id) {
            // normal toolbar
            R.id.actSearch -> vm.startSearch()
            R.id.actView -> vm.setGrid(!s.grid)
            R.id.sortName -> vm.setSort(SortBy.NAME)
            R.id.sortSize -> vm.setSort(SortBy.SIZE)
            R.id.sortDate -> vm.setSort(SortBy.DATE)
            R.id.sortType -> vm.setSort(SortBy.TYPE)
            R.id.sortDesc -> vm.toggleDesc()
            R.id.sortFolderOnly -> vm.setFolderOwn(!s.folderOwn)
            R.id.actHidden -> vm.setHidden(!s.hidden)
            R.id.actBookmark -> (s.location as? Location.Dir)?.let { vm.toggleBookmark(it.path) }
            R.id.actNewFolder -> Dialogs.input(this, R.string.new_folder_title, "") { vm.create(it, true) }
            R.id.actNewFile -> Dialogs.input(this, R.string.new_file_title, "") { vm.create(it, false) }
            R.id.actCloseTab -> vm.closeTab(s.active)
            R.id.actRefresh -> vm.reload()
            R.id.actSettings -> startActivity(Intent(this, SettingsActivity::class.java))

            // selection toolbar
            R.id.actCopy -> vm.toClipboard(false)
            R.id.actSendFolder -> SafCopyDialog.pickFolder(this, vm.selectedFiles()) { vm.clearSelection() }
            R.id.actReadQr -> QrReadDialog.read(this, vm.selectedFiles())
            R.id.actVerifySum -> ChecksumDialog.verify(this, vm.selectedFiles())
            R.id.actFolderDiff -> FolderCompareDialog.compare(this, vm.selectedFiles())
            R.id.actCleanNames -> CleanNamesDialog.confirm(this, vm.selectedFiles()) { plans ->
                vm.bulkRename(plans)
            }
            R.id.actMakeSum -> ChecksumDialog.create(this, vm.selectedFiles()) {
                vm.reload()
                vm.clearSelection()
            }
            R.id.actMoveFolder -> SafCopyDialog.moveToFolder(this, vm.selectedFiles()) {
                vm.reload()
                vm.clearSelection()
            }
            R.id.actCopyOut -> CopyOutDialog.pick(this) { vm.copyOutSelected(it) }
            R.id.actLabel -> FileLabels.pickColor(this, vm.selectedEntries().map { it.path }) {
                adapter.labels = FileLabels.all(this)
                vm.clearSelection()
            }
            R.id.actCut -> vm.toClipboard(true)
            R.id.actDelete -> confirmDelete()
            R.id.actShare -> FileOpener.share(this, vm.selectedFiles())
            R.id.actSelectAll -> vm.selectAll()
            R.id.actInvert -> vm.invertSelection()
            R.id.actPersonalData -> PersonalDataActivity.start(this)
            R.id.actAiAgent -> AgentActivity.start(this)
            R.id.actEditTags -> vm.selectedEntries().takeIf { it.isNotEmpty() }?.let { sel -> MusicTagEditorActivity.start(this, sel.map { java.io.File(it.path) }) }
            R.id.actApkSign -> vm.selectedEntries().singleOrNull()?.let { ApkSignActivity.start(this, java.io.File(it.path)) }
            R.id.actAiAsk -> vm.selectedEntries().singleOrNull()?.let { AiAssistantActivity.start(this, it.path) }
            R.id.actRename -> vm.selectedEntries().singleOrNull()?.let { e ->
                Dialogs.input(this, R.string.rename_title, e.name) { vm.rename(e.path, it) }
            }
            R.id.actCompress -> {
                val chosen = vm.selectedEntries()
                val base = if (chosen.size == 1) chosen[0].name.substringBeforeLast(".") else "archive"
                Dialogs.input(this, R.string.zip_title, "$base.zip") { vm.zipSelected(it) }
            }
            R.id.actCompressPw -> {
                val chosen = vm.selectedEntries()
                val base = if (chosen.size == 1) chosen[0].name.substringBeforeLast(".") else "archive"
                Dialogs.input(this, R.string.zip_title_pw, "$base.zip") { name ->
                    PasswordDialog.zip(this) { password -> vm.zipSelected(name, password) }
                }
            }
            R.id.actCompressSplit -> {
                val chosen = vm.selectedEntries()
                val base = if (chosen.size == 1) chosen[0].name.substringBeforeLast(".") else "archive"
                Dialogs.input(this, R.string.zip_title, "$base.zip") { name ->
                    val labels = resources.getStringArray(R.array.split_sizes)
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.split_size_title)
                        .setItems(labels) { _, which -> vm.splitZipSelected(name, SplitSizes.bytes[which]) }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
            }
            R.id.actExtract -> if (s.location is Location.Arc) vm.extractFromArchive(false) else vm.unzipSelected()
            R.id.actOpenWith -> vm.selectedEntries().singleOrNull()?.let { e ->
                e.localFileOrNull?.let { FileOpener.view(this, it, true) } ?: notSupportedYet()
            }
            R.id.actBookmarkSel -> vm.selectedEntries().singleOrNull()?.let { vm.toggleBookmark(it.path) }
            R.id.actProps -> Dialogs.properties(this, vm.selectedFiles())
            R.id.actRestore -> vm.restoreSelected()
            R.id.actOrganize -> chooseOrganize()
            R.id.actShred -> confirmShred()
            R.id.actCompare -> {
                val two = vm.selectedFiles()
                if (two.size == 2) DiffActivity.start(this, two[0], two[1])
            }
            R.id.actHex -> vm.selectedEntries().singleOrNull()?.let { e ->
                e.localFileOrNull?.let { HexActivity.start(this, it) } ?: notSupportedYet()
            }
            R.id.actImageTools -> {
                val pictures = vm.selectedFiles()
                if (pictures.isNotEmpty()) {
                    ImageToolsDialog.show(this) { maxSide, format, quality -> vm.convertImages(pictures, maxSide, format, quality) }
                }
            }
            R.id.actPlayBg -> {
                val songs = vm.selectedFiles()
                if (songs.isNotEmpty()) {
                    MusicService.start(this, songs, 0)
                    Toast.makeText(this, R.string.music_started, Toast.LENGTH_SHORT).show()
                    vm.clearSelection()
                }
            }
            R.id.actEncrypt -> PasswordDialog.encrypt(this) { password, delete -> vm.encryptSelected(password, delete) }
            R.id.actDecrypt -> {
                val files = vm.selectedFiles()
                if (files.isNotEmpty()) {
                    PasswordDialog.decrypt(this, if (files.size == 1) files[0].name else getString(R.string.selected_count, files.size)) {
                        vm.decryptFiles(files, it)
                    }
                }
            }
            R.id.actBulkRename -> {
                val files = vm.selectedFiles()
                Dialogs.bulkRename(this, files) { plans -> vm.bulkRename(plans) }
            }
            R.id.actCopyPath -> copyPaths()
            R.id.actPinHome -> pinToHome()
            R.id.actNewTab -> vm.selectedEntries().singleOrNull()?.let { if (it.dir) vm.openInNewTab(it.path) }
            R.id.actBrowseArchive -> vm.selectedEntries().singleOrNull()?.let { vm.openLocation(Location.Arc(it.path, "")) }

            // tools in the normal toolbar
            R.id.actVault -> VaultActivity.start(
                this,
                vm.selectedEntries().filter { it.isLocal && !it.dir }.mapNotNull { it.localFileOrNull }.map { it.path }
            )
            R.id.actDualPane -> DualPaneActivity.start(this, (s.location as? Location.Dir)?.path)
            R.id.actFolderSizes -> vm.computeFolderSizes()
            R.id.actShareWifi -> (s.location as? Location.Dir)?.let { ServerActivity.start(this, it.path) }
            R.id.actSaveSearch -> vm.state.value.query?.let { SavedSearchesDialog.save(this, it, vm.state.value.filter) }
            R.id.actSavedSearches -> SavedSearchesDialog.show(this) { saved ->
                vm.startSearch()
                vm.setFilter(saved.filter)
                vm.search(saved.query)
            }
            R.id.actFindDupes -> (s.location as? Location.Dir)?.let { vm.openLocation(Location.Dupes(it.path)) }
            R.id.actExtractAll -> vm.extractFromArchive(true)
            R.id.actEmptyTrash -> confirmEmptyTrash()
            R.id.actSelectDupes -> vm.selectDuplicates()
            R.id.actFindJunk -> (s.location as? Location.Dir)?.let { vm.openLocation(Location.Junk(it.path)) }
            R.id.actSelectJunk -> vm.selectAll()
            else -> return false
        }
        return true
    }

    private fun showNewDialog() {
        val sheet = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val px = resources.displayMetrics.density
        val choices = android.widget.LinearLayout(this)
        choices.setPadding((16 * px).toInt(), (20 * px).toInt(), (16 * px).toInt(), (28 * px).toInt())
        fun choice(label: Int, art: Int, title: Int, folder: Boolean) {
            val button = com.google.android.material.button.MaterialButton(this, null, androidx.appcompat.R.attr.borderlessButtonStyle)
            button.setText(label)
            button.setIconResource(art)
            button.iconSize = (40 * px).toInt()
            button.iconGravity = com.google.android.material.button.MaterialButton.ICON_GRAVITY_TEXT_TOP
            button.setOnClickListener {
                sheet.dismiss()
                Dialogs.input(this, title, "") { vm.create(it, folder) }
            }
            Effects.press(button)
            choices.addView(button, android.widget.LinearLayout.LayoutParams(0, (104 * px).toInt(), 1f))
        }
        choice(R.string.new_folder, R.drawable.ic_new_folder, R.string.new_folder_title, true)
        choice(R.string.new_file, R.drawable.ic_new_file, R.string.new_file_title, false)
        sheet.setContentView(choices)
        sheet.show()
    }

    /** "Organize files": pick how, look at what would happen, then do it. */
    private fun chooseOrganize() {
        val labels = listOf(R.string.organize_by_type, R.string.organize_by_month, R.string.organize_by_ext)
            .map { getString(it) }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.organize_title)
            .setItems(labels) { _, which ->
                vm.planOrganize(OrganizeBy.entries[which]) { plan -> confirmOrganize(plan) }
            }
            .show()
    }

    private fun confirmOrganize(plan: Organizer.Plan) {
        if (plan.moves.isEmpty()) {
            Toast.makeText(this, R.string.organize_nothing, Toast.LENGTH_SHORT).show()
            return
        }
        val folders = plan.folders
        val list = folders.take(8).joinToString("\n") { "${it.first}  (${it.second})" } + if (folders.size > 8) "\n…" else ""
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.organize_confirm_title, plan.moves.size))
            .setMessage(getString(R.string.organize_confirm_message, folders.size, list))
            .setPositiveButton(R.string.organize_move) { _, _ -> vm.organize(plan) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmShred() {
        val count = vm.selectedEntries().size
        if (count == 0) return
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.shred_title, count))
            .setMessage(R.string.shred_message)
            .setPositiveButton(R.string.shred_action) { _, _ -> vm.shredSelected() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmDelete() {
        val s = vm.state.value
        if (!s.confirmDelete) {
            vm.deleteSelected()
            return
        }
        val toTrash = Prefs.useTrash(this) && s.location !is Location.Trash && s.location !is Location.Saf &&
            vm.selectedEntries().none { e -> e.localFileOrNull?.let { TrashBin.isInTrash(it) } == true }
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(if (toTrash) R.string.trash_title else R.string.delete_title, s.selected.size))
            .setMessage(if (toTrash) R.string.trash_message else R.string.delete_message)
            .setPositiveButton(R.string.delete) { _, _ -> vm.deleteSelected() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmEmptyTrash() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.trash_empty_title)
            .setMessage(R.string.trash_empty_message)
            .setPositiveButton(R.string.trash_empty_action) { _, _ -> vm.emptyTrash() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /**
     * Puts the selected folder on the home screen. The shortcut opens it here through the "openPath" extra, the way the storage
     * analyzer does; `handleIntent` opens it only if it is still a folder.
     */
    private fun pinToHome() {
        val folder = vm.selectedEntries().singleOrNull()?.takeIf { it.dir }?.localFileOrNull ?: return
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
            Toast.makeText(this, R.string.pin_home_unsupported, Toast.LENGTH_LONG).show()
            return
        }
        val open = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .putExtra(EXTRA_OPEN_PATH, folder.path)
        val label = folder.name.ifEmpty { folder.path }
        val info = ShortcutInfoCompat.Builder(this, "dir:" + folder.path)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(open)
            .build()
        ShortcutManagerCompat.requestPinShortcut(this, info, null)
        vm.clearSelection()
    }

    private fun copyPaths() {
        val text = vm.selectedEntries().joinToString("\n") { it.path }
        if (text.isEmpty()) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("path", text))
        Toast.makeText(this, R.string.path_copied, Toast.LENGTH_SHORT).show()
        vm.clearSelection()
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
        is Location.Trash -> getString(R.string.tool_trash)
        is Location.Dupes -> getString(R.string.tool_dupes)
        is Location.Junk -> getString(R.string.tool_junk)
        is Location.Saf -> loc.name
        is Location.Arc -> if (loc.inner.isEmpty()) File(loc.archive).name else loc.inner.substringAfterLast('/')
        is Location.Dir -> {
            val volume = Volumes.list(this).firstOrNull { it.root.path == loc.path }
            volume?.label ?: File(loc.path).name.ifEmpty { "/" }
        }
    }

    companion object {
        /** Intent extra: a folder path that the main screen should open. */
        const val EXTRA_OPEN_PATH = "openPath"
        const val EXTRA_OPEN_GRANT = "openGrant"
        const val EXTRA_OPEN_IN_TAB = "openInTab"
    }

    /** The columns of the grid: the number set by pinching, or as many as fit the screen. */
    /** The width of one grid column, capped so previews stay light on memory. */
    private fun tilePx(span: Int): Int = (resources.displayMetrics.widthPixels / span.coerceAtLeast(1)).coerceAtMost(360)

    private fun gridSpan(): Int {
        val saved = Prefs.gridSpan(this)
        if (saved > 0) return saved
        val dm = resources.displayMetrics
        return maxOf(3, (dm.widthPixels / dm.density / 112f).toInt())
    }

    /** In the grid, two fingers moving apart make the pictures bigger (fewer columns), together smaller (more). */
    /** The line on the right of a long list: grab the handle and drag to jump anywhere. */
    private fun setupFastScroll() {
        binding.listScroller.source = object : FastScroller.Source {
            override fun range(): Long = binding.rvFiles.computeVerticalScrollRange().toLong()
            override fun offset(): Long = binding.rvFiles.computeVerticalScrollOffset().toLong()
            override fun extent(): Long = binding.rvFiles.computeVerticalScrollExtent().toLong()

            override fun scrollToFraction(fraction: Float) {
                val manager = binding.rvFiles.layoutManager as? LinearLayoutManager ?: return
                manager.scrollToPositionWithOffset(positionAt(fraction), 0)
            }

            /** Beside the handle: what the list is sorted by, of the row you are jumping to. */
            override fun label(fraction: Float): String {
                val e = adapter.currentList.getOrNull(positionAt(fraction)) ?: return ""
                val s = vm.state.value
                return when {
                    e.group > 0 -> "#" + e.group
                    s.location is Location.Junk || s.sortBy == SortBy.SIZE -> Formatters.size(e.size)
                    s.sortBy == SortBy.DATE -> Formatters.date(e.modified)
                    s.sortBy == SortBy.TYPE -> FileKinds.ext(e.name).ifEmpty { "-" }
                    else -> e.name.take(if (e.name.length > 1 && e.name[0].isHighSurrogate()) 2 else 1).uppercase()
                }
            }
        }
        binding.rvFiles.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                binding.listScroller.onSourceScrolled()
            }
        })
    }

    /** The first row to show when the handle is at [fraction] of its way. */
    private fun positionAt(fraction: Float): Int {
        val manager = binding.rvFiles.layoutManager as? LinearLayoutManager ?: return 0
        val onScreen = (manager.findLastVisibleItemPosition() - manager.findFirstVisibleItemPosition() + 1).coerceAtLeast(1)
        return (fraction * (adapter.itemCount - onScreen).coerceAtLeast(0)).roundToInt()
    }

    /** Shows the scroll line once the list is longer than [scrollerRows] rows, and keeps the rows clear of it. */
    private fun updateScroller() {
        val span = (binding.rvFiles.layoutManager as? GridLayoutManager)?.spanCount ?: 1
        val show = (adapter.itemCount + span - 1) / span > scrollerRows
        binding.listScroller.showIf(show)
        binding.listScroller.persistent = show
        val end = if (show) (14 * resources.displayMetrics.density).toInt() else 0
        val list = binding.rvFiles
        if (list.paddingRight != end) list.setPadding(list.paddingLeft, list.paddingTop, end, list.paddingBottom)
    }

    private fun setupGridPinch() {
        var factor = 1f
        val detector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                factor = 1f
                return true
            }

            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val manager = binding.rvFiles.layoutManager as? GridLayoutManager ?: return false
                factor *= detector.scaleFactor
                val next = ZoomMath.nextSpan(manager.spanCount, factor, 2, 8)
                if (next != manager.spanCount) {
                    manager.spanCount = next
                    Prefs.setGridSpan(this@MainActivity, next)
                    adapter.tilePx = tilePx(next)
                    adapter.notifyItemRangeChanged(0, adapter.itemCount) // previews at the new size
                    updateScroller()
                    factor = 1f // the next step needs a new pinch of the same size
                }
                return true
            }
        })
        binding.rvFiles.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                detector.onTouchEvent(e)
                return detector.isInProgress && rv.layoutManager is GridLayoutManager
            }

            override fun onTouchEvent(rv: RecyclerView, e: MotionEvent) {
                detector.onTouchEvent(e)
            }
        })
    }

    private fun hideKeyboard(view: View) {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken, 0)
    }
}
