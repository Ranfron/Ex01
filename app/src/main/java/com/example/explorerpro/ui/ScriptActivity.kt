// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityScriptBinding
import com.example.explorerpro.fs.TrashBin
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.fs.script.LuaRunner
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Write and run a small Lua script on the files of the current folder (see [LuaRunner] for what it may do). */
class ScriptActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_FOLDER = "folder"
        private const val PREFS = "scripts"
        private const val KEY_LAST = "last"
        private const val MAX_OUTPUT = 60_000

        private val EXAMPLES = listOf(
            "-- Files over 100 MB in this folder\n" +
                "for _, f in ipairs(fs.list(\".\")) do\n" +
                "  if not f.isdir and f.size > 100 * 1024 * 1024 then\n" +
                "    print(f.name, math.floor(f.size / 1048576) .. \" MB\")\n" +
                "  end\n" +
                "end\n",
            "-- Move the JPG pictures of this folder into \"sorted\"\n" +
                "fs.mkdir(\"sorted\")\n" +
                "for _, f in ipairs(fs.list(\".\")) do\n" +
                "  if not f.isdir and f.name:lower():match(\"%.jpg$\") then\n" +
                "    fs.move(f.path, \"sorted\")\n" +
                "  end\n" +
                "end\n",
            "-- How many files of each kind\n" +
                "local count = {}\n" +
                "for _, f in ipairs(fs.list(\".\")) do\n" +
                "  if not f.isdir then\n" +
                "    local ext = f.name:match(\"%.([^%.]+)$\") or \"none\"\n" +
                "    count[ext] = (count[ext] or 0) + 1\n" +
                "  end\n" +
                "end\n" +
                "for ext, n in pairs(count) do print(ext, n) end\n"
        )

        fun start(context: Context, folder: String) {
            context.startActivity(Intent(context, ScriptActivity::class.java).putExtra(EXTRA_FOLDER, folder))
        }
    }

    private lateinit var binding: ActivityScriptBinding
    private var runner: LuaRunner? = null
    private var job: Job? = null
    private val output = StringBuilder()
    private var redraw = false
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityScriptBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarPadding()
        binding.toolbar.setNavigationOnClickListener { finish() }
        val folder = intent.getStringExtra(EXTRA_FOLDER)?.takeIf { File(it).isDirectory } ?: Volumes.primaryRoot().path
        binding.toolbar.subtitle = folder
        binding.code.setText(prefs.getString(KEY_LAST, null) ?: EXAMPLES[0])

        val examples = binding.toolbar.menu.add(R.string.script_examples)
        examples.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        examples.setOnMenuItemClickListener {
            val titles = EXAMPLES.map { it.lineSequence().first().removePrefix("-- ") }.toTypedArray()
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.script_examples)
                .setItems(titles) { _, which -> binding.code.setText(EXAMPLES[which]) }
                .show()
            true
        }
        binding.btnRun.setOnClickListener { run(folder) }
        binding.btnStop.setOnClickListener { runner?.stop() }
    }

    override fun onPause() {
        prefs.edit().putString(KEY_LAST, binding.code.text.toString()).apply()
        super.onPause()
    }

    override fun onDestroy() {
        runner?.stop()
        super.onDestroy()
    }

    private fun run(folder: String) {
        if (job?.isActive == true) return
        val code = binding.code.text.toString()
        val volumes = Volumes.list(this)
        synchronized(output) { output.clear() }
        show()
        val fresh = LuaRunner(File(folder), { line -> append(line) }, { TrashBin.moveToTrash(volumes, it) })
        runner = fresh
        binding.btnRun.isEnabled = false
        job = lifecycleScope.launch {
            val error = withContext(Dispatchers.IO) { fresh.run(code) }
            append(error ?: getString(R.string.script_done))
            binding.btnRun.isEnabled = true
        }
    }

    /** Called from the script's thread too: a chatty loop redraws a few times a second, not once per line. */
    private fun append(line: String) {
        synchronized(output) {
            output.append(line).append('\n')
            if (output.length > MAX_OUTPUT) output.delete(0, output.length - MAX_OUTPUT)
            if (redraw) return
            redraw = true
        }
        binding.output.postDelayed({ show() }, 100L)
    }

    private fun show() {
        val text = synchronized(output) {
            redraw = false
            output.toString()
        }
        binding.output.text = text
    }
}
