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

package dev.androidagent.desktop.env

import dev.androidagent.node.Engine
import dev.androidagent.problems.ProblemEntry

/** What the product does for the UI that no node and no plain OS call does. */
interface AppControl {
    /** Leave Mike through the product's shutdown. The UI asks first when chats work (the quit dialog). */
    fun quit()

    /** Where the logs are, to show; null when there are none. */
    val logsFolder: String?

    fun openLogsFolder()

    /** Writes a diagnostics bundle; its path, or null when it failed. */
    suspend fun writeDiagnostics(): String?

    /** The problems this computer keeps, newest first. Reads files: never on the UI thread. */
    fun problems(): List<ProblemEntry> = emptyList()

    /** The report on them that the user can copy: no chat text, message or file name is in it. */
    fun problemReport(): String = ""

    fun clearProblems() = Unit

    /** Mike can open a terminal where the user signs in to [engine] inside the engine's own program. */
    fun canSignInInTerminal(engine: Engine): Boolean

    fun signInInTerminal(engine: Engine): Boolean

    /** No product around the UI: quit and openLogsFolder do nothing; logsFolder null; writeDiagnostics null; the two sign-in members false. */
    object None : AppControl {
        override fun quit() = Unit
        override val logsFolder: String? = null
        override fun openLogsFolder() = Unit
        override suspend fun writeDiagnostics(): String? = null
        override fun canSignInInTerminal(engine: Engine): Boolean = false
        override fun signInInTerminal(engine: Engine): Boolean = false
    }
}
