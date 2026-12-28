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

import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.attention.closedToTray
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktopapp.tray.TrayPort

/** What the close button does. */
enum class CloseAction { HIDE, HIDE_WITH_NOTICE, QUIT }

/**
 * The close button (DESIGN §7): `closeToTray` and a tray that works hide the window, with the one-time notice when it
 * was not shown yet; otherwise Mike quits ([QuitFlow]).
 */
object CloseRules {
    fun onClose(prefs: UiPrefs, traySupported: Boolean, noticeShown: Boolean): CloseAction = when {
        !prefs.closeToTray || !traySupported -> CloseAction.QUIT
        noticeShown -> CloseAction.HIDE
        else -> CloseAction.HIDE_WITH_NOTICE
    }
}

/**
 * The window's close button acted out ([CloseRules]): hide; hide and show `Mike is still running in the tray` once
 * (plan 2D's [closedToTray], straight on the tray, so a pause of notifications does not swallow it), which keeps the
 * "shown once" flag in [ui]'s preferences (`UiPrefs.trayNoticeShown`, saved with them); or quit. UI thread.
 *
 * @param trayShown the tray works and its icon is there now (the shell adds it at the node's first READY state); a
 *   window hidden with no icon could only come back through a second start, so without one the button quits.
 */
class CloseButton(
    private val ui: AppState,
    private val strings: () -> MikeStrings,
    private val port: TrayPort,
    private val hide: () -> Unit,
    private val trayShown: () -> Boolean = { port.supported },
) {
    /** [quit] is the quit request ([QuitFlow]) with the state the window shows. */
    fun onClose(quit: () -> Unit) {
        val prefs = ui.prefs
        when (CloseRules.onClose(prefs, trayShown(), prefs.trayNoticeShown)) {
            CloseAction.QUIT -> quit()
            CloseAction.HIDE -> hide()
            CloseAction.HIDE_WITH_NOTICE -> {
                hide()
                val notice = closedToTray(ui, strings())
                if (notice != null) runCatching { port.message(notice.title, notice.body) }
            }
        }
    }
}
