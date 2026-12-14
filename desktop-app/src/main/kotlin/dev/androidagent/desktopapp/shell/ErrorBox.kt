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

package dev.androidagent.desktopapp.shell

import dev.androidagent.desktop.text.Language
import dev.androidagent.desktopapp.ProductStrings
import dev.androidagent.desktopapp.windows.WinApi
import java.awt.ComponentOrientation
import java.awt.GraphicsEnvironment
import java.util.logging.Level
import javax.swing.JOptionPane

/**
 * The one message box of a start that cannot go on (ruling 19): a root Mike cannot use, a first Mike that does not
 * answer. Modal; returns when the user closed it. Never throws; headless it only logs.
 */
object ErrorBox {
    fun show(title: String, body: String, strings: ProductStrings = ProductStrings.En) {
        if (GraphicsEnvironment.isHeadless()) {
            log.warning("A start error box was not shown (no screen)")
            return
        }
        try {
            val html = "<html><body style='width: 320px'>${escape(body)}</body></html>"
            val pane = JOptionPane(html, JOptionPane.ERROR_MESSAGE, JOptionPane.DEFAULT_OPTION, null, arrayOf<Any>(strings.close), strings.close)
            if (strings === ProductStrings.He) pane.applyComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT)
            val dialog = pane.createDialog(null, title)
            dialog.isAlwaysOnTop = true
            dialog.isVisible = true
            dialog.dispose()
        } catch (t: Throwable) {
            log.log(Level.WARNING, "The start error box failed", t)
        }
    }

    /** The strings of Windows' display language, for what is shown before Mike's own language is read. */
    fun systemStrings(): ProductStrings = ProductStrings.of(systemLanguage())

    private fun systemLanguage(): Language = try {
        if (WinApi.userDefaultUiLanguage() and 0x3FF == HEBREW_PRIMARY) Language.HEBREW else Language.ENGLISH
    } catch (t: Throwable) {
        if (t is VirtualMachineError) throw t
        Language.ENGLISH
    }

    private fun escape(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private const val HEBREW_PRIMARY = 0x0D
    private val log = MikeLog.logger("mike.start")
}
