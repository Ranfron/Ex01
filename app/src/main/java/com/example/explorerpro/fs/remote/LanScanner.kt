// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.Collections
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** IPv4 arithmetic on plain numbers. It has no network code in it, so it can be unit tested. */
object SubnetMath {

    /** Never scan more than a /24 (254 hosts), even on a bigger network. */
    private const val MAX_HOST_BITS = 8

    /** "192.168.1.42" gives 3232235818. Null when the text is not a dotted IPv4 address. */
    fun toLong(address: String): Long? {
        val parts = address.split('.')
        if (parts.size != 4) return null
        var value = 0L
        for (part in parts) {
            val octet = part.toIntOrNull()?.takeIf { it in 0..255 } ?: return null
            value = (value shl 8) or octet.toLong()
        }
        return value
    }

    fun toAddress(value: Long): String =
        listOf(24, 16, 8, 0).joinToString(".") { shift -> ((value shr shift) and 0xFF).toString() }

    /**
     * Every address a phone should probe on its /[prefix] network. The network address, the broadcast address
     * and the phone itself are left out. A network wider than a /24 is narrowed to the /24 around the phone.
     */
    fun hostsAround(address: String, prefix: Int): List<String> {
        val self = toLong(address) ?: return emptyList()
        val hostBits = (32 - prefix).coerceIn(1, MAX_HOST_BITS)
        val mask = (0xFFFFFFFFL shl hostBits) and 0xFFFFFFFFL
        val network = self and mask
        val broadcast = network or (mask.inv() and 0xFFFFFFFFL)
        return (network + 1 until broadcast).filter { it != self }.map { toAddress(it) }
    }
}

/**
 * Finds NAS boxes, PCs and servers on this phone's Wi-Fi by trying to connect to the usual ports.
 * It only ever touches the local network, never the internet, and it stops when asked to.
 */
object LanScanner {

    /**
     * A host with an open port that is a file server. [name] is the name its computer announced over NetBIOS or mDNS,
     * when it did. [tls] is set for a WebDAV server that answers over HTTPS.
     */
    data class Found(
        val address: String,
        val port: Int,
        val protocol: Protocol,
        val name: String? = null,
        val tls: Boolean = false,
    )

    /**
     * Ports tried on every host: SMB, SFTP and FTP, the ports this app's own servers use (2222 SFTP, 2121 FTP), and the
     * web ports where WebDAV usually runs (Nextcloud, Synology, QNAP and similar).
     */
    private val PORTS = listOf(
        445 to Protocol.SMB,
        22 to Protocol.SFTP,
        2222 to Protocol.SFTP,
        21 to Protocol.FTP,
        2121 to Protocol.FTP,
        5000 to Protocol.WEBDAV,
        5001 to Protocol.WEBDAV,
        8080 to Protocol.WEBDAV,
        80 to Protocol.WEBDAV,
        443 to Protocol.WEBDAV
    )
    private val TLS_PORTS = setOf(443, 5001)
    private val MDNS_TYPES = listOf(
        "_smb._tcp.", "_ftp._tcp.", "_sftp-ssh._tcp.", "_ssh._tcp.", "_webdav._tcp.", "_webdavs._tcp."
    )
    private const val CONNECT_TIMEOUT_MS = 350
    private const val IDENTIFY_TIMEOUT_MS = 1500
    private const val THREADS = 48
    private const val MAX_WAIT_MINUTES = 2L
    private const val NETBIOS_MS = 2500L
    private const val MDNS_MS = 8000L

