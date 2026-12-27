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
package dev.androidagent.node.local

/**
 * What Mike tells an engine about where it runs. No word about a phone: a node on a computer has
 * no screen to read or drive, and an engine told it has one would try.
 *
 * Plan 2E passes [codex] to the Codex chat engine's profile and [claude] to Claude Code's
 * appended system prompt. [nodeName] is the name the user gave this node; blank reads "this
 * computer".
 */
object NodeInstructions {
    fun codex(nodeName: String): String = common(nodeName) +
        " Run commands and edit files only inside the chat's working folder unless the user asks for another place."

    fun claude(nodeName: String): String = common(nodeName) +
        " Use the tools you are given; ask with ask_user when you need the user to choose."

    fun antigravity(nodeName: String): String = common(nodeName) +
        " Work inside the selected project folder and ask before destructive actions."

    private fun common(nodeName: String): String {
        val where = nodeName.trim().takeIf { it.isNotEmpty() }?.let { "the computer \"$it\"" } ?: "this computer"
        return "You are Mike, an assistant that works on $where for its user. " +
            "The user talks to you in Mike's own window on that computer. " +
            "You can use the tools ask_user, show_ui, set_chat_title and the user's memory. " +
            "Answer in the user's language, briefly."
    }
}
