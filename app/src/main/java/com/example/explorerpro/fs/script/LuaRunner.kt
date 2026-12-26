// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.fs.script

import com.example.explorerpro.fs.Conflict
import com.example.explorerpro.fs.FileOps
import com.example.explorerpro.fs.Incoming
import org.luaj.vm2.Globals
import org.luaj.vm2.LoadState
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaThread
import org.luaj.vm2.LuaValue
import org.luaj.vm2.Varargs
import org.luaj.vm2.compiler.LuaC
import org.luaj.vm2.lib.Bit32Lib
import org.luaj.vm2.lib.DebugLib
import org.luaj.vm2.lib.OneArgFunction
import org.luaj.vm2.lib.PackageLib
import org.luaj.vm2.lib.StringLib
import org.luaj.vm2.lib.TableLib
import org.luaj.vm2.lib.TwoArgFunction
import org.luaj.vm2.lib.VarArgFunction
import org.luaj.vm2.lib.ZeroArgFunction
import org.luaj.vm2.lib.jse.JseBaseLib
import org.luaj.vm2.lib.jse.JseMathLib
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs a Lua script for file chores. The script gets the plain language plus the `fs` table below and nothing else:
 * no `os`, `io`, `require` or Java access. It can only touch shared storage, `fs.delete` moves to the trash, and
 * copy and move never overwrite. One runner runs one script.
 */
class LuaRunner(
    private val folder: File,
    private val output: (String) -> Unit,
    private val trash: (File) -> Boolean,
    private val allowed: (String) -> Boolean = { Incoming.onStorage(it) }
) {

    private class Stopped : Error("Stopped")

    private val stopped = AtomicBoolean(false)

    fun stop() {
        stopped.set(true)
    }

    /** Blocking. Returns null when the script finished, else what went wrong. */
    fun run(code: String): String? {
        val globals = Globals()
        globals.load(JseBaseLib())
        globals.load(PackageLib()) // the other libraries register themselves in it
        globals.load(Bit32Lib())
        globals.load(TableLib())
        globals.load(StringLib())
        globals.load(JseMathLib())
        LoadState.install(globals)
        LuaC.install(globals)

        // the debug library is only needed to interrupt a script; the script itself does not get it
        globals.load(DebugLib())
        val setHook = globals.get("debug").get("sethook")
        for (name in listOf("debug", "package", "require", "dofile", "loadfile", "load")) {
            globals.set(name, LuaValue.NIL)
        }
        globals.set("print", object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs {
                output((1..args.narg()).joinToString("\t") { args.arg(it).tojstring() })
                return LuaValue.NONE
            }
        })
        globals.set("fs", fileTable())

        return try {
            val thread = LuaThread(globals, globals.load(code, "script"))
            val check = object : ZeroArgFunction() {
                override fun call(): LuaValue {
                    if (stopped.get()) throw Stopped()
                    return LuaValue.NIL
                }
            }
            setHook.invoke(
                LuaValue.varargsOf(arrayOf<LuaValue>(thread, check, LuaValue.valueOf(""), LuaValue.valueOf(10_000)))
            )
            val result = thread.resume(LuaValue.NIL)
            if (stopped.get()) "Stopped" else if (result.arg1().toboolean()) null else result.arg(2).tojstring()
        } catch (e: LuaError) {
            e.message ?: "error"
        }
    }

    private fun path(value: LuaValue): File {
        val text = value.checkjstring()
        val given = File(text)
        val file = (if (given.isAbsolute) given else File(folder, text)).canonicalFile
        if (!allowed(file.path)) throw LuaError("Not allowed outside shared storage: $text")
        return file
    }

    private fun guard(action: () -> LuaValue): LuaValue {
        if (stopped.get()) throw Stopped()
        return try {
            action()
        } catch (e: IOException) {
            throw LuaError(e.message ?: "I/O error")
        } catch (e: SecurityException) {
            throw LuaError(e.message ?: "Not allowed")
        }
    }

    private fun one(action: (LuaValue) -> LuaValue) = object : OneArgFunction() {
        override fun call(arg: LuaValue): LuaValue = guard { action(arg) }
    }

    private fun two(action: (LuaValue, LuaValue) -> LuaValue) = object : TwoArgFunction() {
        override fun call(arg1: LuaValue, arg2: LuaValue): LuaValue = guard { action(arg1, arg2) }
    }

    private val ticker = object : FileOps.Ticker {
        override fun tick(bytes: Long) {
            if (stopped.get()) throw IOException("Stopped")
        }

        override fun label(name: String) {
        }
    }

    private fun fileTable(): LuaTable {
        val fs = LuaTable()
        fs.set("list", one { dir ->
            val files = path(dir).listFiles() ?: throw LuaError("Cannot list this folder")
            val table = LuaTable()
            files.sortedBy { it.name }.forEachIndexed { index, f ->
                val row = LuaTable()
                row.set("name", LuaValue.valueOf(f.name))
                row.set("path", LuaValue.valueOf(f.path))
                row.set("isdir", LuaValue.valueOf(f.isDirectory))
                row.set("size", LuaValue.valueOf(if (f.isDirectory) 0.0 else f.length().toDouble()))
                table.set(index + 1, row)
            }
            table
        })
        fs.set("exists", one { p -> LuaValue.valueOf(path(p).exists()) })
        fs.set("isdir", one { p -> LuaValue.valueOf(path(p).isDirectory) })
        fs.set("size", one { p -> LuaValue.valueOf(FileOps.size(path(p)).toDouble()) })
        fs.set("read", one { p ->
            val file = path(p)
            if (file.length() > MAX_READ) throw LuaError("Too big to read: ${file.name}")
            LuaValue.valueOf(file.readText())
        })
        fs.set("write", two { p, text ->
            path(p).writeText(text.checkjstring())
            LuaValue.TRUE
        })
        fs.set("append", two { p, text ->
            path(p).appendText(text.checkjstring())
            LuaValue.TRUE
        })
        fs.set("mkdir", one { p ->
            val dir = path(p)
            LuaValue.valueOf(dir.isDirectory || dir.mkdirs())
        })
        fs.set("copy", two { from, into ->
            val dir = path(into)
            if (!dir.isDirectory) throw LuaError("Not a folder: ${dir.name}")
            FileOps.copy(path(from), dir, ticker, Conflict.KEEP_BOTH)
            LuaValue.TRUE
        })
        fs.set("move", two { from, into ->
            val dir = path(into)
            if (!dir.isDirectory) throw LuaError("Not a folder: ${dir.name}")
            FileOps.move(path(from), dir, ticker, Conflict.KEEP_BOTH)
            LuaValue.TRUE
        })
        fs.set("rename", two { p, newName ->
            val file = path(p)
            val name = newName.checkjstring()
            if (name.isEmpty() || name == "." || name == ".." || '/' in name) throw LuaError("Not a file name: $name")
            val target = File(file.parentFile, name)
            if (target.exists()) throw LuaError("Already there: $name")
            if (!file.renameTo(target)) throw LuaError("Could not rename ${file.name}")
            LuaValue.TRUE
        })
        fs.set("delete", one { p ->
            val file = path(p)
            // the top folder of a storage is never thrown away
            if (file.path == "/storage/emulated/0" || file.parentFile?.path == "/storage") {
                throw LuaError("This folder cannot be deleted")
            }
            if (!file.exists() || !trash(file)) throw LuaError("Could not move ${file.name} to the trash")
            LuaValue.TRUE
        })
        return fs
    }

    private companion object {
        const val MAX_READ = 1024L * 1024
    }
}
