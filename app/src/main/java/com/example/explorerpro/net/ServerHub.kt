// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

/** What the server screen and the notification show. */
data class ServerState(
    val running: Boolean = false,
    val port: Int = 0,
    val ftpPort: Int = 0,
    val pin: String = "",
    val urls: List<String> = emptyList(),
    val ftpUrls: List<String> = emptyList(),
    val root: String = "",
    val allowUpload: Boolean = true,
    val clients: Int = 0,
    val sent: Long = 0L,
    val received: Long = 0L,
    val error: String? = null,
    val sftpPort: Int = 0,
    val sftpUrls: List<String> = emptyList()
)

/** The Wi-Fi servers of the app (web and, if wanted, FTP). The service starts and stops them, the screens only watch [state]. */
object ServerHub {
    private val _state = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = _state.asStateFlow()

    private var http: HttpFileServer? = null
    private var ftp: FtpServer? = null
    private var sftp: SftpHostServer? = null
    private val httpStats = LongArray(3) // clients, sent, received
    private val ftpStats = LongArray(3)

    /** Blocking (opens sockets): call from a background thread. */
    @Synchronized
    fun start(root: File, allowUpload: Boolean, withFtp: Boolean, sftpKey: File? = null, ftpTls: javax.net.ssl.SSLContext? = null) {
        if (http != null) return
        val pin = (100000 + SecureRandom().nextInt(900000)).toString()
        httpStats.fill(0L)
        ftpStats.fill(0L)
        val web = HttpFileServer(root, pin, allowUpload) { clients, sent, received ->
            httpStats[0] = clients.toLong()
            httpStats[1] = sent
            httpStats[2] = received
            publishStats()
        }
        var files: FtpServer? = null
        try {
            val port = web.start(8080)
            http = web
            var ftpPort = 0
            if (withFtp) {
                val created = FtpServer(root, pin, allowUpload, ftpTls) { clients, sent, received ->
                    ftpStats[0] = clients.toLong()
                    ftpStats[1] = sent
                    ftpStats[2] = received
                    publishStats()
                }
                files = created
                ftpPort = created.start(2121)
                ftp = created
            }
            var sftpPort = 0
            // read and write, so never when uploads are switched off
            if (sftpKey != null && allowUpload) {
                val secure = SftpHostServer(root, pin, sftpKey)
                sftpPort = secure.start(2222)
                sftp = secure
            }
            val addresses = addresses()
            _state.value = ServerState(
                running = true,
                port = port,
                ftpPort = ftpPort,
                pin = pin,
                urls = addresses.map { "http://$it:$port" },
                ftpUrls = if (ftpPort > 0) addresses.map { "ftp://$it:$ftpPort" } else emptyList(),
                sftpPort = sftpPort,
                sftpUrls = if (sftpPort > 0) addresses.map { "sftp://$it:$sftpPort" } else emptyList(),
                root = root.path,
                allowUpload = allowUpload
            )
        } catch (e: Exception) {
            web.stop()
            files?.stop()
            sftp?.stop()
            http = null
            ftp = null
            sftp = null
            _state.value = ServerState(error = e.message ?: e.javaClass.simpleName)
        }
    }

    @Synchronized
    fun stop() {
        http?.stop()
        ftp?.stop()
        sftp?.stop()
        http = null
        ftp = null
        sftp = null
        _state.value = ServerState()
    }

    private fun publishStats() {
        _state.update {
            it.copy(
                clients = (httpStats[0] + ftpStats[0]).toInt(),
                sent = httpStats[1] + ftpStats[1],
                received = httpStats[2] + ftpStats[2]
            )
        }
    }

    /** Wi-Fi can reconnect or a hotspot can start while the server runs: the screen asks again when it is shown. */
    fun refreshAddresses() {
        val s = _state.value
        if (!s.running) return
        val addresses = addresses()
        _state.value = s.copy(
            urls = addresses.map { "http://$it:${s.port}" },
            ftpUrls = if (s.ftpPort > 0) addresses.map { "ftp://$it:${s.ftpPort}" } else emptyList(),
            sftpUrls = if (s.sftpPort > 0) addresses.map { "sftp://$it:${s.sftpPort}" } else emptyList()
        )
    }

    fun firstIpv4(): String? = addresses().firstOrNull()

    /** Addresses of this phone on Wi-Fi, hotspot or Ethernet (private IPv4 only). */
    private fun addresses(): List<String> {
        val out = ArrayList<String>()
        try {
            val all = NetworkInterface.getNetworkInterfaces() ?: return out
            for (ni in all) {
                if (!ni.isUp || ni.isLoopback) continue
                for (address in ni.inetAddresses) {
                    if (address is Inet4Address && address.isSiteLocalAddress) {
                        val host = address.hostAddress
                        if (host != null) out.add(host)
                    }
                }
            }
        } catch (_: Exception) {
            // no network information: the screen then says that no Wi-Fi was found
        }
        return out
    }
}
