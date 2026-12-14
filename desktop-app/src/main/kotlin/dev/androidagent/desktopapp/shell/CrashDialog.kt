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

import dev.androidagent.desktopapp.ProductStrings
import java.awt.ComponentOrientation
import java.awt.GraphicsEnvironment
import java.io.File
import java.util.logging.Level
import javax.swing.JOptionPane

/**
 * The notice after a fatal error (ruling 4): the product's own words, never the error. Called by
 * [Lifecycle.fatal] through its `crashNotice`, after the steps ran. Never throws; does nothing headless.
 */
object CrashDialog {
    fun show(strings: ProductStrings, logs: File, openFolder: (File) -> Unit) {
        if (GraphicsEnvironment.isHeadless()) return
        try {
            val options = arrayOf<Any>(strings.openLogFolder, strings.close)
            val body = "<html><body style='width: 320px'>${escape(strings.crashBody)}</body></html>"
            val pane = JOptionPane(body, JOptionPane.ERROR_MESSAGE, JOptionPane.DEFAULT_OPTION, null, options, strings.close)
            if (strings === ProductStrings.He) pane.applyComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT)
            val dialog = pane.createDialog(null, strings.crashTitle)
            dialog.isAlwaysOnTop = true
            dialog.isVisible = true   // modal: returns when the user chose
            dialog.dispose()
            if (pane.value == strings.openLogFolder) openFolder(logs)
        } catch (t: Throwable) {
            MikeLog.logger("mike.crash").log(Level.WARNING, "The crash dialog failed", t)
        }
    }

    private fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
