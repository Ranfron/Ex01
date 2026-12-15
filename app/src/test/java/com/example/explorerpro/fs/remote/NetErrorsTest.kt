package com.example.explorerpro.fs.remote

import com.example.explorerpro.fs.remote.NetErrors.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException

class NetErrorsTest {

    private fun kind(e: Throwable) = NetErrors.classify(e)

    @Test
    fun unknownHost() {
        assertEquals(Problem.UNKNOWN_HOST, kind(UnknownHostException("nas.local")))
        assertEquals(Problem.UNKNOWN_HOST, kind(IOException("Unable to resolve host \"ftp.example.com\": No address associated with hostname")))
    }

    @Test
    fun hostNameIsTakenOutOfTheMessage() {
        assertEquals("nas.local", NetErrors.hostOf(UnknownHostException("nas.local")))
        assertEquals("ftp.example.com", NetErrors.hostOf(UnknownHostException("Unable to resolve host \"ftp.example.com\": No address associated with hostname")))
        assertEquals("nas.local", NetErrors.hostOf(RuntimeException("wrapped", UnknownHostException("nas.local"))))
        assertNull(NetErrors.hostOf(IOException("something else")))
        assertNull(NetErrors.hostOf(UnknownHostException("")))
    }

    @Test
    fun timeouts() {
        assertEquals(Problem.TIMEOUT, kind(SocketTimeoutException("Read timed out")))
        assertEquals(Problem.TIMEOUT, kind(ConnectException("failed to connect to /192.168.1.5 (port 21) from /:: (port 4242) after 15000ms: connect failed: ETIMEDOUT (Connection timed out)")))
        assertEquals(Problem.TIMEOUT, kind(java.util.concurrent.TimeoutException("deadline")))
    }

    @Test
    fun refusedUnreachableAndReset() {
        assertEquals(Problem.REFUSED, kind(ConnectException("failed to connect to /192.168.1.5 (port 22): connect failed: ECONNREFUSED (Connection refused)")))
        assertEquals(Problem.UNREACHABLE, kind(NoRouteToHostException("No route to host")))
        assertEquals(Problem.UNREACHABLE, kind(SocketException("Network is unreachable")))
        assertEquals(Problem.UNREACHABLE, kind(ConnectException("failed to connect to /10.0.0.9 (port 445): connect failed: ENETUNREACH (Network is unreachable)")))
        assertEquals(Problem.RESET, kind(SocketException("Connection reset")))
        assertEquals(Problem.RESET, kind(SocketException("Broken pipe")))
        assertEquals(Problem.RESET, kind(EOFException()))
        assertEquals(Problem.RESET, kind(IOException("The server closed the connection")))
    }

    @Test
    fun secureConnectionProblems() {
        assertEquals(Problem.TLS, kind(SSLHandshakeException("PKIX path building failed")))
        assertEquals(Problem.TLS, kind(CertificateException("Trust anchor for certification path not found.")))
    }

    @Test
    fun aCutConnectionReportedAsSslExceptionIsNotACertificateProblem() {
        assertEquals(Problem.RESET, kind(javax.net.ssl.SSLException("Read error: ssl=0x1: I/O error during system call, Connection reset by peer")))
        assertEquals(Problem.TIMEOUT, kind(javax.net.ssl.SSLException("Read timed out")))
        assertEquals(Problem.TLS, kind(javax.net.ssl.SSLException("Handshake failed")))
    }

    @Test
    fun loginProblemsOfEachProtocol() {
        assertEquals(Problem.LOGIN, kind(IOException("Login failed: 530 Authentication failed.")))               // our FTP source
        assertEquals(Problem.LOGIN, kind(IOException("STATUS_LOGON_FAILURE (0xc000006d): Authentication failed"))) // SMB
        assertEquals(Problem.LOGIN, kind(IOException("Exhausted available authentication methods")))             // SSH
        assertEquals(Problem.LOGIN, kind(IOException("HTTP 401 Unauthorized")))                                    // WebDAV
    }

    @Test
    fun theWholeChainOfCausesIsLookedAt() {
        val deep = RuntimeException("Transfer failed", IOException("Could not connect", UnknownHostException("nas.local")))
        assertEquals(Problem.UNKNOWN_HOST, kind(deep))
        assertEquals(Problem.TIMEOUT, kind(IllegalStateException("outer", RuntimeException("middle", SocketTimeoutException("inner")))))
    }

    @Test
    fun aCauseLoopDoesNotHang() {
        val a = RuntimeException("a")
        val b = RuntimeException("b", a)
        a.initCause(b)
        assertEquals(Problem.OTHER, kind(a))
    }

    @Test
    fun everythingElseIsOther() {
        assertEquals(Problem.OTHER, kind(IOException("No such file")))
        assertEquals(Problem.OTHER, kind(IllegalArgumentException()))
        assertEquals(Problem.OTHER, kind(IOException("Folder not found")))
    }

    @Test
    fun theEnglishSentenceIsPlainAndKeepsTheOriginalForUnknownProblems() {
        assertTrue(NetErrors.english(UnknownHostException("nas.local")).startsWith("Cannot find the server (nas.local)."))
        assertTrue(NetErrors.english(SocketTimeoutException("x")).startsWith("The server did not answer in time"))
        assertTrue(NetErrors.english(IOException("Wrong password")).startsWith("Login failed"))
        assertEquals("No such file", NetErrors.english(IOException("No such file")))
        assertEquals("IOException", NetErrors.english(IOException()))
    }

    @Test
    fun technicalNamesTheInnermostCause() {
        assertEquals("UnknownHostException: nas.local", NetErrors.technical(RuntimeException("outer", UnknownHostException("nas.local"))))
        assertEquals("IOException", NetErrors.technical(IOException()))
    }
}
