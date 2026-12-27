// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityNetworkBinding
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.remote.FileItem
import com.example.explorerpro.fs.remote.FileSource
import com.example.explorerpro.fs.remote.ProfileStore
import android.content.res.ColorStateList
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.widget.ImageViewCompat
import com.example.explorerpro.fs.remote.Protocol
import com.google.android.material.color.MaterialColors
import com.example.explorerpro.fs.remote.RemotePaths
import com.example.explorerpro.fs.remote.RemoteProfile
import com.example.explorerpro.fs.remote.RemoteSources
import com.example.explorerpro.fs.root.RootShell
import com.example.explorerpro.fs.root.ShizukuLauncher
import com.example.explorerpro.transfer.TransferQueue
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** One line of the list: a saved connection, a folder, a file or the ".." row. */
internal class Row(
    val icon: Int,
    val title: String,
    val subtitle: String,
    val onTap: () -> Unit,
    val onLong: () -> Unit,
    /** Colour of the icon and its badge. Null means the accent colour. */
    val tint: Int? = null
)

internal class RowAdapter(private val rows: List<Row>) : RecyclerView.Adapter<RowAdapter.Holder>() {

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.ivRowIcon)
        val title: TextView = view.findViewById(R.id.tvRowTitle)
        val subtitle: TextView = view.findViewById(R.id.tvRowSub)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_network_row, parent, false))

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        holder.icon.setImageResource(row.icon)
        val color = row.tint ?: MaterialColors.getColor(holder.itemView, androidx.appcompat.R.attr.colorPrimary)
        ImageViewCompat.setImageTintList(holder.icon, ColorStateList.valueOf(color))
        ViewCompat.setBackgroundTintList(holder.icon, ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, 0x26)))
        holder.title.text = row.title
        holder.subtitle.text = row.subtitle
        holder.itemView.setOnClickListener { row.onTap() }
        holder.itemView.setOnLongClickListener {
            row.onLong()
            true
        }
    }
}

/**
 * Network locations: saved SMB, SFTP and WebDAV connections, a browser for each one, and copying in both
 * directions. Downloads go to Download/ExplorerPro. Uploads come from the system file picker.
 * Every blocking call runs on a background thread; the screen only draws the result.
 */
class NetworkActivity : AppCompatActivity() {

    private lateinit var b: ActivityNetworkBinding

    /** One browse request at a time, so the list can never show a half-finished answer. */
    private val io = Dispatchers.IO.limitedParallelism(1)

    private val rows = mutableListOf<Row>()
    private val adapter = RowAdapter(rows)

    private var profiles: List<RemoteProfile> = emptyList()

