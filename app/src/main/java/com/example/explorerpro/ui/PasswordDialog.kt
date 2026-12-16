// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.app.Activity
import android.content.DialogInterface
import android.view.LayoutInflater
import android.view.WindowManager
import com.example.explorerpro.R
import com.example.explorerpro.databinding.DialogPasswordBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Asks for the password of an encryption or a decryption. Mistakes are shown in the dialog, which stays open. */
object PasswordDialog {

    private const val MIN_LENGTH = 6

    /** Encrypting: the password twice, and whether the original files are deleted afterwards. */
    fun encrypt(activity: Activity, onOk: (password: String, deleteOriginal: Boolean) -> Unit) {
        val binding = DialogPasswordBinding.inflate(LayoutInflater.from(activity))
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.vault_encrypt_title)
            .setView(binding.root)
            .setPositiveButton(R.string.vault_start_encrypt, null) // set below, so a mistake does not close the dialog
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val password = binding.etPassword.text?.toString().orEmpty()
            val confirm = binding.etConfirm.text?.toString().orEmpty()
            binding.tilPassword.error = null
            binding.tilConfirm.error = null
            if (password.length < MIN_LENGTH) {
                binding.tilPassword.error = activity.getString(R.string.vault_too_short)
            } else if (password != confirm) {
                binding.tilConfirm.error = activity.getString(R.string.vault_mismatch)
            } else {
                dialog.dismiss()
                onOk(password, binding.cbDeleteOriginal.isChecked)
            }
        }
    }

    /** A password for an archive that is being opened. [wrong] = the last one did not work: say so and ask again. */
    fun archive(activity: Activity, name: String, wrong: Boolean, onOk: (password: String) -> Unit) {
        val binding = DialogPasswordBinding.inflate(LayoutInflater.from(activity))
        binding.tilConfirm.showIf(false)
        binding.cbDeleteOriginal.showIf(false)
        binding.tvVaultNote.showIf(false)
        if (wrong) binding.tilPassword.error = activity.getString(R.string.archive_password_wrong)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.archive_password_title, name))
            .setView(binding.root)
            .setPositiveButton(R.string.ok, null) // set below, so an empty field does not close the dialog
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val password = binding.etPassword.text?.toString().orEmpty()
            if (password.isEmpty()) {
                binding.tilPassword.error = activity.getString(R.string.vault_too_short)
            } else {
                dialog.dismiss()
                onOk(password)
            }
        }
    }

    /** Making a password-protected ZIP: the password twice. */
    fun zip(activity: Activity, onOk: (password: String) -> Unit) {
        val binding = DialogPasswordBinding.inflate(LayoutInflater.from(activity))
        binding.cbDeleteOriginal.showIf(false)
        binding.tvVaultNote.showIf(false)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.zip_password_title)
            .setView(binding.root)
            .setPositiveButton(R.string.ok, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val password = binding.etPassword.text?.toString().orEmpty()
            val confirm = binding.etConfirm.text?.toString().orEmpty()
            binding.tilPassword.error = null
            binding.tilConfirm.error = null
            if (password.length < MIN_LENGTH) {
                binding.tilPassword.error = activity.getString(R.string.vault_too_short)
            } else if (password != confirm) {
                binding.tilConfirm.error = activity.getString(R.string.vault_mismatch)
            } else {
                dialog.dismiss()
                onOk(password)
            }
        }
    }

    /** Decrypting: one password. */
    fun decrypt(activity: Activity, name: String, onOk: (password: String) -> Unit) {
        val binding = DialogPasswordBinding.inflate(LayoutInflater.from(activity))
        binding.tilConfirm.showIf(false)
        binding.cbDeleteOriginal.showIf(false)
        binding.tvVaultNote.showIf(false)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.vault_decrypt_title, name))
            .setView(binding.root)
            .setPositiveButton(R.string.vault_start_decrypt, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val password = binding.etPassword.text?.toString().orEmpty()
            if (password.isEmpty()) {
                binding.tilPassword.error = activity.getString(R.string.vault_too_short)
            } else {
                dialog.dismiss()
                onOk(password)
            }
        }
    }
}
