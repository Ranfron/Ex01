// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.ai.AiClient
import com.example.explorerpro.ai.AiSettingsStore
import com.example.explorerpro.databinding.ActivityAiBinding
import com.example.explorerpro.fs.FileKinds
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Asks the chat service the person set up about a text file, or about anything else. Nothing is sent before Ask. */
class AiAssistantActivity : AppCompatActivity() {

    companion object {
        /** Bigger files are not read; the question is then sent without the file. */
        const val MAX_BYTES = 2L * 1024 * 1024
        private const val EXTRA_PATH = "path"

        fun start(context: Context, path: String) {
            context.startActivity(Intent(context, AiAssistantActivity::class.java).putExtra(EXTRA_PATH, path))
        }
    }

    private lateinit var b: ActivityAiBinding
    private var file: File? = null
    private var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        b = ActivityAiBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        file = intent.getStringExtra(EXTRA_PATH)?.let { File(it) }?.takeIf { it.isFile }
        b.toolbar.subtitle = file?.name
        b.notice.setText(if (attachable()) R.string.ai_notice_file else R.string.ai_notice_no_file)
        b.btnAsk.setOnClickListener { ask() }
        b.btnSettings.setOnClickListener { settings() }
    }

    override fun onDestroy() {
        job?.cancel()
        super.onDestroy()
    }

    /** Only text files are read, and only when they are small enough to send. */
    private fun attachable(): Boolean {
        val f = file ?: return false
        return FileKinds.ext(f.name) in FileKinds.textExt && f.length() <= MAX_BYTES
    }

    private fun ask() {
        val question = b.question.text.toString().trim()
        if (question.isEmpty() || job?.isActive == true) return
        val saved = AiSettingsStore.load(this)
        val key = saved.key
        if (key.isNullOrBlank()) {
            Toast.makeText(this, R.string.ai_no_key, Toast.LENGTH_LONG).show()
            settings()
            return
        }
        val text = if (attachable()) runCatching { file?.readText() }.getOrNull() else null
        val name = file?.name
        b.progress.showIf(true)
        b.btnAsk.isEnabled = false
        job = lifecycleScope.launch {
            val answer = try {
                withContext(Dispatchers.IO) {
                    AiClient.ask(saved.base, key, saved.model, question, name, text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                getString(R.string.ai_failed, e.message ?: e.javaClass.simpleName)
            }
            b.answer.text = answer
            b.progress.showIf(false)
            b.btnAsk.isEnabled = true
        }
    }

    private fun settings() {
        val saved = AiSettingsStore.load(this)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val base = EditText(this).apply {
            setText(saved.base)
            hint = getString(R.string.ai_base)
            isSingleLine = true
        }
        val model = EditText(this).apply {
            setText(saved.model)
            hint = getString(R.string.ai_model)
            isSingleLine = true
        }
        val key = EditText(this).apply {
            hint = getString(if (saved.key == null) R.string.ai_key else R.string.ai_key_saved)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(base)
        box.addView(model)
        box.addView(key)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ai_settings)
            .setView(box)
            .setPositiveButton(R.string.ok) { _, _ ->
                val address = base.text.toString().trim()
                if (AiClient.allowedBase(address)) {
                    AiSettingsStore.save(this, address, model.text.toString(), key.text.toString())
                } else {
                    Toast.makeText(this, R.string.ai_bad_base, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
