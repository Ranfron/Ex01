// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.share

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper

/** A phone running ExplorerPro that is receiving, found on the same Wi-Fi. */
data class Device(val name: String, val host: String, val port: Int)

/**
 * Finds other ExplorerPro phones on the same Wi-Fi, and lets them find this one.
 * It uses the system's own service discovery (mDNS through NsdManager), so no extra library is needed.
 * The design follows FreeFile's LAN share (MIT licence). The code here is written for ExplorerPro.
 */
class NearbyDiscovery(context: Context, private val onChange: () -> Unit) {

    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val main = Handler(Looper.getMainLooper())

    /** Guarded by `synchronized(this)`. Keyed by service name. */
    private val found = LinkedHashMap<String, Device>()
    private val waiting = mutableListOf<NsdServiceInfo>()
    private var resolving = false

    @Volatile
    private var ownName: String? = null
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null

    /** Announces this phone as a receiver on [port]. The system may rename it if the name is taken. */
    fun advertise(port: Int, displayName: String) {
        stopAdvertising()
        val info = NsdServiceInfo().apply {
            serviceName = displayName.take(60)
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                ownName = serviceInfo.serviceName
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                ownName = null
                registration = null
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                ownName = null
            }

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registration = listener
        nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stopAdvertising() {
        registration?.let { runCatching { nsd.unregisterService(it) } }
        registration = null
        ownName = null
    }

    /** Starts looking for other phones. Results arrive through [onChange], on the main thread. */
    fun discover() {
        if (discovery != null) return
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}

            override fun onDiscoveryStopped(serviceType: String) {}

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                discovery = null
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}

            override fun onServiceFound(service: NsdServiceInfo) {
                // Some Android versions prefix the type with a dot, so match the part that matters.
                if (service.serviceType.contains(TYPE_NAME) && service.serviceName != ownName) enqueue(service)
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                synchronized(this@NearbyDiscovery) { found.remove(service.serviceName) }
                notifyChanged()
            }
        }
        discovery = listener
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    /** Stops advertising and discovery, and forgets the phones found. */
    fun stop() {
        stopAdvertising()
        discovery?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discovery = null
        synchronized(this) {
            found.clear()
            waiting.clear()
            resolving = false
        }
        notifyChanged()
    }

    fun devices(): List<Device> = synchronized(this) { found.values.toList() }

    private fun enqueue(service: NsdServiceInfo) {
        synchronized(this) { waiting += service }
        resolveNext()
    }

    /** Android resolves one service at a time, so the rest wait their turn here. */
    private fun resolveNext() {
        val next = synchronized(this) {
            if (resolving || waiting.isEmpty()) return
            resolving = true
            waiting.removeAt(0)
        }
        resolve(next)
    }

    @Suppress("DEPRECATION") // resolveService is deprecated from Android 14; it still works on every version we support
    private fun resolve(service: NsdServiceInfo) {
        nsd.resolveService(service, object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = finished()

            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                val host = serviceInfo.host?.hostAddress
                if (host != null && serviceInfo.serviceName != ownName) {
                    synchronized(this@NearbyDiscovery) {
                        found[serviceInfo.serviceName] = Device(serviceInfo.serviceName, host, serviceInfo.port)
                    }
                    notifyChanged()
                }
                finished()
            }
        })
    }

    private fun finished() {
        synchronized(this) { resolving = false }
        resolveNext()
    }

    private fun notifyChanged() {
        main.post { onChange() }
    }

    companion object {
        const val SERVICE_TYPE = "_explorerpro._tcp."
        private const val TYPE_NAME = "_explorerpro._tcp"
    }
}
