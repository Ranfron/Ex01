// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.remote

import java.io.EOFException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/**
 * Turns what the network libraries throw ("java.net.UnknownHostException: nas.local", "ETIMEDOUT", "STATUS_LOGON_FAILURE",
 * "Exhausted available authentication methods") into a problem a person can act on. The libraries wrap each other's
 * exceptions, so the whole chain of causes is looked at, from the outside in.
 */
object NetErrors {

    enum class Problem { UNKNOWN_HOST, TIMEOUT, REFUSED, UNREACHABLE, TLS, LOGIN, RESET, OTHER }

    fun classify(e: Throwable): Problem {
        var cur: Throwable? = e
        var depth = 0
        while (cur != null && depth++ < 8) {
            val msg = (cur.message ?: "").lowercase()
            val name = cur.javaClass.name
            val found = when {
                cur is UnknownHostException || "unable to resolve host" in msg || "unknownhost" in name.lowercase() -> Problem.UNKNOWN_HOST
                // some phones report a cut connection as an SSLException: that is a network problem, not a certificate problem
                (cur is SSLException && cutWords.none { it in msg }) || cur is CertificateException ||
                    "certificate" in msg && "not trusted" in msg -> Problem.TLS
                isLogin(name, msg) -> Problem.LOGIN
                cur is SocketTimeoutException || cur is java.util.concurrent.TimeoutException ||
                    name.endsWith("ConnectTimeoutException") || "timed out" in msg || "etimedout" in msg -> Problem.TIMEOUT
                "econnrefused" in msg || "connection refused" in msg -> Problem.REFUSED
                cur is NoRouteToHostException || "network is unreachable" in msg || "enetunreach" in msg || "no route to host" in msg ||
                    "ehostunreach" in msg -> Problem.UNREACHABLE
                cur is ConnectException && "failed to connect" in msg -> Problem.UNREACHABLE
                "connection reset" in msg || "broken pipe" in msg || "econnreset" in msg || "epipe" in msg ||
                    cur is EOFException || "unexpected end of stream" in msg || "connection closed" in msg ||
                    "server closed the connection" in msg || (cur is SocketException && "socket closed" in msg) -> Problem.RESET
                else -> null
            }
            if (found != null) return found
            cur = cur.cause
        }
        return Problem.OTHER
    }

    private val cutWords = listOf("reset", "timed out", "broken pipe", "closed", "refused", "unreachable", "eof")

    private fun isLogin(name: String, msg: String): Boolean =
        "login failed" in msg || "logon_failure" in msg || "logon failure" in msg || "wrong password" in msg ||
            "exhausted available authentication" in msg || "userauthexception" in name.lowercase() ||
            "authentication failed" in msg || "auth fail" in msg || "access_denied" in msg && "logon" in msg ||
            Regex("\\b(401|530)\\b").containsMatchIn(msg) && ("unauthorized" in msg || "not logged in" in msg || "login" in msg || "http 401" in msg)

    /** The host name that could not be found, when the message names it (a plain name, or `Unable to resolve host "name"`). */
    fun hostOf(e: Throwable): String? {
        var cur: Throwable? = e
        var depth = 0
        while (cur != null && depth++ < 8) {
            if (cur is UnknownHostException || "unable to resolve host" in (cur.message ?: "").lowercase()) {
                val m = cur.message ?: return null
                Regex("\"([^\"]+)\"").find(m)?.let { return it.groupValues[1] }
                val plain = m.substringBefore(':').trim()
                return plain.takeIf { it.isNotEmpty() && ' ' !in it }
            }
            cur = cur.cause
        }
        return null
    }

    /** The detail that is always kept next to the plain sentence: what was actually thrown. */
    fun technical(e: Throwable): String {
        var cur: Throwable = e
        var depth = 0
        while (cur.cause != null && cur.cause !== cur && depth++ < 8) cur = cur.cause!!
        val last = cur
        return last.javaClass.simpleName + (last.message?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: "")
    }

    /** An English sentence, for the places that have no screen to translate for (the transfer queue, the backup log). */
    fun english(e: Throwable): String {
        val sentence = when (classify(e)) {
            Problem.UNKNOWN_HOST -> "Cannot find the server" + (hostOf(e)?.let { " ($it)" } ?: "") + ". Check the address, and that this phone is online."
            Problem.TIMEOUT -> "The server did not answer in time. It may be switched off, out of Wi-Fi range or blocked by a firewall."
            Problem.REFUSED -> "The server refused the connection. Check the port number and that the service is running."
            Problem.UNREACHABLE -> "The server cannot be reached. Check the Wi-Fi or mobile data connection."
            Problem.TLS -> "The secure connection failed: the server's certificate is not trusted or does not match the address."
            Problem.LOGIN -> "Login failed. Check the user name and the password."
            Problem.RESET -> "The connection was cut off. Try again."
            Problem.OTHER -> return e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
        }
        return sentence
    }
}
