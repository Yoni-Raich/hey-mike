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

package dev.androidagent.desktop.attention

import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState

/*
 * The counts behind the window title and the tray (DESIGN §3.1, §7). They come from the node's
 * own fields, `needsYou` and `inProgress`, never from `status` (constraints). A helper's need
 * shows on its parent, so only chats whose parent is null count (`ChatSummary.fromHelper`).
 */

/** A chat the counts see: not a helper. */
internal val ChatSummary.topLevel: Boolean get() = parentChatId == null

/** How many chats need the user. */
fun needYouCount(node: NodeState): Int = node.chats.count { it.topLevel && it.needsYou }

/** How many chats work: starting, working, stopping, or waiting for a limit to reset. */
fun workingCount(node: NodeState): Int = node.chats.count { it.topLevel && it.inProgress }

/** `Mike`, or `Mike — 2 need you`; in Hebrew the line reads right to left. Used by [windowTitle]. */
internal fun titleWithCount(needYou: Int, strings: MikeStrings): String {
    val app = strings.core.appName
    if (needYou <= 0) return app
    return OsText.line("$app — ${strings.core.needYou(needYou)}", strings)
}
