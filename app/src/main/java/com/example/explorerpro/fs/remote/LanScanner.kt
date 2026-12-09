// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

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

    /** A host with an open port that suggests a service. */
    data class Found(val address: String, val port: Int, val protocol: Protocol)

    /** SMB, SFTP, and the web ports where WebDAV usually runs (Nextcloud, Synology, QNAP and similar). */
    private val PORTS = listOf(
        445 to Protocol.SMB,
        22 to Protocol.SFTP,
        5000 to Protocol.WEBDAV,
        5001 to Protocol.WEBDAV,
        8080 to Protocol.WEBDAV,
        80 to Protocol.WEBDAV,
        443 to Protocol.WEBDAV
    )
    private const val CONNECT_TIMEOUT_MS = 350
    private const val THREADS = 48
    private const val MAX_WAIT_MINUTES = 2L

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
     * Probes every host on the local network. [progress] receives the percentage of hosts done (0 to 100).
     * [cancelled] is asked before each probe; when it returns true the scan stops early.
     */
    fun scan(progress: (Int, Int) -> Unit, cancelled: () -> Boolean): List<Found> {
        val (self, prefix) = localNetwork() ?: return emptyList()
        val hosts = SubnetMath.hostsAround(self, prefix)
        val pool = Executors.newFixedThreadPool(THREADS) { r -> Thread(r, "lan-probe").apply { isDaemon = true } }
        val found = ConcurrentLinkedQueue<Found>()
        val done = AtomicInteger(0)
        val latch = CountDownLatch(hosts.size)
        try {
            for (host in hosts) {
                pool.execute {
                    try {
                        for ((port, protocol) in PORTS) {
                            if (cancelled()) break
                            if (isOpen(host, port)) found += Found(host, port, protocol)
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
        return found.sortedWith(compareBy<Found>({ SubnetMath.toLong(it.address) ?: 0L }, { it.port }))
    }

    private fun isOpen(host: String, port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS) }
        true
    } catch (e: Exception) {
        false
    }

    private fun isPrivate(ip: String): Boolean =
        ip.startsWith("10.") ||
            ip.startsWith("192.168.") ||
            (ip.startsWith("172.") && (ip.split('.')[1].toIntOrNull() ?: 0) in 16..31)
}
