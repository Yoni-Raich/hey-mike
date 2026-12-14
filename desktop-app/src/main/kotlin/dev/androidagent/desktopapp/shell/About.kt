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

import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.node.Engine
import dev.androidagent.node.NodeState

/**
 * What Mike says about itself in a diagnostics bundle (`about.txt`): version, package version, Windows, Java, the
 * root, each engine's runtime stage and version, the node phase. Nothing else: no environment, no account.
 */
fun aboutLines(version: AppVersion, folders: AppFolders, state: NodeState?): List<String> = buildList {
    add("Mike ${version.name} (${version.code})")
    add("Package ${version.packageVersion}")
    add("System ${System.getProperty("os.name").orEmpty()} ${System.getProperty("os.version").orEmpty()}".trimEnd())
    add("Java ${System.getProperty("java.runtime.version").orEmpty()}".trimEnd())
    add("Folder ${folders.paths.root.path}")
    for (engine in listOf(Engine.CODEX, Engine.CLAUDE)) {
        val runtime = state?.engines?.firstOrNull { it.kind == engine }?.runtime
        val name = engine.name.lowercase().replaceFirstChar { it.uppercase() }
        add(if (runtime == null) "$name unknown" else "$name ${runtime.stage}${runtime.version?.let { " $it" }.orEmpty()}")
    }
    add("Node ${state?.phase ?: "unknown"}")
}
