package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.MenuItem
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityEditorBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A small text editor for notes, configs and source files (UTF-8, up to 5 MB). */
class EditorActivity : AppCompatActivity() {

    companion object {
        const val MAX_BYTES = 5L * 1024L * 1024L
        private const val EXTRA_PATH = "path"

        fun start(context: Context, file: File) {
            context.startActivity(Intent(context, EditorActivity::class.java).putExtra(EXTRA_PATH, file.path))
        }
    }

    private lateinit var binding: ActivityEditorBinding
    private lateinit var file: File
    private var loaded = false
    private var dirty = false
    private var textSizeSp = 13f

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra(EXTRA_PATH)
        if (path == null) {
            finish()
            return
        }
        file = File(path)
        binding = ActivityEditorBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.applySystemBarAndKeyboardPadding()

        binding.toolbar.title = file.name
        binding.toolbar.inflateMenu(R.menu.menu_editor)
        binding.toolbar.setNavigationOnClickListener { confirmExit() }
        binding.toolbar.setOnMenuItemClickListener { onMenuItem(it) }

        binding.etEditor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
            }

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
            }

            override fun afterTextChanged(s: Editable?) {
                if (loaded) dirty = true
            }
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                confirmExit()
            }
        })

        load()
    }

    private fun load() {
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                try {
                    file.readText()
                } catch (e: Exception) {
                    null
                }
            }
            if (text == null) {
                Toast.makeText(this@EditorActivity, R.string.cannot_open, Toast.LENGTH_SHORT).show()
                finish()
                return@launch
            }
            binding.etEditor.setText(text)
            loaded = true
            dirty = false
        }
    }

    private fun save(afterSave: (() -> Unit)?) {
        val text = binding.etEditor.text.toString()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    file.writeText(text)
                    true
                } catch (e: Exception) {
                    false
                }
            }
            if (ok) {
                dirty = false
                Toast.makeText(this@EditorActivity, R.string.saved, Toast.LENGTH_SHORT).show()
                afterSave?.invoke()
            } else {
                Toast.makeText(this@EditorActivity, R.string.save_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun confirmExit() {
        if (!dirty) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.unsaved_title)
            .setMessage(R.string.unsaved_message)
            .setPositiveButton(R.string.save) { _, _ -> save { finish() } }
            .setNegativeButton(R.string.discard) { _, _ -> finish() }
            .setNeutralButton(R.string.cancel, null)
            .show()
    }

    private fun onMenuItem(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.actSave -> save(null)
            R.id.actWrap -> {
                item.isChecked = !item.isChecked
                binding.etEditor.setHorizontallyScrolling(!item.isChecked)
            }
            R.id.actBigger -> setTextSize(textSizeSp + 1f)
            R.id.actSmaller -> setTextSize(textSizeSp - 1f)
            else -> return false
        }
        return true
    }

    private fun setTextSize(sp: Float) {
        textSizeSp = sp.coerceIn(8f, 32f)
        binding.etEditor.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
    }
}