    /** TLS here only reads the answer of a server to find out what it is; the real connection checks certificates. */
    private val anyCertificate: Array<TrustManager> = arrayOf(object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    })

    /** This phone's private IPv4 address and prefix length. Wi-Fi is preferred. Null when there is no private network. */
    fun localNetwork(): Pair<String, Int>? {
        val interfaces = runCatching { Collections.list(NetworkInterface.getNetworkInterfaces()) }
            .getOrDefault(emptyList())
        for (iface in interfaces.sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }) {
            if (!iface.isUp || iface.isLoopback) continue
            for (address in iface.interfaceAddresses) {
                val ip = address.address as? Inet4Address ?: continue
                val text = ip.hostAddress ?: continue
                if (isPrivate(text)) return text to address.networkPrefixLength.toInt()
            }
        }
        return null
    }

    /**
     * Probes every host on the local network and names the computers that announce themselves. [progress] receives the
     * percentage of hosts done (0 to 100). [cancelled] is asked before each probe; when it returns true the scan stops.
     */
    fun scan(context: Context, progress: (Int, Int) -> Unit, cancelled: () -> Boolean): List<Found> {
        val (self, prefix) = localNetwork() ?: return emptyList()
        val hosts = SubnetMath.hostsAround(self, prefix)
        val names = ConcurrentHashMap<String, String>()
        // names arrive while the port sweep runs: NetBIOS answers in a few seconds, mDNS needs about eight
        val nameThreads = listOf(
            Thread { runCatching { netbiosNames(hosts, names, cancelled) } },
            Thread { runCatching { mdnsNames(context, names, cancelled) } },
        ).onEach {
            it.isDaemon = true
            it.start()
        }

        val found = ConcurrentLinkedQueue<Found>()
        val pool = Executors.newFixedThreadPool(THREADS) { r -> Thread(r, "lan-probe").apply { isDaemon = true } }
        val done = AtomicInteger(0)
        val latch = CountDownLatch(hosts.size)
        try {
            for (host in hosts) {
                pool.execute {
                    try {
                        for ((port, protocol) in PORTS) {
                            if (cancelled()) break
                            if (isOpen(host, port)) identify(host, port, protocol)?.let { found += it }
                        }
                    } finally {
                        progress(done.incrementAndGet() * 100 / hosts.size, 100)
                        latch.countDown()
                    }
                }
            }
            latch.await(MAX_WAIT_MINUTES, TimeUnit.MINUTES)
        } finally {
            pool.shutdownNow()
        }
        nameThreads.forEach { it.join(TimeUnit.SECONDS.toMillis(15)) }
        return found
            .map { it.copy(name = names[it.address]) }
            .sortedWith(compareBy<Found>({ SubnetMath.toLong(it.address) ?: 0L }, { it.port }))
    }

    /** What an open port really is. Null when it is not a file server, for example a plain web page. */
    private fun identify(host: String, port: Int, protocol: Protocol): Found? = when (protocol) {
        Protocol.SMB -> Found(host, port, protocol)
        Protocol.FTP -> if (banner(host, port)?.startsWith("220") == true) Found(host, port, protocol) else null
        Protocol.SFTP -> if (banner(host, port)?.startsWith("SSH-") == true) Found(host, port, protocol) else null
        else -> {
            val tls = port in TLS_PORTS
            if (isWebDav(host, port, tls)) Found(host, port, Protocol.WEBDAV, tls = tls) else null
        }
    }

    /** The first bytes a server sends on connecting (FTP and SSH say who they are at once). */
    private fun banner(host: String, port: Int): String? = try {
        openSocket(host, port, IDENTIFY_TIMEOUT_MS).use { socket ->
            val buffer = ByteArray(256)
            val n = socket.getInputStream().read(buffer)
            if (n > 0) String(buffer, 0, n, Charsets.ISO_8859_1) else null
        }
    } catch (e: Exception) {
        null
    }

    /** WebDAV answers OPTIONS with a DAV header, or lists PROPFIND among its methods. */
    private fun isWebDav(host: String, port: Int, tls: Boolean): Boolean = try {
        val raw = openSocket(host, port, IDENTIFY_TIMEOUT_MS)
        val socket: Socket = if (tls) {
            try {
                val ctx = SSLContext.getInstance("TLS")
                ctx.init(null, anyCertificate, null)
                (ctx.socketFactory.createSocket(raw, host, port, true) as SSLSocket).also { it.startHandshake() }
            } catch (e: Exception) {
                raw.close()
                throw e
            }
        } else {
            raw
        }
        socket.use {
            it.getOutputStream().apply {
                write("OPTIONS / HTTP/1.1\r\nHost: $host:$port\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                flush()
            }
            val lines = readHead(it.getInputStream())
            lines.firstOrNull()?.startsWith("HTTP/") == true && lines.any { line ->
                val l = line.lowercase()
                l.startsWith("dav:") || ((l.startsWith("allow:") || l.startsWith("public:")) && l.contains("propfind"))
            }
        }
    } catch (e: Exception) {
        false
    }

    /** The status line and headers of an HTTP answer, up to the empty line. */
    private fun readHead(input: InputStream): List<String> {
        val lines = ArrayList<String>()
        val line = StringBuilder()
        var read = 0
        while (read < 8192) {
            val c = input.read()
            if (c < 0) break
            read++
            if (c == '\n'.code) {
                val text = line.toString().trimEnd('\r')
                if (text.isEmpty()) break
                lines.add(text)
                line.clear()
            } else {
                line.append(c.toChar())
            }
        }
        return lines
    }

    private fun openSocket(host: String, port: Int, timeoutMs: Int): Socket =
        Socket().apply {
            soTimeout = timeoutMs
            connect(InetSocketAddress(host, port), timeoutMs)
        }

    private fun isOpen(host: String, port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS) }
        true
    } catch (e: Exception) {
        false
    }

    // ------------------------------------------------------------------ NetBIOS names (UDP 137)

    /** Asks every host for its NetBIOS names; a computer answers with its own name and workgroup. */
    private fun netbiosNames(hosts: List<String>, names: ConcurrentHashMap<String, String>, cancelled: () -> Boolean) {
        DatagramSocket().use { socket ->
            socket.soTimeout = 200
            hosts.forEachIndexed { i, host ->
                runCatching {
                    val q = netbiosQuery(0x4700 + (i and 0xFF))
                    socket.send(DatagramPacket(q, q.size, InetAddress.getByName(host), 137))
                }
            }
            val end = System.currentTimeMillis() + NETBIOS_MS
            val buffer = ByteArray(1500)
            while (System.currentTimeMillis() < end && !cancelled()) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val name = netbiosHostname(packet.data, packet.length) ?: continue
                packet.address?.hostAddress?.let { names.putIfAbsent(it, name) }
            }
        }
    }

    /** The NBSTAT question for all names ("*") of one host. */
    private fun netbiosQuery(txId: Int): ByteArray {
        val b = ByteArray(50)
        b[0] = (txId ushr 8).toByte()
        b[1] = txId.toByte()
        b[5] = 1
        b[12] = 0x20
        val name = ByteArray(16).also { it[0] = '*'.code.toByte() }
        for (i in 0 until 16) {
            val c = name[i].toInt() and 0xFF
            b[13 + i * 2] = ('A'.code + (c ushr 4)).toByte()
            b[14 + i * 2] = ('A'.code + (c and 0x0F)).toByte()
        }
        b[46] = 0
        b[47] = 0x21
        b[49] = 0x01
        return b
    }

    /** The computer's own name from a NetBIOS status answer (its unique name, else its server name), or null. */
    private fun netbiosHostname(data: ByteArray, length: Int): String? {
        fun u8(i: Int) = data[i].toInt() and 0xFF
        fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
        if (length < 24) return null
        if ((u16(2) and 0x8000) == 0) return null
        if (u16(6) < 1) return null
        var p = 12
        while (p < length) {
            val len = u8(p)
            if (len == 0) {
                p += 1
                break
            }
            if ((len and 0xC0) == 0xC0) {
                p += 2
                break
            }
            p += 1 + len
        }
        if (p + 10 > length || u16(p) != 0x21) return null
        p += 10
        if (p >= length) return null
        val count = u8(p)
        p += 1
        var server: String? = null
        for (i in 0 until count) {
            if (p + 18 > length) break
            val name = String(data, p, 15, Charsets.ISO_8859_1).trimEnd(' ', '\u0000')
            val suffix = u8(p + 15)
            val group = (u16(p + 16) and 0x8000) != 0
            p += 18
            if (!group && suffix == 0x00) return name
            if (!group && suffix == 0x20 && server == null) server = name
        }
        return server
    }

    // ------------------------------------------------------------------ mDNS names

    /** Listens for the file-server services that devices announce on the Wi-Fi, and names their addresses. */
    private fun mdnsNames(context: Context, names: ConcurrentHashMap<String, String>, cancelled: () -> Boolean) {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return
        val queue = LinkedBlockingQueue<NsdServiceInfo>()
        val listeners = ArrayList<NsdManager.DiscoveryListener>()
        for (type in MDNS_TYPES) {
            val listener = object : NsdManager.DiscoveryListener {
                override fun onServiceFound(info: NsdServiceInfo) {
                    queue.offer(info)
                }

                override fun onServiceLost(info: NsdServiceInfo) {}
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            }
            if (runCatching { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, listener) }.isSuccess) {
                listeners.add(listener)
            }
        }
        try {
            val end = System.currentTimeMillis() + MDNS_MS
            while (System.currentTimeMillis() < end && !cancelled()) {
                val info = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                val resolved = resolveBlocking(nsd, info) ?: continue
                @Suppress("DEPRECATION")
                val ip = (resolved.host as? Inet4Address)?.hostAddress ?: continue
                resolved.serviceName?.takeIf { it.isNotBlank() }?.let { names.putIfAbsent(ip, it) }
            }
        } finally {
            listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } }
        }
    }

    /** NsdManager resolves one service at a time, so each one is waited for before the next. */
    @Suppress("DEPRECATION")
    private fun resolveBlocking(nsd: NsdManager, info: NsdServiceInfo): NsdServiceInfo? {
        val latch = CountDownLatch(1)
        var result: NsdServiceInfo? = null
        return try {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    latch.countDown()
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    result = serviceInfo
                    latch.countDown()
                }
            })
            latch.await(4, TimeUnit.SECONDS)
            result
        } catch (e: Exception) {
            null
        }
    }

    private fun isPrivate(ip: String): Boolean =
        ip.startsWith("10.") ||
            ip.startsWith("192.168.") ||
            (ip.startsWith("172.") && (ip.split('.')[1].toIntOrNull() ?: 0) in 16..31)
}
