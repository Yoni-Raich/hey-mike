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
package dev.androidagent.desktopapp.windows

/** The native title bar, tinted through DWM (plan ruling 16, DESIGN §10.1, facts §7). */
object TitleBar {
    private const val USE_IMMERSIVE_DARK_MODE = 20
    private const val CAPTION_COLOR = 35
    private const val TEXT_COLOR = 36

    private const val CHROME_DARK = 0x0F0F0E
    private const val CHROME_LIGHT = 0xEBE9E3
    private const val TEXT_DARK = 0xF2F2F2
    private const val TEXT_LIGHT = 0x141414

    /** 0xRRGGBB to COLORREF 0x00BBGGRR. */
    fun colorRef(rgb: Int): Int = ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb ushr 16) and 0xFF)

    /** The attributes [apply] sets, in order: dark mode, then the caption and text colours. */
    internal fun attributes(dark: Boolean): List<Pair<Int, Int>> = listOf(
        USE_IMMERSIVE_DARK_MODE to (if (dark) 1 else 0),
        CAPTION_COLOR to colorRef(if (dark) CHROME_DARK else CHROME_LIGHT),
        TEXT_COLOR to colorRef(if (dark) TEXT_DARK else TEXT_LIGHT),
    )

    /**
     * Dark mode (attribute 20) and, on Windows 11, caption (35) and text (36) colours from DESIGN §10.1. False when
     * Windows refused; never throws. The colours are always tried: Windows 10 refuses them harmlessly, so only the
     * dark-mode attribute decides the result.
     */
    fun apply(window: java.awt.Window, dark: Boolean): Boolean = try {
        val all = attributes(dark)
        val darkMode = WinApi.setWindowAttribute(window, all[0].first, all[0].second)
        for ((attribute, value) in all.drop(1)) WinApi.setWindowAttribute(window, attribute, value)
        darkMode
    } catch (e: Throwable) {
        if (e is VirtualMachineError) throw e
        false
    }
}
