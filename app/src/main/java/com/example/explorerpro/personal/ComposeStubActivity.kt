// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.personal

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import com.example.explorerpro.R

/** A "send message" link (sms:) opened while ExplorerPro is the default SMS app. Messaging is not part of this app. */
class ComposeStubActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Toast.makeText(this, R.string.personal_compose_stub, Toast.LENGTH_LONG).show()
        finish()
    }
}
