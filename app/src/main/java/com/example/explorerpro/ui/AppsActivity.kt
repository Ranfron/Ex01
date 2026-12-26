// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.LruCache
import android.view.LayoutInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityAppsBinding
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.root.AppData
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One installed app. */
internal data class AppItem(
    val label: String,
    val pkg: String,
    val version: String,
    val size: Long,
    val installed: Long,
    val updated: Long,
    val system: Boolean,
    val sourceDir: String,
    val splits: List<String>
)

/** App icons, drawn off the main thread and kept in memory. */
private object AppIcons {
    private val cache = object : LruCache<String, Bitmap>(((Runtime.getRuntime().maxMemory() / 1024L) / 16L).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun cached(pkg: String): Bitmap? = cache.get(pkg)

    fun load(pm: PackageManager, pkg: String, px: Int, onReady: (Bitmap) -> Unit): Job = scope.launch {
        val bitmap = withContext(Dispatchers.IO) {
            try {
                val icon = pm.getApplicationIcon(pkg)
                val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                icon.setBounds(0, 0, px, px)
                icon.draw(Canvas(b))
                b
            } catch (_: Exception) {
                null
            }
        }
        if (bitmap != null) {
            cache.put(pkg, bitmap)
            onReady(bitmap)
        }
    }
}

internal class AppAdapter(private val onClick: (AppItem) -> Unit) :
    ListAdapter<AppItem, AppAdapter.Holder>(DIFF) {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.ivAppIcon)
        val name: TextView = view.findViewById(R.id.tvAppName)
        val info: TextView = view.findViewById(R.id.tvAppInfo)
        val meta: TextView = view.findViewById(R.id.tvAppMeta)
        var job: Job? = null
        var pkg: String = ""
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val holder = Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false))
        holder.itemView.setOnClickListener {
            val index = holder.bindingAdapterPosition
            if (index != RecyclerView.NO_POSITION) onClick(getItem(index))
        }
        return holder
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val app = getItem(position)
        holder.job?.cancel()
        holder.pkg = app.pkg
        holder.name.text = app.label
        holder.info.text = app.pkg + " • " + app.version
        holder.meta.text = Formatters.size(app.size) + " • " + Formatters.date(app.installed)
        val cached = AppIcons.cached(app.pkg)
        if (cached != null) {
            holder.icon.setImageBitmap(cached)
        } else {
            holder.icon.setImageDrawable(null)
            val context = holder.itemView.context
            val px = (48 * context.resources.displayMetrics.density).toInt()
            holder.job = AppIcons.load(context.packageManager, app.pkg, px) { bitmap ->
                if (holder.pkg == app.pkg) holder.icon.setImageBitmap(bitmap)
            }
        }
    }

    override fun onViewRecycled(holder: Holder) {
        holder.job?.cancel()
        holder.job = null
        super.onViewRecycled(holder)
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<AppItem>() {
            override fun areItemsTheSame(oldItem: AppItem, newItem: AppItem): Boolean = oldItem.pkg == newItem.pkg

            override fun areContentsTheSame(oldItem: AppItem, newItem: AppItem): Boolean = oldItem == newItem
        }
    }
}

