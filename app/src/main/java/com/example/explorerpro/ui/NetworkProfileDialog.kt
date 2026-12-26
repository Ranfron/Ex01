// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.DialogInterface
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.fs.remote.LanScanner
import com.example.explorerpro.fs.remote.Protocol
import com.example.explorerpro.fs.remote.ProfileStore
import com.example.explorerpro.fs.remote.RemotePaths
import com.example.explorerpro.fs.remote.RemoteProfile
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Add or edit a saved connection. The fields are checked before anything is saved. */
object NetworkProfileDialog {

    fun show(activity: AppCompatActivity, existing: RemoteProfile?, onSaved: () -> Unit) {
        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_network_profile, null)
        val tilName: TextInputLayout = view.findViewById(R.id.tilName)
        val tilHost: TextInputLayout = view.findViewById(R.id.tilHost)
        val tilPort: TextInputLayout = view.findViewById(R.id.tilPort)
        val tilShare: TextInputLayout = view.findViewById(R.id.tilShare)
        val etName: EditText = view.findViewById(R.id.etName)
        val etHost: EditText = view.findViewById(R.id.etHost)
        val etPort: EditText = view.findViewById(R.id.etPort)
        val etUser: EditText = view.findViewById(R.id.etUser)
        val etPassword: EditText = view.findViewById(R.id.etPassword)
        val etShare: EditText = view.findViewById(R.id.etShare)
        val etBase: EditText = view.findViewById(R.id.etBase)
        val spProtocol: Spinner = view.findViewById(R.id.spProtocol)
        // Root is not something to type in: it opens from the Network screen, so it is left out of the list.
        val protocols = Protocol.entries.filter { it != Protocol.ROOT && it != Protocol.SHIZUKU && it != Protocol.DROPBOX && it != Protocol.ONEDRIVE && it != Protocol.GOOGLE_DRIVE }

