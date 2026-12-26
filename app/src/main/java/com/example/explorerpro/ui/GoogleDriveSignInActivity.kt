// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.explorerpro.R
import com.example.explorerpro.databinding.ActivityDropboxSigninBinding
import com.example.explorerpro.fs.remote.GoogleDriveApi
import com.example.explorerpro.fs.remote.GoogleDriveAuth
import com.example.explorerpro.fs.remote.Pkce
import com.example.explorerpro.fs.remote.ProfileStore
import com.example.explorerpro.fs.remote.Protocol
import com.example.explorerpro.fs.remote.RemoteProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** Sign in to Google Drive in the browser (OAuth with PKCE); the browser comes back to this screen. */
class GoogleDriveSignInActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "gdrive_signin"
        private const val KEY_VERIFIER = "verifier"
        private const val KEY_STATE = "state"

        fun start(context: Context) {
            context.startActivity(Intent(context, GoogleDriveSignInActivity::class.java))
        }
    }

    private lateinit var b: ActivityDropboxSigninBinding
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityDropboxSigninBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        b.toolbar.setTitle(R.string.gdrive_title)
        val configured = GoogleDriveApi.CLIENT_ID.isNotBlank()
        b.tvInfo.setText(if (configured) R.string.gdrive_intro else R.string.gdrive_not_configured)
        b.btnSignIn.setText(R.string.gdrive_sign_in)
        b.btnSignIn.isEnabled = configured
        b.btnSignIn.setOnClickListener { startSignIn() }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun startSignIn() {
        val verifier = Pkce.verifier()
        val state = Pkce.verifier()
        prefs.edit().putString(KEY_VERIFIER, verifier).putString(KEY_STATE, state).apply()
        val url = GoogleDriveApi.authorizeUrl(GoogleDriveApi.CLIENT_ID, Pkce.challenge(verifier), state)
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    /** The browser's answer. It counts only with the state of a sign-in that was started here. */
    private fun handle(i: Intent?) {
        val incoming = i ?: return
        val data = incoming.data ?: return
        if (data.scheme != packageName) return
        incoming.data = null
        val code = data.getQueryParameter("code")
        val state = data.getQueryParameter("state")
        val verifier = prefs.getString(KEY_VERIFIER, null)
        val expected = prefs.getString(KEY_STATE, null)
        if (verifier == null || expected == null || state != expected) {
            b.tvInfo.setText(R.string.dropbox_failed_sign_in)
            return
        }
        prefs.edit().clear().apply()
        if (data.getQueryParameter("error") != null || code == null) {
            b.tvInfo.setText(R.string.dropbox_failed_sign_in)
            return
        }
        b.progress.showIf(true)
        b.btnSignIn.isEnabled = false
        lifecycleScope.launch {
            try {
                val account = withContext(Dispatchers.IO) {
                    GoogleDriveAuth.exchange(OkHttpClient(), code, verifier)
                }
                ProfileStore.save(
                    applicationContext,
                    RemoteProfile(
                        name = "Google Drive · " + account.name,
                        protocol = Protocol.GOOGLE_DRIVE,
                        host = "www.googleapis.com",
                        port = 443,
                        user = account.name,
                        password = account.refreshToken,
                        share = "",
                        basePath = "/",
                        readOnly = false
                    )
                )
                Toast.makeText(this@GoogleDriveSignInActivity, R.string.gdrive_connected, Toast.LENGTH_LONG).show()
                finish()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                b.tvInfo.text = getString(R.string.dropbox_failed, e.message ?: e.javaClass.simpleName)
                b.btnSignIn.isEnabled = true
            } finally {
                b.progress.showIf(false)
            }
        }
    }
}
