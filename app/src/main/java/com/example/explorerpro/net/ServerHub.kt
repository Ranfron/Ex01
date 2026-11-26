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
    val pin: String = "",
    val urls: List<String> = emptyList(),
    val root: String = "",
    val allowUpload: Boolean = true,
    val clients: Int = 0,
    val sent: Long = 0L,
    val received: Long = 0L,
    val error: String? = null
)

/** The one Wi-Fi server of the app. The service starts and stops it, the screens only watch [state]. */
object ServerHub {
    private val _state = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = _state.asStateFlow()

    private var server: HttpFileServer? = null

    /** Blocking (opens a socket): call from a background thread. */
    @Synchronized
    fun start(root: File, allowUpload: Boolean) {
        if (server != null) return
        val pin = (100000 + SecureRandom().nextInt(900000)).toString()
        val created = HttpFileServer(root, pin, allowUpload) { clients, sent, received ->
            _state.update { it.copy(clients = clients, sent = sent, received = received) }
        }
        try {
            val port = created.start(8080)
            server = created
            _state.value = ServerState(
                running = true,
                port = port,
                pin = pin,
                urls = addresses(port),
                root = root.path,
                allowUpload = allowUpload
            )
        } catch (e: Exception) {
            created.stop()
            _state.value = ServerState(error = e.message ?: e.javaClass.simpleName)
        }
    }

    @Synchronized
    fun stop() {
        server?.stop()
        server = null
        _state.value = ServerState()
    }

    /** Wi-Fi can reconnect or a hotspot can start while the server runs: the screen asks again when it is shown. */
    fun refreshAddresses() {
        val s = _state.value
        if (s.running) _state.value = s.copy(urls = addresses(s.port))
    }

    /** Addresses of this phone on Wi-Fi, hotspot or Ethernet (private IPv4 only). */
    private fun addresses(port: Int): List<String> {
        val out = ArrayList<String>()
        try {
            val all = NetworkInterface.getNetworkInterfaces() ?: return out
            for (ni in all) {
                if (!ni.isUp || ni.isLoopback) continue
                for (address in ni.inetAddresses) {
                    if (address is Inet4Address && address.isSiteLocalAddress) {
                        out.add("http://" + address.hostAddress + ":" + port)
                    }
                }
            }
        } catch (_: Exception) {
            // no network information: the screen then says that no Wi-Fi was found
        }
        return out
    }
}