        spProtocol.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, protocols.map { it.label })
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

        existing?.let { p ->
            etName.setText(p.name)
            spProtocol.setSelection(protocols.indexOf(p.protocol))
            etHost.setText(p.host)
            etPort.setText(p.port.toString())
            etUser.setText(p.user)
            etPassword.setText(p.password)
            etShare.setText(p.share)
            etBase.setText(p.basePath)
        }

        // Switching protocol moves the port (when it still had a default value) and the hints.
        val shareHint = tilShare.hint
        fun applyProtocol(proto: Protocol) {
            val port = etPort.text.toString().trim()
            if (port.isEmpty() || protocols.any { it.defaultPort.toString() == port }) {
                etPort.setText(proto.defaultPort.toString())
            }
            tilHost.hint = activity.getString(
                when (proto) {
                    Protocol.SMB -> R.string.net_hint_host_smb
                    Protocol.SFTP -> R.string.net_hint_host_sftp
                    Protocol.WEBDAV -> R.string.net_hint_host_webdav
                    Protocol.FTP, Protocol.FTPS -> R.string.net_hint_host_ftp
                    Protocol.S3 -> R.string.net_hint_host_s3
                    Protocol.ROOT, Protocol.SHIZUKU, Protocol.DROPBOX, Protocol.ONEDRIVE, Protocol.GOOGLE_DRIVE -> R.string.net_hint_root
                }
            )
            tilShare.visibility = if (proto == Protocol.SMB || proto == Protocol.S3) View.VISIBLE else View.GONE
            tilShare.hint = if (proto == Protocol.S3) activity.getString(R.string.net_field_bucket) else shareHint
        }

        spProtocol.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, id: Long) {
                applyProtocol(protocols[position])
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        applyProtocol(protocols[spProtocol.selectedItemPosition])

        view.findViewById<View>(R.id.btnFindLan).setOnClickListener {
            findOnWifi(activity, protocols, etHost, etPort, spProtocol)
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(if (existing == null) R.string.net_profile_new else R.string.net_profile_edit)
            .setView(view)
            .setPositiveButton(R.string.net_save, null)
            .setNegativeButton(R.string.net_cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val proto = protocols[spProtocol.selectedItemPosition]
                val name = etName.text.toString().trim()
                val host = etHost.text.toString().trim()
                val port = etPort.text.toString().trim().toIntOrNull()
                val share = etShare.text.toString().trim()
                val required = activity.getString(R.string.net_err_required)

                tilName.error = if (name.isEmpty()) required else null
                tilHost.error = if (host.isEmpty()) required else null
                tilPort.error = if (port == null || port !in 1..65535) activity.getString(R.string.net_err_port) else null
                tilShare.error = if ((proto == Protocol.SMB || proto == Protocol.S3) && share.isEmpty()) required else null
                if (tilName.error != null || tilHost.error != null || tilPort.error != null || tilShare.error != null) {
                    return@setOnClickListener
                }
                if (proto == Protocol.WEBDAV && !host.startsWith("http")) {
                    tilHost.error = activity.getString(R.string.net_err_scheme)
                    return@setOnClickListener
                }
                if (proto == Protocol.WEBDAV && host.startsWith("http://")) {
                    Toast.makeText(activity, R.string.net_http_warning, Toast.LENGTH_LONG).show()
                }
                if (proto == Protocol.FTP) {
                    Toast.makeText(activity, R.string.net_ftp_warning, Toast.LENGTH_LONG).show()
                }
                if (proto == Protocol.FTPS) {
                    Toast.makeText(activity, R.string.net_ftps_note, Toast.LENGTH_LONG).show()
                }
                if (proto == Protocol.S3) {
                    Toast.makeText(activity, R.string.net_s3_note, Toast.LENGTH_LONG).show()
                }

                val profile = RemoteProfile(
                    id = existing?.id ?: UUID.randomUUID().toString(),
                    name = name,
                    protocol = proto,
                    host = host,
                    port = port ?: proto.defaultPort,
                    user = etUser.text.toString().trim(),
                    password = etPassword.text.toString(),
                    share = if (proto == Protocol.SMB) share else "",
                    basePath = RemotePaths.normalize(etBase.text.toString().trim()),
                    // A pinned SFTP host key only applies while the address stays the same.
                    fingerprint = if (existing != null && existing.host == host && existing.protocol == proto) {
                        existing.fingerprint
                    } else {
                        ""
                    }
                )
                ProfileStore.save(activity.applicationContext, profile)
                dialog.dismiss()
                onSaved()
            }
        }
        dialog.show()
    }

    /**
     * Scans this Wi-Fi in the background, with a progress dialog that can be cancelled. The results become a
     * list; picking one fills in the host, the port and the protocol.
     */
    private fun findOnWifi(
        activity: AppCompatActivity,
        protocols: List<Protocol>,
        etHost: EditText,
        etPort: EditText,
        spProtocol: Spinner
    ) {
        if (LanScanner.localNetwork() == null) {
            Toast.makeText(activity, R.string.lan_not_on_wifi, Toast.LENGTH_LONG).show()
            return
        }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val message = TextView(activity).apply {
            setPadding(pad, pad, pad, pad)
            text = activity.getString(R.string.lan_progress, 0)
        }
        val cancelled = AtomicBoolean(false)
        val progressDialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.lan_title)
            .setView(message)
            .setCancelable(false)
            .setNegativeButton(R.string.net_cancel) { _, _ -> cancelled.set(true) }
            .show()

        activity.lifecycleScope.launch {
            val found = withContext(Dispatchers.IO) {
                LanScanner.scan(
                    activity.applicationContext,
                    progress = { percent, _ ->
                        activity.runOnUiThread { message.text = activity.getString(R.string.lan_progress, percent) }
                    },
                    cancelled = { cancelled.get() }
                )
            }
            progressDialog.dismiss()
            if (cancelled.get()) return@launch
            if (found.isEmpty()) {
                Toast.makeText(activity, R.string.lan_none, Toast.LENGTH_LONG).show()
                return@launch
            }
            val labels = found.map { hit ->
                activity.getString(
                    R.string.lan_item,
                    hit.name?.let { "$it (${hit.address})" } ?: hit.address,
                    hit.port,
                    hit.protocol.label
                )
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.lan_found_title)
                .setItems(labels.toTypedArray()) { _, which ->
                    val pick = found[which]
                    spProtocol.setSelection(protocols.indexOf(pick.protocol))
                    etHost.setText(
                        if (pick.protocol == Protocol.WEBDAV) {
                            val scheme = if (pick.tls) "https" else "http"
                            "$scheme://${pick.address}:${pick.port}/"
                        } else {
                            pick.address
                        }
                    )
                    etPort.setText(pick.port.toString())
                }
                .setNegativeButton(R.string.net_cancel, null)
                .show()
        }
    }
}
