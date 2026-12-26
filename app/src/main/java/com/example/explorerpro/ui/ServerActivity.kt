// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityServerBinding
import com.example.explorerpro.fs.Formatters
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.net.ServerHub
import com.example.explorerpro.net.ServerService
import com.example.explorerpro.net.ServerState
import com.example.explorerpro.util.Prefs
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Start and stop the Wi-Fi server; shows the address, the PIN and a QR code of the address. */
class ServerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ROOT = "root"

        fun start(context: Context, root: String) {
            context.startActivity(Intent(context, ServerActivity::class.java).putExtra(EXTRA_ROOT, root))
        }
    }

    private lateinit var binding: ActivityServerBinding
    private var root = ""
    private var starting = false
    private var shownQr = ""

    // Android 13+: the notification of the service needs a permission (the server runs without it, but is then invisible).
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { startNow() }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        root = intent.getStringExtra(EXTRA_ROOT) ?: Volumes.primaryRoot().path
        binding = ActivityServerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        binding.toolbar.setNavigationOnClickListener { finish() }

        binding.swUpload.isChecked = Prefs.serverUpload(this)
        binding.swUpload.setOnCheckedChangeListener { _, checked ->
            Prefs.setServerUpload(this, checked)
            render(ServerHub.state.value) // SFTP needs uploads
        }
        binding.swFtp.isChecked = Prefs.serverFtp(this)
        binding.swFtp.setOnCheckedChangeListener { _, checked -> Prefs.setServerFtp(this, checked) }
        binding.swSftp.isChecked = Prefs.serverSftp(this)
        binding.swSftp.setOnCheckedChangeListener { _, checked -> Prefs.setServerSftp(this, checked) }
        binding.btnServerToggle.setOnClickListener { toggle() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                ServerHub.state.collect { render(it) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ServerHub.refreshAddresses()
    }

    private fun toggle() {
        if (ServerHub.state.value.running || starting) {
            stopService(Intent(this, ServerService::class.java))
            starting = false
            render(ServerHub.state.value)
            return
        }
        starting = true
        render(ServerHub.state.value)
        val needsPermission = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startNow()
        }
    }

    private fun startNow() {
        val intent = Intent(this, ServerService::class.java)
            .putExtra(ServerService.EXTRA_ROOT, root)
            .putExtra(ServerService.EXTRA_UPLOAD, binding.swUpload.isChecked)
            .putExtra(ServerService.EXTRA_FTP, binding.swFtp.isChecked)
            .putExtra(ServerService.EXTRA_SFTP, binding.swSftp.isChecked && binding.swUpload.isChecked)
        try {
            ContextCompat.startForegroundService(this, intent)
        } catch (e: Exception) {
            starting = false
            Toast.makeText(this, getString(R.string.server_failed, e.message ?: ""), Toast.LENGTH_LONG).show()
            render(ServerHub.state.value)
        }
    }

    private fun render(s: ServerState) {
        if (s.running || s.error != null) starting = false
        val on = s.running
        binding.tvServerStatus.setText(
            when {
                on -> R.string.server_status_on
                starting -> R.string.server_status_starting
                else -> R.string.server_status_off
            }
        )
        binding.tvServerRoot.text = getString(R.string.server_sharing, if (on) s.root else root)
        binding.btnServerToggle.setText(if (on || starting) R.string.server_stop else R.string.server_start)
        binding.swUpload.isEnabled = !on && !starting
        binding.swFtp.isEnabled = !on && !starting
        binding.swSftp.isEnabled = !on && !starting && binding.swUpload.isChecked
        binding.cardAddress.showIf(on)
        binding.tvServerError.showIf(s.error != null)
        if (s.error != null) binding.tvServerError.text = getString(R.string.server_failed, s.error)
        if (on) {
            val first = s.urls.firstOrNull()
            if (first == null) {
                binding.tvUrl.setText(R.string.server_no_network)
                showQr(null)
            } else {
                binding.tvUrl.text = s.urls.joinToString("\n")
                showQr(first)
            }
            binding.tvPin.text = getString(R.string.server_pin, s.pin)
            binding.tvSftp.showIf(s.sftpUrls.isNotEmpty())
            if (s.sftpUrls.isNotEmpty()) binding.tvSftp.text = getString(R.string.server_sftp_info, s.sftpUrls.joinToString("\n"))
            binding.tvFtp.showIf(s.ftpUrls.isNotEmpty())
            if (s.ftpUrls.isNotEmpty()) binding.tvFtp.text = getString(R.string.server_ftp_info, s.ftpUrls.joinToString("\n"))
            binding.tvServerStats.text =
                getString(R.string.server_stats, s.clients, Formatters.size(s.sent), Formatters.size(s.received))
        }
    }

    private fun showQr(text: String?) {
        binding.ivQr.showIf(text != null)
        if (text == null || text == shownQr) return
        shownQr = text
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.Default) { qr(text, 600) }
            binding.ivQr.setImageBitmap(bitmap)
        }
    }

    /** Black modules on white, so it scans in dark mode as well. */
    private fun qr(text: String, size: Int): Bitmap? = try {
        val hints = HashMap<EncodeHintType, Any>()
        hints[EncodeHintType.ERROR_CORRECTION] = ErrorCorrectionLevel.L
        hints[EncodeHintType.MARGIN] = 2
        hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                pixels[y * width + x] = if (matrix.get(x, y)) -0x1000000 else -0x1
            }
        }
        Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    } catch (_: Exception) {
        null
    }
}
