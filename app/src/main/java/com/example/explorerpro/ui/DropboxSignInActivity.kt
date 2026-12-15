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
import com.example.explorerpro.databinding.ActivityDropboxSignInBinding
import com.example.explorerpro.fs.remote.DropboxApi
import com.example.explorerpro.fs.remote.DropboxAuth
import com.example.explorerpro.fs.remote.Pkce
import com.example.explorerpro.fs.remote.ProfileStore
import com.example.explorerpro.fs.remote.Protocol
import com.example.explorerpro.fs.remote.RemoteProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * Signs in to Dropbox in the browser (OAuth with PKCE, so no secret is kept in the app). Dropbox sends the browser back to
 * explorerpro-dropbox://auth, where the code is exchanged for a refresh token. The account is then saved as a connection; its
 * refresh token is stored encrypted, like every password. Nothing about the account is kept in plain text.
 */
class DropboxSignInActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "dropbox_signin"
        private const val KEY_VERIFIER = "verifier"
        private const val KEY_STATE = "state"

        fun start(context: Context) {
            context.startActivity(Intent(context, DropboxSignInActivity::class.java))
        }
    }

    private lateinit var b: ActivityDropboxSignInBinding
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        AccentTheme.apply(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b = ActivityDropboxSignInBinding.inflate(layoutInflater)
        setContentView(b.root)
        b.root.applySystemBarPadding()
        b.toolbar.setNavigationOnClickListener { finish() }
        val configured = DropboxApi.APP_KEY.isNotBlank()
        b.tvInfo.setText(if (configured) R.string.dropbox_intro else R.string.dropbox_not_configured)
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
        val url = DropboxApi.authorizeUrl(DropboxApi.APP_KEY, DropboxApi.REDIRECT_URI, Pkce.challenge(verifier), state)
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    /** The browser's answer: the code and the state, which must be the ones this app sent. Handled once. */
    private fun handle(i: Intent?) {
        val incoming = i ?: return
        val data = incoming.data ?: return
        if (data.scheme != "explorerpro-dropbox") return
        incoming.data = null
        val code = data.getQueryParameter("code")
        val state = data.getQueryParameter("state")
        val verifier = prefs.getString(KEY_VERIFIER, null)
        val expected = prefs.getString(KEY_STATE, null)
        prefs.edit().clear().apply()
        if (data.getQueryParameter("error") != null || code == null || state == null || verifier == null || state != expected) {
            b.tvInfo.setText(R.string.dropbox_failed_sign_in)
            return
        }
        b.progress.showIf(true)
        b.btnSignIn.isEnabled = false
        lifecycleScope.launch {
            try {
                val account = withContext(Dispatchers.IO) {
                    DropboxAuth.exchange(OkHttpClient(), DropboxApi.APP_KEY, code, verifier)
                }
                ProfileStore.save(
                    applicationContext,
                    RemoteProfile(
                        name = "Dropbox · " + account.email,
                        protocol = Protocol.DROPBOX,
                        host = "dropbox.com",
                        port = 443,
                        user = account.email,
                        password = account.refreshToken,
                        share = "",
                        basePath = "/",
                        readOnly = false
                    )
                )
                Toast.makeText(this@DropboxSignInActivity, R.string.dropbox_connected, Toast.LENGTH_LONG).show()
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
