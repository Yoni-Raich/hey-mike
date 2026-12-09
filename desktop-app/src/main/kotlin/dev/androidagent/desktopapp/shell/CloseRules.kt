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

import dev.androidagent.desktop.env.UiPrefs

/** What the close button does. */
enum class CloseAction { HIDE, HIDE_WITH_NOTICE, QUIT }

/**
 * The close button (DESIGN §7): `closeToTray` and a tray that works hide the window, with the one-time notice when it
 * was not shown yet; otherwise Mike quits. Task E12 fills it; until then the close button quits.
 */
object CloseRules {
    fun onClose(prefs: UiPrefs, traySupported: Boolean, noticeShown: Boolean): CloseAction = CloseAction.QUIT
}
