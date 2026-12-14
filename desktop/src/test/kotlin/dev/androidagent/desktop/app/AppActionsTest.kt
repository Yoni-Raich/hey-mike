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

package dev.androidagent.desktop.app

import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.env.isOpenableLink
import dev.androidagent.desktop.testing.FakePlatform
import dev.androidagent.desktop.testing.testEnvironment
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.StopAll
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppActionsTest {
    private val platform = FakePlatform()
    private val env = testEnvironment(platform = platform)

    private fun TestScope.actions(node: ScriptedNode, prefs: UiPrefs = UiPrefs(openPanes = listOf("c1"))) =
        AppActions(NodeClient(node, backgroundScope, env), AppState(prefs), env)

    private fun node() = ScriptedNode().apply {
        setChat("c1") { it.copy(summary = it.summary!!.copy(unread = true)) }
        setChat("c2") { it }
        setChat("c3") { it.copy(summary = it.summary!!.copy(unread = true)) }
    }

    @Test
    fun `delete asks first, then deletes and says so`() = runTest {
        val node = node()
        val actions = actions(node)
        actions.deleteChat("c1")
        assertEquals(Surface.Dialog(DeleteChatDialog("c1")), actions.state.surface)
        assertTrue(node.performed.isEmpty())

        actions.confirmDeleteChat("c1")
        assertNull(actions.state.surface)
        runCurrent()
        assertEquals(listOf("c1"), node.performed.filterIsInstance<DeleteChat>().map { it.chatId })
        assertEquals(listOf("Chat deleted"), actions.state.toasts.map { it.text })
    }

    @Test
    fun `a refused delete shows no toast`() = runTest {
        val node = node()
        node.onIntent { IntentResult.Refused(it.id, RefusalCode.BUSY, "The chat is working.") }
        val actions = actions(node)
        actions.confirmDeleteChat("c1")
        runCurrent()
        assertTrue(actions.state.toasts.isEmpty())
    }

    @Test
    fun `copy puts the text on the clipboard and says Copied in the interface language`() = runTest {
        val actions = actions(node(), UiPrefs(language = Language.HEBREW))
        actions.copy("שלום world")
        assertEquals(listOf("שלום world"), platform.copied)
        assertEquals(listOf("הועתק"), actions.state.toasts.map { it.text })
    }

    @Test
    fun `mark all read sends one MarkSeen per unread chat`() = runTest {
        val node = node()
        val actions = actions(node)
        runCurrent()
        actions.markAllRead()
        runCurrent()
        assertEquals(setOf("c1", "c3"), node.performed.filterIsInstance<MarkSeen>().map { it.chatId }.toSet())
        assertEquals(2, node.performed.size)
    }

    @Test
    fun `stop all and new chat`() = runTest {
        val node = node()
        val actions = actions(node)
        actions.state.open(Surface.Dialog(StopAllDialog))
        actions.stopAll()
        assertNull(actions.state.surface)
        runCurrent()
        assertEquals(1, node.performed.filterIsInstance<StopAll>().size)
        actions.newChat()
        assertEquals(Surface.NewChat, actions.state.surface)
    }

    @Test
    fun `only http and https links open`() {
        for (url in listOf("https://example.com/a?b=c", "http://example.com", "HTTPS://EXAMPLE.COM/")) {
            assertTrue(url, isOpenableLink(url))
            assertTrue(url, platform.openLink(url))
        }
        for (url in listOf(
            "file:///C:/Windows/System32/calc.exe", "javascript:alert(1)", "C:\\Windows\\notepad.exe", "ftp://example.com",
            "mailto:a@example.com", "https://", "https:///path", "https://exa mple.com", "https://example.com/\n", "", "example.com",
            "ms-settings:privacy", "\\\\server\\share",
        )) {
            assertFalse(url, isOpenableLink(url))
            assertFalse(url, platform.openLink(url))
        }
        assertEquals(3, platform.opened.size)
    }
}
