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

package dev.androidagent.desktopapp.qa

import dev.androidagent.desktopapp.shell.MikeLog
import dev.androidagent.desktopapp.tray.TrayEntry
import java.awt.SystemTray
import java.awt.TrayIcon
import javax.swing.SwingUtilities

/**
 * The tray entries QA adds (`ProductOverrides.extraTrayEntries`): ways to make the failures a user could meet, on
 * purpose. The first one starts a new group of the menu.
 */
object QaHooks {
    private val log = MikeLog.logger("mike.qa")

    val entries: List<TrayEntry> = listOf(
        TrayEntry("QA: throw on the UI thread", separatorBefore = true) {
            log.info("QA: throwing on the UI thread")
            SwingUtilities.invokeLater { throw IllegalStateException("QA: a deliberate error on the UI thread") }
        },
        TrayEntry("QA: throw on a background thread") {
            log.info("QA: throwing on a background thread")
            Thread({ throw IllegalStateException("QA: a deliberate error on a background thread") }, "qa-background").start()
        },
        TrayEntry("QA: show a test notification") {
            log.info("QA: showing a test notification")
            if (SystemTray.isSupported()) {
                SystemTray.getSystemTray().trayIcons.firstOrNull()?.displayMessage("Mike QA", "A test notification.", TrayIcon.MessageType.INFO)
            }
        },
    )
}
