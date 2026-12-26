// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.Telephony
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityPersonalBinding
import com.example.explorerpro.fs.Volumes
import com.example.explorerpro.personal.CallLogBackup
import com.example.explorerpro.personal.ContactsBackup
import com.example.explorerpro.personal.SmsBackup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Contacts, call log and text messages: backup to files in "ExplorerPro/PersonalBackup", and restore from them. Nothing
 * leaves the phone. Each action asks for its permissions first. Restoring messages needs ExplorerPro to be the default
 * SMS app for a while; afterwards the previous app can be set back.
 */
class PersonalDataActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "personal"
        private const val KEY_PREVIOUS_SMS = "previous_sms"
        private const val KEY_SWITCHED = "switched_sms"

        fun start(context: Context) {
            context.startActivity(Intent(context, PersonalDataActivity::class.java))
        }
    }

    private lateinit var b: ActivityPersonalBinding
    private var waiting: (() -> Unit)? = null
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val folder by lazy { File(Volumes.primaryRoot(), "ExplorerPro/PersonalBackup") }

    private val permissionResult = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        val action = waiting
        waiting = null
        if (granted.values.all { it }) action?.invoke() else toast(getString(R.string.personal_denied))
    }

    private val roleResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val action = waiting
        waiting = null
        if (isDefaultSms()) {
            action?.invoke()
        } else {
            toast(getString(R.string.personal_not_default))
            offerGiveBack()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        b = ActivityPersonalBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        b.btnContactsBackup.setOnClickListener {
            need(Manifest.permission.READ_CONTACTS) { save("contacts") }
        }
        b.btnContactsRestore.setOnClickListener {
            need(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS) { restore("contacts") }
        }
        b.btnCallsBackup.setOnClickListener {
            need(Manifest.permission.READ_CALL_LOG) { save("calls") }
        }
        b.btnCallsRestore.setOnClickListener {
            need(Manifest.permission.READ_CALL_LOG, Manifest.permission.WRITE_CALL_LOG) { restore("calls") }
        }
        b.btnSmsBackup.setOnClickListener {
            need(Manifest.permission.READ_SMS) { save("sms") }
        }
        b.btnSmsRestore.setOnClickListener { restoreSms() }
    }

    /** Runs [action] once the permissions are granted; asks for the missing ones first. */
    private fun need(vararg permissions: String, action: () -> Unit) {
        val missing = permissions.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) {
            action()
        } else {
            waiting = action
            permissionResult.launch(missing.toTypedArray())
        }
    }

    private fun ext(kind: String) = if (kind == "contacts") "vcf" else "csv"

    private fun save(kind: String) {
        folder.mkdirs()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = File(folder, "$kind-$stamp.${ext(kind)}")
        runTask(R.string.personal_saved) {
            when (kind) {
                "contacts" -> ContactsBackup.export(this, file)
                "calls" -> CallLogBackup.export(this, file)
                else -> SmsBackup.export(this, file)
            }
        }
    }

    private fun restore(kind: String) {
        pick(kind) { file ->
            runTask(R.string.personal_restored) {
                when (kind) {
                    "contacts" -> ContactsBackup.restore(this, file)
                    else -> CallLogBackup.restore(this, file)
                }
            }
        }
    }

    /** Messages: make ExplorerPro the default SMS app first, restore, then offer to set the previous app back. */
    private fun restoreSms() {
        need(Manifest.permission.READ_SMS) {
            ensureDefaultSms {
                pick("sms", onCancel = { offerGiveBack() }) { file ->
                    runTask(R.string.personal_restored, after = { offerGiveBack() }) { SmsBackup.restore(this, file) }
                }
            }
        }
    }

    /** Lists the backups of [kind], newest first, and passes the chosen one on. */
    private fun pick(kind: String, onCancel: () -> Unit = {}, onPick: (File) -> Unit) {
        val files = (folder.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.startsWith("$kind-") && it.name.endsWith(".${ext(kind)}") }
            .sortedByDescending { it.name }
        if (files.isEmpty()) {
            toast(getString(R.string.personal_none))
            onCancel()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.personal_pick)
            .setItems(files.map { it.name }.toTypedArray()) { _, which -> onPick(files[which]) }
            .setNegativeButton(R.string.cancel) { _, _ -> onCancel() }
            .show()
    }

    /** Runs [task] off the main thread and shows the count it returns; [after] runs at the end either way. */
    private fun runTask(doneRes: Int, after: () -> Unit = {}, task: () -> Int) {
        lifecycleScope.launch {
            try {
                val count = withContext(Dispatchers.IO) { task() }
                toast(getString(doneRes, count))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(getString(R.string.error_fmt, e.message ?: e.javaClass.simpleName))
            }
            after()
        }
    }

    private fun isDefaultSms(): Boolean = Telephony.Sms.getDefaultSmsPackage(this) == packageName

    private fun ensureDefaultSms(action: () -> Unit) {
        if (isDefaultSms()) {
            action()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.personal_sms_role_title)
            .setMessage(R.string.personal_sms_role_body)
            .setPositiveButton(R.string.ok) { _, _ ->
                prefs.edit()
                    .putString(KEY_PREVIOUS_SMS, Telephony.Sms.getDefaultSmsPackage(this))
                    .putBoolean(KEY_SWITCHED, true)
                    .apply()
                waiting = action
                roleResult.launch(roleIntent())
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Android 10 and newer asks through the role system; older versions use the default-SMS dialog. */
    private fun roleIntent(): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getSystemService(RoleManager::class.java)?.let { return it.createRequestRoleIntent(RoleManager.ROLE_SMS) }
        }
        return Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
            .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, packageName)
    }

    /** Offers to set the previous SMS app back, once, after ExplorerPro was made the default for a restore. */
    private fun offerGiveBack() {
        if (!prefs.getBoolean(KEY_SWITCHED, false)) return
        val previous = prefs.getString(KEY_PREVIOUS_SMS, null)
        prefs.edit().remove(KEY_SWITCHED).remove(KEY_PREVIOUS_SMS).apply()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.personal_sms_back_title)
            .setMessage(getString(R.string.personal_sms_back_body, previous ?: "-"))
            .setPositiveButton(R.string.personal_sms_back_go) { _, _ -> startActivity(giveBackIntent(previous)) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun giveBackIntent(previous: String?): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)
        } else {
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, previous)
        }

    private fun toast(text: CharSequence) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }
}
