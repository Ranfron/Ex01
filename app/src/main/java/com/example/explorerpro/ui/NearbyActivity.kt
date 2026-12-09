// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityNearbyBinding
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.share.Device
import com.example.explorerpro.share.InboxServer
import com.example.explorerpro.share.NearbyDiscovery
import com.example.explorerpro.transfer.TransferQueue
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

/**
 * Nearby share. Turn on "Receive files" to get a PIN and be found by the phones around you.
 * Pick a phone, type its PIN, and choose the files to send. Receiving works only while this screen is open.
 */
class NearbyActivity : AppCompatActivity() {

    private lateinit var b: ActivityNearbyBinding
    private val rows = mutableListOf<Row>()
    private val adapter = RowAdapter(rows)
    private lateinit var discovery: NearbyDiscovery
    private var receiver: InboxServer? = null
    private var pendingDevice: Device? = null
    private var pendingPin = ""

    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val device = pendingDevice
        pendingDevice = null
        if (device != null && uris.isNotEmpty()) sendAll(device, pendingPin, uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityNearbyBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()

        b.toolbar.setNavigationOnClickListener { finish() }
        b.rvDevices.layoutManager = LinearLayoutManager(this)
        b.rvDevices.adapter = adapter
        b.swReceive.setOnCheckedChangeListener { _, on -> if (on) startReceiving() else stopReceiving() }

        discovery = NearbyDiscovery(this) { refreshDevices() }
        discovery.discover()
        refreshDevices()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finish()
            }
        })
    }

    override fun onDestroy() {
        stopReceiving()
        discovery.stop()
        super.onDestroy()
    }

    private fun refreshDevices() {
        val devices = discovery.devices()
        rows.clear()
        devices.forEach { d ->
            rows += Row(
                icon = R.drawable.ic_wifi,
                title = d.name,
                subtitle = d.host,
                onTap = { chooseDevice(d) },
                onLong = {}
            )
        }
        b.tvEmpty.showIf(devices.isEmpty())
        adapter.notifyDataSetChanged()
    }

    private fun startReceiving() {
        val pin = InboxServer.newPin()
        val server = InboxServer(
            inbox = inboxDir(),
            pin = pin,
            onReceived = { name ->
                runOnUiThread {
                    b.tvLastReceived.text = getString(R.string.nearby_last_received, name)
                    b.tvLastReceived.visibility = View.VISIBLE
                    toast(getString(R.string.nearby_received, name))
                }
            },
            onBlocked = { address ->
                runOnUiThread { toast(getString(R.string.nearby_blocked, address)) }
            }
        )
        try {
            val port = server.start()
            receiver = server
            discovery.advertise(port, deviceName())
            b.tvPin.text = pin
            b.tvPin.visibility = View.VISIBLE
            b.tvPinHint.visibility = View.VISIBLE
        } catch (e: Exception) {
            server.stop()
            b.swReceive.isChecked = false
            toast(getString(R.string.nearby_failed, e.message ?: e.javaClass.simpleName))
        }
    }

    private fun stopReceiving() {
        receiver?.stop()
        receiver = null
        discovery.stopAdvertising()
        b.tvPin.visibility = View.GONE
        b.tvPinHint.visibility = View.GONE
    }

    /** Asks for the PIN the other phone shows, then for the files to send. */
    private fun chooseDevice(device: Device) {
        val input = EditText(this).apply {
            hint = getString(R.string.nearby_pin_field)
            inputType = InputType.TYPE_CLASS_NUMBER
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.nearby_pin_title, device.name))
            .setView(input)
            .setPositiveButton(R.string.net_ok) { _, _ ->
                val pin = input.text.toString().trim()
                if (pin.length != InboxServer.PIN_DIGITS) {
                    toast(getString(R.string.nearby_bad_pin))
                } else {
                    pendingDevice = device
                    pendingPin = pin
                    pickFiles.launch(arrayOf("*/*"))
                }
            }
            .setNegativeButton(R.string.net_cancel, null)
            .show()
    }

    private fun sendAll(device: Device, pin: String, uris: List<Uri>) {
        val app = applicationContext
        for (uri in uris) {
            TransferQueue.share(app, device, pin, uri, displayName(uri), sizeOf(uri))
        }
        toast(getString(R.string.nearby_sending, uris.size, device.name))
    }

    private fun inboxDir(): File = File(Volumes.primaryRoot(), "Download/ExplorerPro/Received")

    private fun deviceName(): String {
        val model = Build.MODEL.replace(Regex("[^A-Za-z0-9 ]"), "").trim().ifEmpty { "Phone" }
        return "$model ExplorerPro"
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: uri.lastPathSegment ?: "file"

    private fun sizeOf(uri: Uri): Long =
        contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L
        } ?: -1L

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }
}
