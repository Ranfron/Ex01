// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.apk.ApkKeyStore
import com.example.explorerpro.apk.ApkTools
import com.example.explorerpro.apk.ArchiveSigning
import com.example.explorerpro.apk.ObbInstaller
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.databinding.ActivityApkSignBinding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Checks or signs an APK, or an app bundle (XAPK, APKS, APKM). A signed copy is verified before it is kept; for bundles the
 * OBB files and the manifest are kept unchanged.
 */
class ApkSignActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_PATH = "path"

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, ApkSignActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    private lateinit var b: ActivityApkSignBinding
    private var file: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        b = ActivityApkSignBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        val path = intent.getStringExtra(EXTRA_PATH)?.let(::File)
        val supported = path != null && path.isFile &&
            (path.name.endsWith(".apk", ignoreCase = true) || ArchiveSigning.isArchive(path.name))
        if (path == null || !supported) {
            b.output.text = getString(R.string.apk_not_apk)
            b.btnVerify.isEnabled = false
            b.btnSign.isEnabled = false
            return
        }
        file = path
        b.toolbar.subtitle = path.name
        b.notice.setText(R.string.apk_notice)
        b.btnVerify.setOnClickListener { check(path) }
        b.btnSign.setOnClickListener { sign(path) }
        if (ArchiveSigning.isArchive(path.name)) {
            b.btnObb.visibility = View.VISIBLE
            b.btnObb.setOnClickListener { installObb(path) }
        }
        lifecycleScope.launch {
            val key = withContext(Dispatchers.IO) { ApkKeyStore.get(this@ApkSignActivity) }
            b.keyInfo.text = getString(R.string.apk_key_info, key.fingerprint)
        }
    }

    private fun runTask(block: suspend () -> String) {
        b.progress.visibility = View.VISIBLE
        b.btnVerify.isEnabled = false
        b.btnSign.isEnabled = false
        lifecycleScope.launch {
            try {
                b.output.text = block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                b.output.text = getString(R.string.error_fmt, e.message ?: e.javaClass.simpleName)
            } finally {
                b.progress.visibility = View.GONE
                b.btnVerify.isEnabled = true
                b.btnSign.isEnabled = true
            }
        }
    }

    private fun check(source: File) = runTask {
        if (ArchiveSigning.isArchive(source.name)) {
            formatArchive(withContext(Dispatchers.IO) { ArchiveSigning.verify(source) })
        } else {
            format(withContext(Dispatchers.IO) { ApkTools.verify(source) })
        }
    }

    private fun sign(source: File) = runTask {
        val folder = source.parentFile ?: File("/")
        val name = ApkTools.outputName(source.name, folder.list()?.toList().orEmpty())
        val output = File(folder, name)
        val key = withContext(Dispatchers.IO) { ApkKeyStore.get(this@ApkSignActivity) }
        val text = if (ArchiveSigning.isArchive(source.name)) {
            formatArchive(withContext(Dispatchers.IO) { ArchiveSigning.sign(source, output, key) })
        } else {
            format(withContext(Dispatchers.IO) { ApkTools.sign(source, output, key) })
        }
        MediaScannerConnection.scanFile(this, arrayOf(output.path), null, null)
        getString(R.string.apk_saved, name) + "\n\n" + text
    }

    /** Copies the OBB (expansion) files of a bundle into Android/obb. The app itself must be installed first. */
    private fun installObb(source: File) = runTask {
        val count = withContext(Dispatchers.IO) { ObbInstaller.install(source, Volumes.primaryRoot()) }
        if (count == 0) getString(R.string.obb_none) else getString(R.string.obb_done, count)
    }

    private fun format(r: ApkTools.Report): String = buildString {
        appendLine(getString(if (r.verified) R.string.apk_ok else R.string.apk_bad))
        appendLine(getString(R.string.apk_schemes, yesNo(r.v1), yesNo(r.v2), yesNo(r.v3)))
        r.signers.forEach { appendLine(getString(R.string.apk_signed_by, it)) }
        r.errors.forEach { appendLine("• $it") }
        r.warnings.forEach { appendLine("• $it") }
    }

    private fun formatArchive(r: ArchiveSigning.Report): String = buildString {
        val allGood = r.apks.isNotEmpty() && r.apks.all { it.verified }
        appendLine(getString(if (allGood) R.string.apk_ok else R.string.apk_bad))
        r.apks.forEach { appendLine(getString(R.string.apk_archive_line, it.name, yesNo(it.verified))) }
        r.apks.flatMap { it.signers }.distinct().forEach { appendLine(getString(R.string.apk_signed_by, it)) }
        if (!r.payloadUnchanged) appendLine(getString(R.string.apk_payload_changed))
    }

    private fun yesNo(value: Boolean): String = getString(if (value) R.string.apk_yes else R.string.apk_no)
}
