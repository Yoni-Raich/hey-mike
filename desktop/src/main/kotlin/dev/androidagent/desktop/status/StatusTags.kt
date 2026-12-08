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


package dev.androidagent.desktop.status

/**
 * The test tags of the list footer, usage, node phases, no chat open and engine notices (task B2): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 */
object StatusTags {
    /** The root of [ListFooter]. */
    const val listFooter = "status:listFooter"

    /** The root of what [StatusSurfaces] draws. */
    const val statusSurfaces = "status:surfaces"

    /** The root of [NodePhaseScreen]. */
    const val nodePhaseScreen = "status:nodePhase"

    /** The root of [NoChatScreen]. */
    const val noChatScreen = "status:noChat"

    /** The root of the [EngineNotice] of [chatId]. */
    fun engineNotice(chatId: String): String = "status:engineNotice:$chatId"
}
