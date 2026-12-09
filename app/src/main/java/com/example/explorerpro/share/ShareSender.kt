// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.share

import com.example.explorerpro.transfer.Ctl
import com.example.explorerpro.transfer.CountingInput
import com.example.explorerpro.transfer.FatalJobError
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.IOException
import java.io.InputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Sends one file to a nearby phone. It runs inside a transfer job, so it is shown in Transfers and retried.
 * The PIN is checked first with a small request, so a wrong PIN never costs a whole file upload.
 */
object ShareSender {

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.MINUTES)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun send(device: Device, pin: String, name: String, size: Long, open: () -> InputStream, ctl: Ctl): String {
        // The upload needs a Content-Length, so a file of unknown size cannot be sent.
        if (size < 0) throw FatalJobError("The size of $name is unknown, so it cannot be sent")
        ctl.restart()
        ctl.file(name)
        ctl.setTotal(size)
        checkPin(device, pin)

        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()

            override fun contentLength(): Long = size

            override fun writeTo(sink: BufferedSink) {
                open().use { input -> sink.writeAll(CountingInput(input, ctl).source()) }
            }
        }
        val request = Request.Builder()
            .url("http://${device.host}:${device.port}/upload")
            .header("X-Share-Pin", pin)
            .header("X-File-Name", URLEncoder.encode(name, "UTF-8"))
            .post(body)
            .build()
        http.newCall(request).execute().use { response ->
            when (response.code) {
                403 -> throw FatalJobError("${device.name} rejected the PIN")
                429 -> throw FatalJobError("${device.name} blocked this phone for a few minutes after wrong PINs")
                507 -> throw FatalJobError("${device.name} has no free space for this file")
                else -> if (!response.isSuccessful) throw IOException("Sending failed: HTTP ${response.code}")
            }
            ctl.fileDone()
            return "Sent to ${device.name}"
        }
    }

    private fun checkPin(device: Device, pin: String) {
        val request = Request.Builder()
            .url("http://${device.host}:${device.port}/check")
            .header("X-Share-Pin", pin)
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            when (response.code) {
                200 -> Unit
                403 -> throw FatalJobError("${device.name} rejected the PIN")
                429 -> throw FatalJobError("${device.name} blocked this phone for a few minutes after wrong PINs")
                else -> throw IOException("Could not reach ${device.name}: HTTP ${response.code}")
            }
        }
    }
}
