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

import dev.androidagent.desktopapp.node.DesktopHosts
import dev.androidagent.desktopapp.node.DesktopNodeFactory
import dev.androidagent.desktopapp.tray.TrayEntry
import dev.androidagent.node.Engine
import dev.androidagent.node.local.NodeUpdater
import dev.androidagent.runtime.desktop.DesktopPaths
import java.io.File
import kotlinx.coroutines.CoroutineScope

/**
 * What QA and tests swap in a real start (`ProductApp.run`): the hosts, the engines, the updater, the install step,
 * the terminal sign-in, extra tray entries. Every null keeps the product's own. [onLink] is handed the phone link once
 * it exists, so a QA run can pair without a camera.
 *
 * [install] gets the installer and the SHA-256 the release's `.sha256` named (the one it was checked against).
 */
class ProductOverrides(
    val hosts: ((DesktopPaths) -> DesktopHosts)? = null,
    val factory: DesktopNodeFactory? = null,
    val updater: ((AppFolders, CoroutineScope) -> NodeUpdater)? = null,
    val install: ((msi: File, sha256: String) -> Unit)? = null,
    val terminalSignIn: ((Engine) -> Boolean)? = null,
    val extraTrayEntries: List<TrayEntry> = emptyList(),
    val onLink: (ChatSyncServer) -> Unit = {},
) {
    companion object {
        val None: ProductOverrides = ProductOverrides()
    }
}
