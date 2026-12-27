// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.apk.ObbInstaller
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityBundleInstallBinding
import com.example.explorerpro.fs.ApkBundle
import com.example.explorerpro.fs.Formatters
import com.google.android.material.checkbox.MaterialCheckBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Installs an app bundle (.apks, .xapk, .apkm). The parts this phone needs are ticked already (CPU type, screen
 * density, languages); a warning shows when a needed part is missing. Expansion (OBB) files of an XAPK are copied to
 * Android/obb after the install.
 */
class BundleInstallActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATH = "path"

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, BundleInstallActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    private lateinit var b: ActivityBundleInstallBinding
    private var bundle: ApkBundle? = null
    private var device = ApkBundle.Device(emptyList(), 0, emptyList())
    private val boxes = LinkedHashMap<String, MaterialCheckBox>()
    private var installing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityBundleInstallBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }

        val file = intent.getStringExtra(EXTRA_PATH)?.let { File(it) }
        if (file == null || !file.isFile) {
            Toast.makeText(this, R.string.bundle_status_failed, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        b.toolbar.title = getString(R.string.bundle_title)
        b.tvTitle.text = file.name
        b.btnInstall.isEnabled = false
        b.btnInstall.setOnClickListener { startInstall() }
        lifecycleScope.launch {
            try {
                val read = withContext(Dispatchers.IO) { ApkBundle.read(file) }
                showBundle(read, file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                b.tvStatus.text = getString(R.string.bundle_unreadable, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun showBundle(read: ApkBundle, file: File) {
        bundle = read
        device = BundleInstaller.device(this)
        val chosen = read.select(device)
        b.tvTitle.text = read.label ?: read.packageName ?: file.name
        b.tvMeta.text = listOfNotNull(read.packageName, read.versionName?.let { "v$it" }, read.format.name).joinToString("  ·  ")
        for (split in read.splits) {
            val box = MaterialCheckBox(this)
            box.text = getString(R.string.bundle_split_line, split.name, Formatters.size(split.size))
            box.isChecked = split.kind == ApkBundle.Kind.BASE || split.entry in chosen
            box.isEnabled = split.kind != ApkBundle.Kind.BASE // the base is always installed
            box.setOnCheckedChangeListener { _, _ -> refreshIssues() }
            boxes[split.entry] = box
            b.splitList.addView(box)
        }
        if (read.obbs.isNotEmpty()) {
            b.tvObb.text = getString(R.string.bundle_obb, read.obbs.size, Formatters.size(read.obbs.sumOf { it.size }))
            b.tvObb.showIf(true)
        }
        refreshIssues()
        b.btnInstall.isEnabled = true
    }

    private fun refreshIssues() {
        val read = bundle ?: return
        val selected = boxes.filter { it.value.isChecked }.keys
        val issues = read.integrity(device, selected)
        b.tvIssues.text = issues.joinToString("\n") { issueText(it) }
        b.tvIssues.showIf(issues.isNotEmpty())
    }

    private fun issueText(issue: ApkBundle.Issue): String {
        val where = if (issue.owner == "base") "" else getString(R.string.bundle_module, issue.owner)
        return when (issue.problem) {
            ApkBundle.Problem.NO_ABI -> getString(R.string.bundle_issue_no_abi, issue.need, where, issue.have)
            ApkBundle.Problem.ABI_NOT_SELECTED -> getString(R.string.bundle_issue_abi_off, issue.need, where)
            ApkBundle.Problem.NO_DENSITY -> getString(R.string.bundle_issue_density, where)
            ApkBundle.Problem.NO_LANGUAGE -> getString(R.string.bundle_issue_language, where)
            ApkBundle.Problem.LANGUAGE_FALLBACK -> getString(R.string.bundle_issue_lang_fallback, issue.need, where, issue.have)
        }
    }

    private fun startInstall() {
        val read = bundle ?: return
        if (installing) return
        if (!BundleInstaller.canRequestInstalls(this)) {
            b.tvStatus.setText(R.string.bundle_need_permission)
            try {
                startActivity(BundleInstaller.permissionIntent(this))
            } catch (_: Exception) {
                // no such settings screen on this device
            }
            return
        }
        val entries = read.splits.filter { boxes[it.entry]?.isChecked == true }
        installing = true
        b.btnInstall.isEnabled = false
        b.progress.progress = 0
        b.progress.showIf(true)
        b.tvStatus.setText(R.string.bundle_installing)
        lifecycleScope.launch {
            try {
                BundleInstaller.install(this@BundleInstallActivity, read, entries) { done, total ->
                    runOnUiThread { b.progress.progress = (done * 100 / total).toInt() }
                }
                b.progress.progress = 100
                b.tvStatus.text = getString(R.string.bundle_installed) + copyObbs(read)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                b.tvStatus.text = getString(R.string.bundle_failed, e.message ?: e.javaClass.simpleName)
            } finally {
                installing = false
                b.btnInstall.isEnabled = true
            }
        }
    }

    /** Copies the expansion files to shared storage. A failure is told in words; the app itself is already installed. */
    private suspend fun copyObbs(read: ApkBundle): String {
        if (read.obbs.isEmpty()) return ""
        return withContext(Dispatchers.IO) {
            try {
                val root = Environment.getExternalStorageDirectory()
                // the checked copy first: size and CRC verified, everything rolled back on a failure
                val archive = intent.getStringExtra(EXTRA_PATH)?.let { File(it) }
                val installed = archive?.let {
                    try {
                        com.example.explorerpro.apk.ObbInstaller.install(it, root)
                    } catch (e: com.example.explorerpro.apk.ObbInstaller.Failure) {
                        return@withContext "\n" + getString(R.string.bundle_obb_failed, e.message ?: "")
                    }
                } ?: 0
                if (installed > 0) return@withContext "\n" + getString(R.string.bundle_obb_done, installed)
                // names that are not standard expansion names: the manifest's own targets, as before
                val rootPath = root.canonicalPath
                var copied = 0
                for (obb in read.obbs) {
                    val target = File(root, obb.target)
                    // never write outside shared storage, whatever the manifest says
                    if (!target.canonicalPath.startsWith(rootPath + File.separator)) continue
                    target.parentFile?.mkdirs()
                    read.open(obb.entry).use { input -> target.outputStream().use { out -> input.copyTo(out, 256 * 1024) } }
                    copied++
                }
                "\n" + getString(R.string.bundle_obb_done, copied)
            } catch (e: Exception) {
                "\n" + getString(R.string.bundle_obb_failed, e.message ?: e.javaClass.simpleName)
            }
        }
    }
}
