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
import com.example.explorerpro.fs.remote.OneDriveApi
import com.example.explorerpro.fs.remote.OneDriveAuth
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
 * Signs in to a Microsoft account in the browser (OAuth with PKCE, so no secret is kept in the app). Microsoft sends the
 * browser back to explorerpro-onedrive://auth, where the code is exchanged for a refresh token. The account is then saved
 * as a connection; its refresh token is stored encrypted, like every password. The screen is the Dropbox sign-in layout.
 */
class OneDriveSignInActivity : AppCompatActivity() {

    companion object {
        private const val PREFS = "onedrive_signin"
        private const val KEY_VERIFIER = "verifier"
        private const val KEY_STATE = "state"

        fun start(context: Context) {
            context.startActivity(Intent(context, OneDriveSignInActivity::class.java))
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
        val configured = OneDriveApi.CLIENT_ID.isNotBlank()
        b.tvInfo.setText(if (configured) R.string.onedrive_intro else R.string.onedrive_not_configured)
        b.btnSignIn.setText(R.string.onedrive_sign_in)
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
        val url = OneDriveApi.authorizeUrl(OneDriveApi.CLIENT_ID, OneDriveApi.REDIRECT_URI, Pkce.challenge(verifier), state)
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    /** The browser's answer: the code and the state, which must be the ones this app sent. Handled once. */
    private fun handle(i: Intent?) {
        val incoming = i ?: return
        val data = incoming.data ?: return
        if (data.scheme != "explorerpro-onedrive") return
        incoming.data = null
        val code = data.getQueryParameter("code")
        val state = data.getQueryParameter("state")
        val verifier = prefs.getString(KEY_VERIFIER, null)
        val expected = prefs.getString(KEY_STATE, null)
        // another app can send this address too: without the state of a sign-in started here it is refused, and it must not
        // end that sign-in either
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
                    OneDriveAuth.exchange(OkHttpClient(), OneDriveApi.CLIENT_ID, code, verifier)
                }
                ProfileStore.save(
                    applicationContext,
                    RemoteProfile(
                        name = "OneDrive · " + account.name,
                        protocol = Protocol.ONEDRIVE,
                        host = "graph.microsoft.com",
                        port = 443,
                        user = account.name,
                        password = account.refreshToken,
                        share = "",
                        basePath = "/",
                        readOnly = false
                    )
                )
                Toast.makeText(this@OneDriveSignInActivity, R.string.onedrive_connected, Toast.LENGTH_LONG).show()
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
