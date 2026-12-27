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
@file:Suppress("FunctionName")

package dev.androidagent.desktopapp.windows

import com.sun.jna.Native
import com.sun.jna.platform.win32.WinDef
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import dev.androidagent.runtime.desktop.EngineProcesses
import java.io.File

/**
 * The few Windows calls Mike needs that jna-platform does not map (facts §7). Off Windows each returns the value
 * its documentation names and loads nothing.
 */
object WinApi {
    private val windows = EngineProcesses.isWindows
    private val user32: User32Api by lazy { Native.load("user32", User32Api::class.java) }
    private val kernel32: Kernel32Api by lazy { Native.load("kernel32", Kernel32Api::class.java) }
    private val dwmapi: DwmApi by lazy { Native.load("dwmapi", DwmApi::class.java) }

    /** Windows "Animation effects" (`SPI_GETCLIENTAREAANIMATION`); true off Windows. Throws when Windows refuses. */
    fun clientAreaAnimation(): Boolean {
        if (!windows) return true
        val on = IntByReference(1)
        check(user32.SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, on, 0)) {
            "SystemParametersInfo failed with error ${Native.getLastError()}"
        }
        return on.value != 0
    }


    /** Gives process [pid] the right to bring its window to the front. False when refused, and off Windows. */
    fun allowSetForegroundWindow(pid: Long): Boolean {
        if (!windows || pid <= 0 || pid > 0xFFFF_FFFFL) return false
        return guard { user32.AllowSetForegroundWindow(pid.toInt()) }
    }

    /**
     * Asks Windows not to sleep by itself ([on]), or lets go: `SetThreadExecutionState`. It holds for the calling
     * thread until that thread lets go or ends; the screen may still turn off. False when refused, and off Windows.
     */
    fun keepSystemAwake(on: Boolean): Boolean {
        if (!windows) return false
        return guard { kernel32.SetThreadExecutionState(if (on) ES_CONTINUOUS or ES_SYSTEM_REQUIRED else ES_CONTINUOUS) != 0 }
    }

    /**
     * The system folder Windows reports (`GetSystemDirectoryW`), never one read from the environment. Throws when
     * Windows does not answer. Off Windows the usual `C:\Windows\System32`, which nothing there starts.
     */
    fun systemDirectory(): File {
        if (!windows) return File("C:\\Windows\\System32")
        val buffer = CharArray(MAX_PATH)
        val length = kernel32.GetSystemDirectoryW(buffer, buffer.size)
        check(length in 1 until buffer.size) { "GetSystemDirectory failed with error ${Native.getLastError()}" }
        return File(String(buffer, 0, length))
    }

    /**
     * `DwmSetWindowAttribute(hwnd, attribute, &value, 4)` on [window], which must be displayable. False when
     * Windows refused, when the window has no native handle yet, and off Windows; never throws.
     */
    fun setWindowAttribute(window: java.awt.Window, attribute: Int, value: Int): Boolean {
        if (!windows) return false
        return guard {
            val pointer = Native.getComponentPointer(window) ?: return@guard false
            dwmapi.DwmSetWindowAttribute(WinDef.HWND(pointer), attribute, IntByReference(value), 4) == 0
        }
    }

    /** [call], or false when it throws anything short of a VM error. */
    private inline fun guard(call: () -> Boolean): Boolean = try {
        call()
    } catch (e: Throwable) {
        if (e is VirtualMachineError) throw e
        false
    }

    private const val SPI_GETCLIENTAREAANIMATION = 0x1042
    private const val MAX_PATH = 260
    private const val ES_CONTINUOUS = 0x80000000.toInt()
    private const val ES_SYSTEM_REQUIRED = 0x00000001
}

private interface User32Api : StdCallLibrary {
    fun SystemParametersInfoW(action: Int, param: Int, value: IntByReference, winIni: Int): Boolean
    fun AllowSetForegroundWindow(processId: Int): Boolean
}

private interface Kernel32Api : StdCallLibrary {
    fun GetSystemDirectoryW(buffer: CharArray, size: Int): Int

    /** The state before, or 0 when it failed. */
    fun SetThreadExecutionState(flags: Int): Int
}

private interface DwmApi : StdCallLibrary {
    /** An HRESULT: 0 is S_OK. */
    fun DwmSetWindowAttribute(window: WinDef.HWND, attribute: Int, value: IntByReference, size: Int): Int
}
