// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs

import com.example.explorerpro.fs.script.LuaRunner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.concurrent.thread

/** The sandbox: what a script must not be able to do. */
class LuaRunnerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val lines = ArrayList<String>()

    private fun runner(): LuaRunner {
        val root = tmp.root.canonicalPath
        return LuaRunner(tmp.root, { lines.add(it) }, { it.delete() }, { it == root || it.startsWith("$root/") })
    }

    @Test
    fun thereIsNoWayOutOfTheSandbox() {
        assertNull(runner().run("print(type(os), type(io), type(luajava), type(require), type(load), type(debug))"))
        assertEquals("nil\tnil\tnil\tnil\tnil\tnil", lines.single())
    }

    @Test
    fun filesOutsideTheAllowedRootAreRefused() {
        val error = runner().run("fs.write('../outside.txt', 'x')")
        assertTrue(error!!.contains("Not allowed"))
    }

    @Test
    fun filesCanBeWrittenAndRead() {
        assertNull(runner().run("fs.write('a.txt', 'hi') print(fs.read('a.txt'), #fs.list('.'))"))
        assertEquals("hi\t1", lines.single())
        assertEquals("hi", File(tmp.root, "a.txt").readText())
    }

    @Test(timeout = 10_000)
    fun anEndlessLoopCanBeStopped() {
        val runner = runner()
        thread {
            Thread.sleep(300)
            runner.stop()
        }
        assertEquals("Stopped", runner.run("while true do end"))
    }
}
