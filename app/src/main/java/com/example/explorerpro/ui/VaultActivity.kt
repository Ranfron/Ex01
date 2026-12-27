// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityVaultBinding
import com.example.explorerpro.databinding.ItemVaultBinding
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.VaultBox
import com.example.explorerpro.fs.VaultItem
import com.example.explorerpro.util.VaultBiometric
import com.example.explorerpro.util.AppLock
import com.example.explorerpro.util.KeystoreVaultKeys
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * The protected vault: files that are stored encrypted and open only after the phone's screen lock has been entered (PIN,
 * pattern, password or fingerprint). The unlock lasts five minutes. Files come in through "Protected vault" in the menu of the
 * file list, which moves the selected files here. The screen cannot be captured or shown in the recent-apps list.
 */
class VaultActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATHS = "paths"
        private const val SESSION_MS = 5 * 60 * 1000L
        private const val MENU_LOCK = 1
        private const val MENU_BIO = 2
        private var unlockedUntil = 0L

        /** Opens the vault. When [paths] is not empty, those files are moved in as soon as the vault is unlocked. */
        fun start(context: Context, paths: List<String> = emptyList()) {
            context.startActivity(Intent(context, VaultActivity::class.java).putStringArrayListExtra(EXTRA_PATHS, ArrayList(paths)))
        }
    }

    private lateinit var b: ActivityVaultBinding
    private lateinit var box: VaultBox
    private val adapter = VaultAdapter { item -> showActions(item) }
    private var asking = false
    private var busy = false
    private var pending: List<String> = emptyList()

    private val credential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        asking = false
        AppLock.asking = false
        if (result.resultCode == Activity.RESULT_OK) {
            unlockedUntil = SystemClock.elapsedRealtime() + SESSION_MS
            unlocked()
        } else {
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        b = ActivityVaultBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        b.toolbar.setTitle(R.string.vault_title)
        b.list.layoutManager = LinearLayoutManager(this)
        b.list.adapter = adapter
        val vaultDir = File(filesDir, "vault")
        box = VaultBox(vaultDir, KeystoreVaultKeys(vaultDir))
        pending = intent.getStringArrayListExtra(EXTRA_PATHS).orEmpty()
        File(cacheDir, "vault_open").deleteRecursively() // plain copies of files opened in an earlier visit
        b.toolbar.menu.add(Menu.NONE, MENU_LOCK, Menu.NONE, R.string.vault_lock).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        b.toolbar.menu.add(
            Menu.NONE,
            MENU_BIO,
            Menu.NONE,
            if (VaultBiometric.enabled(this)) R.string.vault_bio_turn_off else R.string.vault_bio_turn_on,
        ).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        b.toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == MENU_BIO) {
                toggleBiometric(item)
                true
            } else if (item.itemId == MENU_LOCK) {
                unlockedUntil = 0L
                finish()
                true
            } else {
                false
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (SystemClock.elapsedRealtime() < unlockedUntil) unlocked() else askCredential()
    }

    override fun onDestroy() {
        File(cacheDir, "vault_open").deleteRecursively()
        super.onDestroy()
    }

    // ───────────────────────── unlocking ─────────────────────────

    private fun askCredential() {
        if (asking) return
        if (VaultBiometric.enabled(this) && VaultBiometric.available(this)) {
            asking = true
            VaultBiometric.unlock(
                this,
                title = getString(R.string.vault_bio_title),
                negative = getString(R.string.vault_bio_use_pin),
                onUnlocked = {
                    asking = false
                    unlockedUntil = SystemClock.elapsedRealtime() + SESSION_MS
                    unlocked()
                },
                onFallback = { invalidated ->
                    asking = false
                    if (invalidated) android.widget.Toast.makeText(this, R.string.vault_bio_invalidated, android.widget.Toast.LENGTH_LONG).show()
                    askSystemCredential()
                },
            )
        } else {
            askSystemCredential()
        }
    }

    /** Turns the fingerprint or face unlock on (after one check) or off. */
    private fun toggleBiometric(item: MenuItem) {
        if (VaultBiometric.enabled(this)) {
            VaultBiometric.disable(this)
            item.setTitle(R.string.vault_bio_turn_on)
            android.widget.Toast.makeText(this, R.string.vault_bio_disabled, android.widget.Toast.LENGTH_SHORT).show()
        } else if (!VaultBiometric.available(this)) {
            android.widget.Toast.makeText(this, R.string.vault_bio_unavailable, android.widget.Toast.LENGTH_LONG).show()
        } else {
            VaultBiometric.enable(
                this,
                title = getString(R.string.vault_bio_enable_title),
                negative = getString(R.string.vault_bio_cancel),
            ) { on ->
                if (on) {
                    item.setTitle(R.string.vault_bio_turn_off)
                    android.widget.Toast.makeText(this, R.string.vault_bio_enabled, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun askSystemCredential() {
        if (asking) return
        if (!AppLock.deviceHasLock(this)) {
            b.tvInfo.setText(R.string.vault_no_lock)
            return
        }
        val intent = AppLock.intent(this) ?: return
        asking = true
        AppLock.asking = true // so the app lock does not close this screen while the system asks
        credential.launch(intent)
    }

    private fun unlocked() {
        b.tvInfo.setText(R.string.vault_box_note)
        lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { box.purgeOrphans() } }
            val take = pending
            pending = emptyList()
            if (take.isNotEmpty()) importFiles(take) else refresh()
        }
    }

    private fun refresh() {
        lifecycleScope.launch {
            val list = withContext(Dispatchers.IO) { runCatching { box.entries() }.getOrDefault(emptyList()) }
            adapter.submitList(list)
            b.tvEmpty.showIf(list.isEmpty())
        }
    }

    // ───────────────────────── the actions ─────────────────────────

    private fun importFiles(paths: List<String>) {
        val files = paths.map { File(it) }.filter { it.isFile }
        val skipped = paths.size - files.size
        runOp(R.string.vault_adding, then = {
            var message = getString(R.string.vault_done_added, files.size)
            if (skipped > 0) message += getString(R.string.vault_skipped, skipped)
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }) { ticker ->
            for (f in files) {
                ticker.label(f.name)
                ticker.tick(0)
                box.add(f, ticker)
                FileOps.delete(f, ticker) // only after the encrypted copy is complete
            }
        }
    }

    private fun showActions(item: VaultItem) {
        if (busy) return
        val labels = arrayOf(
            getString(R.string.vault_open), getString(R.string.vault_copy_out),
            getString(R.string.vault_take_out), getString(R.string.vault_delete)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(item.name)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> openItem(item)
                    1 -> takeOut(item, keep = true)
                    2 -> takeOut(item, keep = false)
                    3 -> confirmDelete(item)
                }
            }
            .show()
    }

    private fun openItem(item: VaultItem) {
        val target = File(File(cacheDir, "vault_open/" + item.id), safeName(item.name))
        runOp(R.string.vault_opening, then = { FileOpener.open(this, target, listOf(target)) }) { ticker ->
            target.parentFile?.mkdirs()
            ticker.label(item.name)
            box.restore(item, target, ticker)
        }
    }

    private fun takeOut(item: VaultItem, keep: Boolean) {
        val dir = restoreDir(item)
        var saved: File? = null
        runOp(R.string.vault_taking_out, then = {
            Toast.makeText(this, getString(R.string.vault_done_out, saved?.path.orEmpty()), Toast.LENGTH_LONG).show()
        }) { ticker ->
            dir.mkdirs()
            val target = VaultBox.uniqueFile(dir, safeName(item.name))
            ticker.label(item.name)
            box.restore(item, target, ticker)
            saved = target
            if (!keep) box.delete(item)
        }
    }

    private fun confirmDelete(item: VaultItem) {
        MaterialAlertDialogBuilder(this)
            .setMessage(getString(R.string.vault_delete_q, item.name))
            .setPositiveButton(R.string.vault_delete) { _, _ ->
                box.delete(item)
                refresh()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Back to the folder the file came from, when it still exists; otherwise a folder of its own on the shared storage. */
    private fun restoreDir(item: VaultItem): File {
        val original = item.from.takeIf { it.isNotEmpty() }?.let { File(it) }
        return if (original != null && original.isDirectory && original.canWrite()) {
            original
        } else {
            File(Environment.getExternalStorageDirectory(), "Restored from vault")
        }
    }

    private fun safeName(name: String): String {
        val clean = name.replace('/', '_').trim()
        return if (clean.isEmpty() || clean == "." || clean == "..") "file" else clean
    }

    /** Runs [block] off the main thread with a status line; [then] runs on the main thread when it worked. Leaving the screen cancels it. */
    private fun runOp(labelRes: Int, then: () -> Unit = {}, block: (FileOps.Ticker) -> Unit) {
        if (busy) return
        busy = true
        b.progress.showIf(true)
        b.tvStatus.text = getString(labelRes)
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val scope = this
                    block(object : FileOps.Ticker {
                        override fun tick(bytes: Long) {
                            scope.ensureActive()
                        }

                        override fun label(name: String) {
                            runOnUiThread { b.tvStatus.text = getString(labelRes) + ": " + name }
                        }
                    })
                }
                then()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(this@VaultActivity, getString(R.string.vault_failed, e.message ?: e.javaClass.simpleName), Toast.LENGTH_LONG).show()
            } finally {
                busy = false
                b.progress.showIf(false)
                b.tvStatus.text = ""
                refresh()
            }
        }
    }
}

private class VaultAdapter(private val onClick: (VaultItem) -> Unit) : ListAdapter<VaultItem, VaultAdapter.Holder>(DIFF) {

    class Holder(val b: ItemVaultBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
        Holder(ItemVaultBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        val context = holder.b.root.context
        holder.b.tvName.text = item.name
        holder.b.tvMeta.text = context.getString(
            R.string.vault_item_line, Formatters.size(item.size), DateFormat.getDateInstance().format(Date(item.addedAt))
        )
        holder.b.root.setOnClickListener { onClick(item) }
    }

    companion object {
        val DIFF = object : DiffUtil.ItemCallback<VaultItem>() {
            override fun areItemsTheSame(a: VaultItem, b: VaultItem) = a.id == b.id
            override fun areContentsTheSame(a: VaultItem, b: VaultItem) = a.name == b.name && a.size == b.size && a.addedAt == b.addedAt
        }
    }
}
