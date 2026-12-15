// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.root

import android.content.Context
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.io.File
import java.io.IOException
import java.lang.reflect.InvocationTargetException

/**
 * How a shell with more rights than the app is started. Root uses `su`. Shizuku asks its own service to start the shell, which then
 * runs as the Android "shell" user (uid 2000), or as root when Shizuku itself was started by root. Everything that browses files
 * through a shell ([RootFileSource]) works with either.
 */
interface ShellLauncher {
    /** A shell that stays open and reads one command after another from its input. */
    fun startShell(): Process

    /**
     * One command in a process of its own. [discardErrors] and [discardOutput] throw away a stream that nobody reads, where
     * the launcher can do that.
     */
    fun startCommand(command: String, discardErrors: Boolean = false, discardOutput: Boolean = false): Process

    /** True when a shell that answers `id -u` with [uid] is the kind of shell this launcher is for. */
    fun acceptsUid(uid: Int): Boolean

    /** What to tell the person when the launcher cannot be used. */
    val unavailableMessage: String
}

/** Root through the phone's `su`. This is exactly how the root connection has always started its processes. */
object SuLauncher : ShellLauncher {
    override fun startShell(): Process = ProcessBuilder("su").redirectErrorStream(true).start()

    override fun startCommand(command: String, discardErrors: Boolean, discardOutput: Boolean): Process {
        val builder = ProcessBuilder("su", "-c", command)
        if (discardErrors) builder.redirectError(ProcessBuilder.Redirect.to(File("/dev/null")))
        if (discardOutput) builder.redirectOutput(ProcessBuilder.Redirect.to(File("/dev/null")))
        return builder.start()
    }

    override fun acceptsUid(uid: Int): Boolean = uid == 0

    override val unavailableMessage: String = "Root is not granted to ExplorerPro"
}

/**
 * The shell that Shizuku lends: no root, but enough to see and change the folders of other apps in Android/data and Android/obb.
 * Shizuku 13 keeps `newProcess` private, so it is called by name, as the other file managers that use Shizuku do.
 */
object ShizukuLauncher : ShellLauncher {

    enum class Status { NOT_INSTALLED, NOT_RUNNING, NEEDS_PERMISSION, READY }

    const val REQUEST_CODE = 0x5a1
    private const val PACKAGE = "moe.shizuku.privileged.api"

    fun status(context: Context): Status {
        val installed = try {
            context.packageManager.getPackageInfo(PACKAGE, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
        if (!installed) return Status.NOT_INSTALLED
        return try {
            when {
                !Shizuku.pingBinder() -> Status.NOT_RUNNING
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> Status.READY
                else -> Status.NEEDS_PERMISSION
            }
        } catch (e: Throwable) {
            Status.NOT_RUNNING
        }
    }

    /** Asks Shizuku to show its permission window for this app. */
    fun requestPermission() {
        Shizuku.requestPermission(REQUEST_CODE)
    }

    private val newProcess by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
        ).apply { isAccessible = true }
    }

    private fun spawn(argv: Array<String>): Process = try {
        newProcess.invoke(null, argv, null, null) as Process
    } catch (e: InvocationTargetException) {
        throw IOException(e.cause?.message ?: "Shizuku could not start a shell", e.cause)
    }

    override fun startShell(): Process = spawn(arrayOf("sh"))

    // The streams of a Shizuku process are pipes of its own, so unused ones cannot be redirected here; they stay quiet anyway.
    override fun startCommand(command: String, discardErrors: Boolean, discardOutput: Boolean): Process =
        spawn(arrayOf("sh", "-c", command))

    override fun acceptsUid(uid: Int): Boolean = uid == 2000 || uid == 0

    override val unavailableMessage: String = "Shizuku is not running, or has not given ExplorerPro access"
}
