// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.ui

import android.content.Context
import com.example.explorerpro.R
import com.example.explorerpro.fs.remote.NetErrors

/** What to tell the person when a network location does not work: a plain sentence in their language. */
object NetErrorText {

    fun of(context: Context, e: Throwable): String {
        val problem = NetErrors.classify(e)
        val sentence = when (problem) {
            NetErrors.Problem.UNKNOWN_HOST -> R.string.net_problem_unknown_host
            NetErrors.Problem.TIMEOUT -> R.string.net_problem_timeout
            NetErrors.Problem.REFUSED -> R.string.net_problem_refused
            NetErrors.Problem.UNREACHABLE -> R.string.net_problem_unreachable
            NetErrors.Problem.TLS -> R.string.net_problem_tls
            NetErrors.Problem.LOGIN -> R.string.net_problem_login
            NetErrors.Problem.RESET -> R.string.net_problem_reset
            // nothing we know how to explain: the library's own words are better than none
            NetErrors.Problem.OTHER -> return context.getString(R.string.net_err_generic, e.message ?: e.javaClass.simpleName)
        }
        val host = if (problem == NetErrors.Problem.UNKNOWN_HOST) NetErrors.hostOf(e) else null
        return context.getString(sentence) + (host?.let { " ($it)" } ?: "")
    }
}