    /** The connection being browsed; null while the list of connections is shown. */
    private var active: RemoteProfile? = null
    private var session: FileSource? = null
    private var path = "/"

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) upload(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityNetworkBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()

        b.toolbar.setNavigationOnClickListener { goBack() }
        b.toolbar.inflateMenu(R.menu.menu_network)
        b.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.actTransfers -> startActivity(Intent(this, TransfersActivity::class.java))
                R.id.actRoot -> openRoot()
                R.id.actShizuku -> openShizuku()
                R.id.actDropbox -> DropboxSignInActivity.start(this)
                R.id.actOneDrive -> OneDriveSignInActivity.start(this)
                R.id.actGoogleDrive -> GoogleDriveSignInActivity.start(this)
            }
            true
        }
        b.rvItems.layoutManager = LinearLayoutManager(this)
        b.rvItems.adapter = adapter
        b.btnAdd.setOnClickListener { openProfileDialog(null) }
        b.btnUpload.setOnClickListener { pickFiles.launch(arrayOf("*/*")) }
        b.btnNewFolder.setOnClickListener {
            askText(R.string.net_new_folder, "") { name -> newFolder(name) }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                goBack()
            }
        })

        profiles = ProfileStore.all(this)
        showConnections()
    }

    override fun onResume() {
        super.onResume()
        if (session != null) load()
    }

    override fun onDestroy() {
        session?.let { closeInBackground(it) }
        session = null
        super.onDestroy()
    }

    // ---- screens -----------------------------------------------------------------------------

    private fun showConnections() {
        session?.let { closeInBackground(it) }
        session = null
        active = null
        path = "/"
        b.toolbar.title = getString(R.string.net_title)
        b.tvPath.text = getString(R.string.net_connections)
        rows.clear()
        profiles.forEach { p ->
            rows += Row(
                icon = R.drawable.ic_wifi,
                title = p.name,
                subtitle = "${p.protocol.label} · ${p.host}",
                onTap = { connect(p) },
                onLong = { connectionMenu(p) },
                tint = protocolTint(p.protocol)
            )
        }
        b.tvEmpty.text = getString(R.string.net_empty_connections)
        b.tvEmpty.showIf(profiles.isEmpty())
        setBrowseMode(false)
        adapter.notifyDataSetChanged()
    }

    private fun showItems(items: List<FileItem>) {
        b.tvPath.text = path
        rows.clear()
        if (path != "/") {
            rows += Row(
                icon = R.drawable.ic_folder,
                title = "..",
                subtitle = getString(R.string.net_up),
                onTap = { load(RemotePaths.parentOf(path)) },
                onLong = {}
            )
        }
        items.forEach { item ->
            val row = if (item.isDir) {
                Row(
                    icon = R.drawable.ic_folder,
                    title = item.name,
                    subtitle = getString(R.string.net_folder),
                    onTap = { load(item.path) },
                    onLong = { itemMenu(item) },
                    tint = getColor(R.color.kind_folder)
                )
            } else {
                val date = if (item.modified > 0) Formatters.date(item.modified) else "-"
                Row(
                    icon = R.drawable.ic_file,
                    title = item.name,
                    subtitle = "${Formatters.size(item.size)} • $date",
                    onTap = { if (isMediaName(item.name)) playRemote(item) else download(item) },
                    onLong = { itemMenu(item) }
                )
            }
            rows += row
        }
        b.tvEmpty.text = getString(R.string.net_empty_folder)
        b.tvEmpty.showIf(items.isEmpty())
        setBrowseMode(true)
        adapter.notifyDataSetChanged()
    }

    private fun setBrowseMode(browse: Boolean) {
        b.btnAdd.showIf(!browse)
        b.btnUpload.showIf(browse)
        b.btnNewFolder.showIf(browse)
    }

    /** Each protocol has its own colour, so the list shows what kind of connection each one is. */
    private fun protocolTint(protocol: Protocol): Int = getColor(
        when (protocol) {
            Protocol.SMB -> R.color.kind_doc
            Protocol.SFTP -> R.color.kind_apk
            Protocol.WEBDAV -> R.color.kind_video
            Protocol.FTP -> R.color.kind_audio
            Protocol.FTPS -> R.color.kind_image
            Protocol.S3 -> R.color.kind_archive
            Protocol.ROOT -> R.color.kind_pdf
            Protocol.SHIZUKU -> R.color.kind_pdf
            Protocol.DROPBOX -> R.color.kind_doc
            Protocol.ONEDRIVE -> R.color.kind_doc
            Protocol.GOOGLE_DRIVE -> R.color.kind_doc
        }
    )

    private fun goBack() {
        when {
            active == null -> finish()
            path != "/" -> load(RemotePaths.parentOf(path))
            else -> showConnections()
        }
    }

    // ---- connecting and browsing -------------------------------------------------------------

    /** Root access: first checks that the superuser app grants it, then asks whether changes are allowed. */
    private fun openRoot() {
        setLoading(true)
        lifecycleScope.launch {
            val granted = withContext(io) { RootShell.available() }
            setLoading(false)
            if (!granted) {
                toast(getString(R.string.root_denied))
                return@launch
            }
            MaterialAlertDialogBuilder(this@NetworkActivity)
                .setTitle(R.string.root_title)
                .setMessage(R.string.root_warning)
                .setPositiveButton(R.string.root_open_read_only) { _, _ -> connect(rootProfile(readOnly = true)) }
                .setNeutralButton(R.string.root_open_write) { _, _ -> connect(rootProfile(readOnly = false)) }
                .setNegativeButton(R.string.net_cancel, null)
                .show()
        }
    }

    /** Shizuku: the phone's own folders, with the rights of the Android shell. Needs no root; it does see Android/data of other apps. */
    private fun openShizuku() {
        when (ShizukuLauncher.status(this)) {
            ShizukuLauncher.Status.NOT_INSTALLED -> toast(getString(R.string.shizuku_not_installed))
            ShizukuLauncher.Status.NOT_RUNNING -> toast(getString(R.string.shizuku_not_running))
            ShizukuLauncher.Status.NEEDS_PERMISSION -> {
                toast(getString(R.string.shizuku_asking))
                runCatching { ShizukuLauncher.requestPermission() }
            }
            ShizukuLauncher.Status.READY -> MaterialAlertDialogBuilder(this)
                .setTitle(R.string.shizuku_title)
                .setMessage(R.string.shizuku_warning)
                .setPositiveButton(R.string.root_open_read_only) { _, _ -> connect(shizukuProfile(readOnly = true)) }
                .setNeutralButton(R.string.root_open_write) { _, _ -> connect(shizukuProfile(readOnly = false)) }
                .setNegativeButton(R.string.net_cancel, null)
                .show()
        }
    }

    private fun shizukuProfile(readOnly: Boolean) = RemoteProfile(
        id = "shizuku-local",
        name = getString(R.string.shizuku_profile_name),
        protocol = Protocol.SHIZUKU,
        host = "this phone",
        port = 0,
        user = "",
        password = "",
        readOnly = readOnly
    )

    private fun rootProfile(readOnly: Boolean) = RemoteProfile(
        id = "root-local",
        name = getString(R.string.root_profile_name),
        protocol = Protocol.ROOT,
        host = "this phone",
        port = 0,
        user = "",
        password = "",
        readOnly = readOnly
    )

    private fun connect(p: RemoteProfile) {
        setLoading(true)
        lifecycleScope.launch {
            val result = runCatching { withContext(io) { RemoteSources.open(applicationContext, p) } }
            setLoading(false)
            result.onSuccess { source ->
                session?.let { closeInBackground(it) }
                session = source
                active = p
                path = RemotePaths.normalize(p.basePath)
                b.toolbar.title = p.name
                load(path)
            }.onFailure { showError(it) }
        }
    }

    private fun load(target: String = path) {
        val source = session ?: return
        setLoading(true)
        lifecycleScope.launch {
            val result = runCatching {
                withContext(io) {
                    source.list(target).sortedWith(compareBy<FileItem>({ !it.isDir }, { it.name.lowercase() }))
                }
            }
            setLoading(false)
            result.onSuccess { items ->
                path = target
                showItems(items)
            }.onFailure { showError(it) }
        }
    }

    /** Runs one change on the browsing connection, then refreshes the folder. */
    private fun operate(action: (FileSource) -> Unit) {
        val source = session ?: return
        setLoading(true)
        lifecycleScope.launch {
            val result = runCatching { withContext(io) { action(source) } }
            setLoading(false)
            result.onSuccess { load() }.onFailure { showError(it) }
        }
    }

    private fun newFolder(name: String) {
        if (!RemotePaths.isSafeName(name)) return toast(getString(R.string.net_err_name))
        val target = RemotePaths.childOf(path, name)
        operate { it.mkdir(target) }
    }

    private fun rename(item: FileItem, newName: String) {
        if (!RemotePaths.isSafeName(newName)) return toast(getString(R.string.net_err_name))
        val to = RemotePaths.childOf(RemotePaths.parentOf(item.path), newName)
        operate { it.rename(item.path, to) }
    }

    private fun confirmDelete(item: FileItem) {
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.net_confirm_delete, item.name))
            .setPositiveButton(R.string.net_delete) { _, _ -> operate { it.delete(item.path, true) } }
            .setNegativeButton(R.string.net_cancel, null)
            .show()
    }

    private fun itemMenu(item: FileItem) {
        val options = buildList<Pair<String, () -> Unit>> {
            if (!item.isDir) add(getString(R.string.net_download) to { download(item) })
            add(getString(R.string.net_rename) to {
                askText(R.string.net_rename_title, item.name) { rename(item, it) }
            })
            add(getString(R.string.net_delete) to { confirmDelete(item) })
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(item.name)
            .setItems(options.map { it.first }.toTypedArray()) { _, which -> options[which].second() }
            .show()
    }

    private fun connectionMenu(p: RemoteProfile) {
        // A signed-in cloud account has nothing to type in: the form does not offer its kind, so it is only deleted here
        // (and added again with a new sign-in).
        val signedIn = p.protocol == Protocol.DROPBOX || p.protocol == Protocol.ONEDRIVE ||
            p.protocol == Protocol.GOOGLE_DRIVE
        val items = if (signedIn) arrayOf(getString(R.string.net_delete))
        else arrayOf(getString(R.string.net_edit), getString(R.string.net_delete))
        MaterialAlertDialogBuilder(this)
            .setTitle(p.name)
            .setItems(items) { _, which ->
                if (!signedIn && which == 0) openProfileDialog(p) else confirmDeleteConnection(p)
            }
            .show()
    }

    private fun confirmDeleteConnection(p: RemoteProfile) {
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.net_confirm_delete_connection, p.name))
            .setPositiveButton(R.string.net_delete) { _, _ ->
                ProfileStore.delete(this, p.id)
                profiles = ProfileStore.all(this)
                showConnections()
            }
            .setNegativeButton(R.string.net_cancel, null)
            .show()
    }

    private fun openProfileDialog(existing: RemoteProfile?) {
        NetworkProfileDialog.show(this, existing) {
            profiles = ProfileStore.all(this)
            showConnections()
        }
    }

    // ---- copying -----------------------------------------------------------------------------

    private fun isMediaName(name: String): Boolean =
        com.example.explorerpro.fs.FileKinds.of(name, false).let { it.name == "AUDIO" || it.name == "VIDEO" }

    /**
     * Plays a remote audio or video file as a stream (seekable), instead of downloading it first. The stream has its own
     * connection, so closing this screen does not stop it; the connection closes when the player does.
     */
    private fun playRemote(item: FileItem) {
        val p = active ?: return
        lifecycleScope.launch {
            try {
                val source = withContext(io) { RemoteSources.open(applicationContext, p) }
                val key = "remote:${p.id}:${item.path}"
                withContext(io) { com.example.explorerpro.net.MediaStreams.register(key, source, item.path, item.name) }
                val file = File(key)
                MediaPlayerActivity.start(this@NetworkActivity, file, listOf(file))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(getString(R.string.error_fmt, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    /** Downloads go through the transfer queue: they keep going when this screen closes and continue after a dropped connection. */
    private fun download(item: FileItem) {
        val profile = active ?: return
        TransferQueue.download(applicationContext, profile, item, File(Volumes.primaryRoot(), "Download/ExplorerPro"))
        toast(getString(R.string.net_queued, item.name))
    }

    private fun upload(uris: List<Uri>) {
        val profile = active ?: return
        for (uri in uris) {
            TransferQueue.upload(applicationContext, profile, uri, displayName(uri), sizeOf(uri), path)
        }
        toast(getString(R.string.net_queued_count, uris.size))
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "file"

    private fun sizeOf(uri: Uri): Long =
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L

    // ---- small helpers -----------------------------------------------------------------------

    private fun askText(titleRes: Int, initial: String, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(initial)
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setView(input)
            .setPositiveButton(R.string.net_ok) { _, _ -> onOk(input.text.toString().trim()) }
            .setNegativeButton(R.string.net_cancel, null)
            .show()
    }

    private fun setLoading(on: Boolean) = b.loading.showIf(on)

    private fun closeInBackground(source: FileSource) {
        Thread { runCatching { source.close() } }.start()
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun showError(e: Throwable) {
        toast(NetErrorText.of(this, e))
    }
}
