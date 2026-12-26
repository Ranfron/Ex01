// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.PasswordAuthenticator
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest

/**
 * The phone as an SFTP server (Apache MINA SSHD): encrypted, unlike FTP. The password is the PIN on screen (any user
 * name), only devices of the local network are let in, and [root] is the top of what they see. SFTP is offered only
 * when uploads are allowed, because it gives read and write access. No shell and no port forwarding.
 */
class SftpHostServer(private val root: File, private val pin: String, private val hostKey: File) {

    private var server: SshServer? = null
    private val wrong = HashMap<String, Int>()
    private val blockedUntil = HashMap<String, Long>()

    /** Starts on the first free port from [port] on and returns it. */
    fun start(port: Int): Int {
        // the library expects a home folder, which Android does not set
        if (System.getProperty("user.home").isNullOrEmpty()) {
            System.setProperty("user.home", hostKey.parentFile?.path ?: "/")
        }
        var last: Throwable? = null
        for (candidate in port until port + 10) {
            var sshd: SshServer? = null
            try {
                sshd = SshServer.setUpDefaultServer()
                sshd.port = candidate
                sshd.keyPairProvider = SimpleGeneratorHostKeyProvider(hostKey.toPath())
                sshd.subsystemFactories = listOf(SftpSubsystemFactory())
                sshd.fileSystemFactory = VirtualFileSystemFactory(root.toPath())
                sshd.passwordAuthenticator = PasswordAuthenticator { _, password, session ->
                    accept((session.remoteAddress as? InetSocketAddress)?.address, password)
                }
                sshd.start()
                server = sshd
                return candidate
            } catch (e: Throwable) {
                // also a missing class of the library on some phone: the SFTP server fails, the app stays up
                last = e
                runCatching { sshd?.stop(true) }
            }
        }
        throw IOException("SFTP could not start: " + (last?.message ?: "no free port"))
    }

    fun stop() {
        runCatching { server?.stop(true) }
        server = null
    }

    /** Five wrong PINs from one device close the door to it for a minute. */
    @Synchronized
    private fun accept(from: InetAddress?, password: String): Boolean {
        if (from == null || !isLocal(from)) return false
        val who = from.hostAddress ?: return false
        val now = System.currentTimeMillis()
        if (now < (blockedUntil[who] ?: 0L)) return false
        if (MessageDigest.isEqual(password.toByteArray(), pin.toByteArray())) {
            wrong.remove(who)
            return true
        }
        val count = (wrong[who] ?: 0) + 1
        if (count >= 5) {
            blockedUntil[who] = now + 60_000L
            wrong.remove(who)
        } else {
            wrong[who] = count
        }
        return false
    }

    private fun isLocal(address: InetAddress): Boolean =
        address.isSiteLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress
}
