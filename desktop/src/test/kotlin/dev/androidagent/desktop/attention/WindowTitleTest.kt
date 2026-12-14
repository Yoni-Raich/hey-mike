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

import dev.androidagent.desktop.attention.Chats.chat
import dev.androidagent.desktop.attention.Chats.node
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.uilogic.RLM
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowTitleTest {
    private val en = MikeStrings.of(Language.ENGLISH)
    private val he = MikeStrings.of(Language.HEBREW)

    private val none = node(chat("a", ChatStatus.WORKING), chat("b", ChatStatus.DONE, unread = false))
    private val one = node(chat("a", ChatStatus.NEEDS_APPROVAL, detail = "git push"), chat("b", ChatStatus.WORKING))
    private val two = node(chat("a", ChatStatus.NEEDS_APPROVAL), chat("b", ChatStatus.NEEDS_ANSWER), chat("c", ChatStatus.IDLE))

    @Test
    fun `no one, one, two`() {
        assertEquals("Mike", windowTitle(none, en))
        assertEquals("Mike — 1 needs you", windowTitle(one, en))
        assertEquals("Mike — 2 need you", windowTitle(two, en))

        assertEquals("Mike", windowTitle(none, he))
        assertEquals("${RLM}Mike — אחד צריך אותך", windowTitle(one, he))
        assertEquals("${RLM}Mike — שניים צריכים אותך", windowTitle(two, he))
    }

    @Test
    fun `helpers are not counted - only chats whose parent is null`() {
        val state = node(
            chat("parent", ChatStatus.NEEDS_ANSWER),
            chat("helper", ChatStatus.NEEDS_ANSWER, parent = "parent"),
            chat("helper-2", ChatStatus.NEEDS_APPROVAL, parent = "parent"),
        )
        assertEquals("Mike — 1 needs you", windowTitle(state, en))
    }

    @Test
    fun `an unread failure needs you, as the node decides`() {
        assertEquals("Mike — 1 needs you", windowTitle(node(chat("f", ChatStatus.FAILED, unread = true)), en))
        assertEquals("Mike", windowTitle(node(chat("f", ChatStatus.FAILED, unread = false)), en))
    }

    @Test
    fun `the samples - busy needs you, empty does not`() {
        assertEquals("Mike", windowTitle(SampleNodes.empty().state.value, en))
        val busy = SampleNodes.busy().state.value
        val count = busy.chats.count { it.needsYou && it.parentChatId == null }
        assertTrue(count > 1)
        assertEquals("Mike — $count need you", windowTitle(busy, en))
    }

    @Test
    fun `the title is one line with no control characters`() {
        for (strings in listOf(en, he)) {
            val title = windowTitle(two, strings)
            assertTrue(title, title.none { Character.isISOControl(it) })
        }
    }
}
