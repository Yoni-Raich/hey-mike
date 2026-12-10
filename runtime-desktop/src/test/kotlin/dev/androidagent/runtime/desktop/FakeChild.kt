/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package dev.androidagent.runtime.desktop

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.Shell32
import com.sun.jna.platform.win32.User32
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.system.exitProcess

/**
 * A stand-in engine process for the launcher's tests, started as its own JVM (see [command]).
 *
 * Modes, by first argument:
 * - `echo`: copy stdin lines to stdout until end of input.
 * - `args <file>`: write each further argument on its own line (UTF-8), then exit 0. On Windows the arguments
 *   are read from the real command line, as a native program would read them (see [realArguments]).
 * - `env <file>`: write `name=value` lines, then wait for end of input.
 * - `tree <file>`: start one more `FakeChild sleep` as its own child, write both pids to `<file>`, then wait
 *   for end of input. The child ignores end of input, so it would outlive this process if nothing ended it.
 * - `sleep`: sleep for [LIFE_MILLIS], ignoring stdin.
 * - `window <file>`: write `true` when this process has a visible console window, else `false`; then exit.
 * - `exit <code>`: exit with that code.
 * - `version <text>`: print the text, exit 0.
 */
object FakeChild {
    private val isWindows = System.getProperty("os.name").startsWith("Windows")

    /** How long `sleep` (and [FakeParent]'s `hold`) lasts: bounded, so a killed test leaves nothing for good. */
    const val LIFE_MILLIS = 5 * 60 * 1000L

    /** The command that runs [main] of [type] in a fresh JVM with this test's class path. */
    fun command(type: Class<*>, vararg args: String, windowless: Boolean = false): List<String> {
        val bin = File(System.getProperty("java.home"), "bin")
        val name = when {
            !isWindows -> "java"
            windowless -> "javaw.exe"
            else -> "java.exe"
        }
        return listOf(File(bin, name).path, "-cp", System.getProperty("java.class.path"), type.name) + args
    }

    fun command(vararg args: String): List<String> = command(FakeChild::class.java, *args)

    @JvmStatic
    fun main(args: Array<String>) {
        when (args[0]) {
            "echo" -> {
                val input = System.`in`.bufferedReader()
                while (true) {
                    val line = input.readLine() ?: break
                    println(line)
                    System.out.flush()
                }
            }
            "args" -> {
                val real = realArguments(args)
                writeAtomically(File(real[1]), real.drop(2).joinToString("") { it + "\n" })
            }
            "env" -> {
                writeAtomically(File(args[1]), System.getenv().entries.joinToString("") { "${it.key}=${it.value}\n" })
                drainInput()
            }
            "tree" -> {
                val child = ProcessBuilder(command("sleep")).start()
                writeAtomically(File(args[1]), "${ProcessHandle.current().pid()}\n${child.pid()}\n")
                drainInput()
            }
            "sleep" -> Thread.sleep(LIFE_MILLIS)
            "window" -> writeAtomically(File(args[1]), hasVisibleConsoleWindow().toString())
            "exit" -> exitProcess(args[1].toInt())
            "version" -> println(args[1])
            else -> exitProcess(64)
        }
        exitProcess(0)
    }

    /**
     * This program's arguments as a native Windows program receives them: the real command line split by
     * `CommandLineToArgvW`, from the argument after this class's name on. `java.exe` itself reads its arguments
     * through the ANSI code page, which loses letters outside it. Off Windows, [args] as they are.
     */
    private fun realArguments(args: Array<String>): List<String> {
        if (!isWindows) return args.toList()
        val line = CommandLine.INSTANCE.GetCommandLineW().getWideString(0)
        val count = IntByReference()
        val argv = Shell32.INSTANCE.CommandLineToArgvW(WString(line), count)
            ?: error("CommandLineToArgvW failed with error ${Native.getLastError()}")
        try {
            val all = argv.getPointerArray(0, count.value).map { it.getWideString(0) }
            val main = all.indexOf(FakeChild::class.java.name)
            check(main >= 0) { "No class name in $all" }
            return all.drop(main + 1)
        } finally {
            Kernel32.INSTANCE.LocalFree(argv)
        }
    }

    /** `GetCommandLineW`, which jna-platform does not map. */
    private interface CommandLine : StdCallLibrary {
        fun GetCommandLineW(): Pointer

        companion object {
            val INSTANCE: CommandLine = Native.load("kernel32", CommandLine::class.java)
        }
    }

    private fun hasVisibleConsoleWindow(): Boolean {
        if (!isWindows) return false
        val window = Kernel32.INSTANCE.GetConsoleWindow() ?: return false
        return User32.INSTANCE.IsWindowVisible(window)
    }

    private fun drainInput() {
        val input = System.`in`
        val buffer = ByteArray(4096)
        while (input.read(buffer) >= 0) Unit
    }

    /** Writes [text] so that a reader never sees half of it. */
    fun writeAtomically(file: File, text: String) {
        val part = File(file.absoluteFile.parentFile, file.name + ".part")
        part.writeText(text, Charsets.UTF_8)
        Files.move(part.toPath(), file.absoluteFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}
