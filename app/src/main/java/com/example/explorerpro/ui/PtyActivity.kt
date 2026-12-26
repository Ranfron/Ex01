// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityPtyBinding
import com.example.explorerpro.fs.Volumes
import com.termux.terminal.TerminalSession
import com.termux.terminal.TerminalSessionClient
import com.termux.view.TerminalView
import com.termux.view.TerminalViewClient
import java.io.File
import java.lang.reflect.Proxy

/**
 * A real terminal: the system shell on a pseudo terminal, drawn by Termux's terminal view (Apache 2.0), so editors,
 * pagers, Ctrl+C and colours work. It runs as ExplorerPro, never as root.
 */
class PtyActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_FOLDER = "folder"

        fun start(context: Context, folder: String) {
            context.startActivity(Intent(context, PtyActivity::class.java).putExtra(EXTRA_FOLDER, folder))
        }
    }

    private lateinit var binding: ActivityPtyBinding
    private lateinit var terminal: TerminalView
    private var session: TerminalSession? = null
    private var ctrl = false
    private var ctrlKey: Button? = null
    private var textPx = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityPtyBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // the keyboard must push the terminal up, not cover its last lines
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val area = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(area.left, area.top, area.right, area.bottom)
            insets
        }
        binding.toolbar.setNavigationOnClickListener { finish() }

        terminal = TerminalView(this, null)
        terminal.setTerminalViewClient(client(TerminalViewClient::class.java) { name, args -> onView(name, args) })
        textPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics).toInt()
        terminal.setTextSize(textPx)
        terminal.isFocusable = true
        terminal.isFocusableInTouchMode = true
        binding.holder.addView(
            terminal,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        val folder = intent.getStringExtra(EXTRA_FOLDER)?.takeIf { File(it).isDirectory } ?: Volumes.primaryRoot().path
        val environment = arrayOf(
            "TERM=xterm-256color",
            "HOME=" + filesDir.path,
            "TMPDIR=" + cacheDir.path,
            "PATH=" + (System.getenv("PATH") ?: "/system/bin"),
            "ANDROID_ROOT=" + (System.getenv("ANDROID_ROOT") ?: "/system"),
            "ANDROID_DATA=" + (System.getenv("ANDROID_DATA") ?: "/data"),
            "LANG=en_US.UTF-8"
        )
        val shell = TerminalSession(
            "/system/bin/sh", folder, arrayOf("sh"), environment, 2000,
            client(TerminalSessionClient::class.java) { name, args -> onSession(name, args) }
        )
        session = shell
        terminal.attachSession(shell)
        terminal.requestFocus()
        addKeys()
    }

    override fun onDestroy() {
        session?.finishIfRunning()
        super.onDestroy()
    }

    /**
     * The library's two callback interfaces, answered by method name. Anything not named gets the neutral value
     * for its return type.
     */
    private fun <T> client(type: Class<T>, handle: (String, Array<out Any?>) -> Any?): T =
        type.cast(
            Proxy.newProxyInstance(type.classLoader, arrayOf<Class<*>>(type)) { self, method, args ->
                val values: Array<out Any?> = args ?: emptyArray<Any?>()
                when (method.name) {
                    "hashCode" -> System.identityHashCode(self)
                    "equals" -> self === values.getOrNull(0)
                    "toString" -> type.simpleName
                    else -> {
                        val answer = handle(method.name, values)
                        if (answer == null || answer === Unit) neutral(method.returnType) else answer
                    }
                }
            }
        )!!

    private fun neutral(type: Class<*>): Any? = when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 1.0f
        else -> null
    }

    private fun onView(name: String, args: Array<out Any?>): Any? = when (name) {
        "onScale" -> zoom(args[0] as Float)
        "onSingleTapUp" -> showKeyboard()
        "readControlKey" -> ctrl
        "isTerminalViewSelected" -> true
        "onCodePoint" -> {
            // Ctrl is for one key only
            if (ctrl) terminal.post { setCtrl(false) }
            false
        }
        else -> null
    }

    private fun onSession(name: String, args: Array<out Any?>): Any? {
        when (name) {
            "onTextChanged" -> terminal.onScreenUpdated()
            "onSessionFinished" -> {
                Toast.makeText(this, R.string.term_ended, Toast.LENGTH_SHORT).show()
                finish()
            }
            "onCopyTextToClipboard" -> args.getOrNull(1)?.let {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("terminal", it.toString()))
            }
            "onPasteTextFromClipboard" -> paste()
        }
        return null
    }

    private fun zoom(scale: Float): Float {
        if (scale in 0.9f..1.1f) return scale
        val step = if (scale > 1f) 2 else -2
        val density = resources.displayMetrics.density
        textPx = (textPx + step).coerceIn((8 * density).toInt(), (32 * density).toInt())
        terminal.setTextSize(textPx)
        return 1.0f
    }

    private fun showKeyboard() {
        terminal.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(terminal, 0)
    }

    private fun paste() {
        val clip = getSystemService(ClipboardManager::class.java).primaryClip
        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        if (!text.isNullOrEmpty()) session?.write(text)
    }

    private fun setCtrl(on: Boolean) {
        ctrl = on
        ctrlKey?.alpha = if (on) 1f else 0.6f
    }

    private fun press(code: Int) {
        terminal.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        terminal.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    /** The keys a phone keyboard does not have. */
    private fun addKeys() {
        fun key(label: String, action: () -> Unit): Button {
            val button = Button(this, null, android.R.attr.borderlessButtonStyle)
            button.text = label
            button.isAllCaps = false
            button.minWidth = 0
            button.minimumWidth = (48 * resources.displayMetrics.density).toInt()
            button.setOnClickListener { action() }
            binding.keys.addView(button)
            return button
        }
        key("ESC") { session?.write("\u001b") }
        key("TAB") { session?.write("\t") }
        ctrlKey = key("CTRL") { setCtrl(!ctrl) }
        key("↑") { press(KeyEvent.KEYCODE_DPAD_UP) }
        key("↓") { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        key("←") { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        key("→") { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
        for (c in listOf("/", "-", "|")) key(c) { session?.write(c) }
        key(getString(R.string.term_paste)) { paste() }
        setCtrl(false)
    }
}