/** Installed apps: search, sort, open, app info, back up the APK, share it, uninstall. */
class AppsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAppsBinding
    private val adapter = AppAdapter { showActions(it) }
    private var all: List<AppItem> = emptyList()
    private var sort = 0 // 0 name, 1 size, 2 install date, 3 update date
    private var showSystem = false
    private var filter = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityAppsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()

        binding.toolbar.inflateMenu(R.menu.menu_apps)
        binding.toolbar.menu.findItem(R.id.appSortName).isChecked = true
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { onMenuItem(it) }
        binding.rvApps.layoutManager = LinearLayoutManager(this)
        binding.rvApps.adapter = adapter
        binding.rvApps.itemAnimator = null
        binding.etFilter.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            }

            override fun afterTextChanged(s: Editable?) {
                filter = s?.toString() ?: ""
                refreshList()
            }
        })
        load()
    }

    @Suppress("DEPRECATION")
    private fun load() {
        binding.loading.showIf(true)
        lifecycleScope.launch {
            all = withContext(Dispatchers.IO) {
                val pm = packageManager
                pm.getInstalledPackages(0).mapNotNull { info ->
                    val app = info.applicationInfo ?: return@mapNotNull null
                    val splits = app.splitSourceDirs?.toList() ?: emptyList()
                    var size = File(app.sourceDir).length()
                    for (split in splits) size += File(split).length()
                    AppItem(
                        label = app.loadLabel(pm).toString(),
                        pkg = info.packageName,
                        version = info.versionName ?: "",
                        size = size,
                        installed = info.firstInstallTime,
                        updated = info.lastUpdateTime,
                        system = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
                        sourceDir = app.sourceDir,
                        splits = splits
                    )
                }
            }
            binding.loading.showIf(false)
            refreshList()
        }
    }

    private fun refreshList() {
        val q = filter.trim()
        val shown = all.filter {
            (showSystem || !it.system) &&
                (q.isEmpty() || it.label.contains(q, ignoreCase = true) || it.pkg.contains(q, ignoreCase = true))
        }
        val ordered = when (sort) {
            1 -> shown.sortedByDescending { it.size }
            2 -> shown.sortedByDescending { it.installed }
            3 -> shown.sortedByDescending { it.updated }
            else -> shown.sortedBy { it.label.lowercase() }
        }
        adapter.submitList(ordered)
        binding.tvCount.text = getString(R.string.apps_count, ordered.size)
    }

    private fun onMenuItem(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.appSortName -> sort = 0
            R.id.appSortSize -> sort = 1
            R.id.appSortInstalled -> sort = 2
            R.id.appSortUpdated -> sort = 3
            R.id.actSystemApps -> showSystem = !showSystem
            else -> return false
        }
        if (item.itemId == R.id.actSystemApps) item.isChecked = showSystem else item.isChecked = true
        refreshList()
        return true
    }

    private fun showActions(app: AppItem) {
        val items = arrayOf(
            getString(R.string.app_open),
            getString(R.string.app_info),
            getString(R.string.app_backup),
            getString(R.string.app_data_backup),
            getString(R.string.app_data_restore),
            getString(R.string.app_share),
            getString(R.string.app_uninstall)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(app.label)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> openApp(app)
                    1 -> safeStart(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.pkg)))
                    2 -> backup(app)
                    3 -> backupData(app)
                    4 -> restoreData(app)
                    5 -> shareApk(app)
                    6 -> safeStart(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.pkg)))
                }
            }
            .show()
    }

    /** Where app data backups are kept: "ExplorerPro/AppData" on the internal storage. */
    private fun appDataFolder(): File = File(Volumes.primaryRoot(), "ExplorerPro/AppData")

    /** Saves the private data of the app with root or Shizuku. */
    private fun backupData(app: AppItem) {
        val folder = appDataFolder()
        Toast.makeText(this, R.string.app_data_working, Toast.LENGTH_SHORT).show()
        runDataTask(R.string.app_data_backup_done) {
            val launcher = AppData.launcher(this) ?: throw AppData.Failure(getString(R.string.app_data_needs_root))
            AppData.backup(launcher, app.pkg, folder).name
        }
    }

    /** Lists the backups of the app, newest first; one of them is restored after a confirmation. */
    private fun restoreData(app: AppItem) {
        val folder = appDataFolder()
        val archives = AppData.archivesOf(folder, app.pkg)
        if (archives.isEmpty()) {
            Toast.makeText(this, R.string.app_data_none, Toast.LENGTH_LONG).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.app_data_pick)
            .setItems(archives.map { it.name }.toTypedArray()) { _, which ->
                confirmRestore(app, archives[which], folder)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmRestore(app: AppItem, archive: File, folder: File) {
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.app_data_restore_title, app.label))
            .setMessage(R.string.app_data_restore_warning)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.app_data_restore_go) { _, _ ->
                Toast.makeText(this, R.string.app_data_working, Toast.LENGTH_SHORT).show()
                runDataTask(R.string.app_data_restored) {
                    val launcher = AppData.launcher(this) ?: throw AppData.Failure(getString(R.string.app_data_needs_root))
                    AppData.restore(launcher, app.pkg, archive, folder)?.name ?: getString(R.string.app_data_nothing_saved)
                }
            }
            .show()
    }

    /** Runs [task] off the main thread and reports its result; the text it returns fills the message. */
    private fun runDataTask(doneRes: Int, task: () -> String) {
        lifecycleScope.launch {
            try {
                val text = withContext(Dispatchers.IO) { task() }
                Toast.makeText(this@AppsActivity, getString(doneRes, text), Toast.LENGTH_LONG).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@AppsActivity, getString(R.string.error_fmt, e.message ?: ""), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun safeStart(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openApp(app: AppItem) {
        val intent = packageManager.getLaunchIntentForPackage(app.pkg)
        if (intent == null) {
            Toast.makeText(this, R.string.cannot_open, Toast.LENGTH_SHORT).show()
        } else {
            safeStart(intent)
        }
    }

    private fun shareApk(app: AppItem) {
        try {
            FileOpener.share(this, listOf(File(app.sourceDir)))
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.error_fmt, e.message ?: ""), Toast.LENGTH_LONG).show()
        }
    }

    /** Copies the APK (all parts of a split APK) to "ExplorerPro/Backups" on the internal storage. */
    private fun backup(app: AppItem) {
        val dir = File(Volumes.primaryRoot(), "ExplorerPro/Backups")
        Toast.makeText(this, R.string.apps_backing_up, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            try {
                val target = withContext(Dispatchers.IO) {
                    dir.mkdirs()
                    val name = (app.label + "_" + app.version).replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    if (app.splits.isEmpty()) {
                        val out = FileOps.uniqueTarget(dir, "$name.apk")
                        File(app.sourceDir).copyTo(out)
                        out
                    } else {
                        val folder = FileOps.uniqueTarget(dir, name)
                        folder.mkdirs()
                        File(app.sourceDir).copyTo(File(folder, "base.apk"))
                        for (split in app.splits) File(split).copyTo(File(folder, File(split).name))
                        folder
                    }
                }
                Toast.makeText(
                    this@AppsActivity,
                    getString(R.string.apps_backup_done, target.path),
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(
                    this@AppsActivity,
                    getString(R.string.error_fmt, e.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
