// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * What the person sees when the app has stopped: the reason, as text that can be copied or shared.
 *
 * It runs in its own process (":crash", see the manifest), so it still opens when the main process is already dead,
 * even when the app fails while it is starting. It uses only plain Android views and no app resources on purpose:
 * a screen that reports a crash must not be able to crash for the same reason.
 */
class CrashActivity : Activity() {

    companion object {
        const val EXTRA_TEXT = "text"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = intent?.getStringExtra(EXTRA_TEXT) ?: "No details were received."
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(pad, pad, pad, pad)
            fitsSystemWindows = true // keep clear of the status and navigation bars
        }
        root.addView(TextView(this).apply {
            text = "Explorer Pro stopped"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.BLACK)
        })
        root.addView(TextView(this).apply {
            text = "Please copy or share the text below with the developer, or take a screenshot of it. " +
                "Nothing is sent anywhere by the app itself."
            textSize = 14f
            setTextColor(0xFF444444.toInt())
            setPadding(0, (8 * d).toInt(), 0, (8 * d).toInt())
        })

        val body = TextView(this).apply {
            text = report
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.BLACK)
            setTextIsSelectable(true)
        }
        val sideways = HorizontalScrollView(this).apply { addView(body) }
        root.addView(
            ScrollView(this).apply { addView(sideways) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { action() }
        }
        val weight = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        buttons.addView(button("Copy") {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Explorer Pro crash report", report))
            Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
        }, weight)
        buttons.addView(button("Share") {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
            startActivity(Intent.createChooser(send, "Share the crash report"))
        }, weight)
        buttons.addView(button("Close") { finishAndRemoveTask() }, weight)
        root.addView(buttons)
        setContentView(root)

        // The report is on screen now: the copy kept for the next start is not needed (and would only ask again).
        runCatching { File(filesDir, "crash").deleteRecursively() }
    }
}
