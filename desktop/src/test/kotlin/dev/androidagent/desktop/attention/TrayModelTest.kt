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

class TrayModelTest {
    private val en = MikeStrings.of(Language.ENGLISH)
    private val he = MikeStrings.of(Language.HEBREW)

    private val busy = node(
        chat("q", ChatStatus.NEEDS_ANSWER, title = "Module question", since = 2_000),
        chat("a", ChatStatus.NEEDS_APPROVAL, title = "Release v0.9.0", detail = "git tag v0.9.0", since = 1_000),
        chat("w1", ChatStatus.WORKING),
        chat("w2", ChatStatus.STARTING),
        chat("w3", ChatStatus.STOPPING),
        chat("h", ChatStatus.NEEDS_ANSWER, parent = "q"),
        chat("hw", ChatStatus.WORKING, parent = "w1"),
        chat("i", ChatStatus.IDLE),
    )

    @Test
    fun `the tooltip counts as the design says`() {
        val model = TrayModel(busy, en)
        assertEquals(2, model.needYou)
        assertEquals(3, model.working)
        assertEquals("Mike — 2 need you · 3 working", model.tooltip)
        assertEquals("${RLM}Mike — שניים צריכים אותך · 3 עובדים", TrayModel(busy, he).tooltip)

        assertEquals("Mike", TrayModel(node(chat("i")), en).tooltip)
        assertEquals("Mike", TrayModel(node(chat("i")), he).tooltip)
        assertEquals("Mike — 1 needs you", TrayModel(node(chat("a", ChatStatus.QUEUE_HELD)), en).tooltip)
        assertEquals("Mike — 1 working", TrayModel(node(chat("w", ChatStatus.WAITING_FOR_RESET)), en).tooltip)
        assertEquals("${RLM}Mike — אחד עובד", TrayModel(node(chat("w", ChatStatus.WORKING)), he).tooltip)
    }

    @Test
    fun `Stop all is present only when something works`() {
        fun actions(model: TrayModel) = model.items.filterIsInstance<TrayItem.Action>().map { it.action }
        assertTrue(TrayAction.STOP_ALL in actions(TrayModel(busy, en)))
        val quiet = node(chat("a", ChatStatus.NEEDS_APPROVAL), chat("i"))
        assertEquals(listOf(TrayAction.OPEN, TrayAction.NEW_CHAT, TrayAction.PAUSE_NOTIFICATIONS, TrayAction.SETTINGS, TrayAction.QUIT), actions(TrayModel(quiet, en)))
        assertEquals(
            listOf(TrayAction.OPEN, TrayAction.NEW_CHAT, TrayAction.STOP_ALL, TrayAction.PAUSE_NOTIFICATIONS, TrayAction.SETTINGS, TrayAction.QUIT),
            actions(TrayModel(busy, en)),
        )
        // A helper that works is something Stop all stops, though the counts leave it out.
        val helper = TrayModel(node(chat("p"), chat("h", ChatStatus.WORKING, parent = "p")), en)
        assertEquals(0, helper.working)
        assertTrue(TrayAction.STOP_ALL in actions(helper))
    }

    @Test
    fun `the needy chats come oldest first`() {
        val chats = TrayModel(busy, en).items.filterIsInstance<TrayItem.Chat>()
        assertEquals(listOf("a", "q"), chats.map { it.chatId })
        assertEquals("${fsi("Release v0.9.0")} — Needs approval", chats[0].label)
        assertEquals("${fsi("Module question")} — Question waiting", chats[1].label)
    }

    @Test
    fun `the menu reads as the design draws it`() {
        val labels = TrayModel(busy, en).items.map {
            when (it) {
                is TrayItem.Action -> it.label
                is TrayItem.Chat -> "chat:${it.chatId}"
                is TrayItem.Header -> "# ${it.label}"
                TrayItem.Separator -> "---"
            }
        }
        assertEquals(
            listOf("Open Mike", "---", "# Needs you", "chat:a", "chat:q", "# Working · 3", "---", "New chat", "Stop all…", "Pause notifications for 1 hour", "Settings", "Quit Mike"),
            labels,
        )
        val empty = TrayModel(node(), en).items.map { (it as? TrayItem.Action)?.label ?: it.toString() }
        assertEquals(listOf("Open Mike", "Separator", "New chat", "Pause notifications for 1 hour", "Settings", "Quit Mike"), empty)
    }

    @Test
    fun `labels are one line, cut, and right to left in Hebrew`() {
        val long = node(chat("a", ChatStatus.NEEDS_APPROVAL, title = "A very long title\nwith a second line " + "x".repeat(200)))
        val label = TrayModel(long, en).items.filterIsInstance<TrayItem.Chat>().single().label
        assertTrue(label, label.none { Character.isISOControl(it) })
        assertTrue(label, label.length < 90)
        val hebrew = TrayModel(busy, he)
        for (item in hebrew.items) {
            val text = when (item) {
                is TrayItem.Action -> item.label
                is TrayItem.Chat -> item.label
                is TrayItem.Header -> item.label
                TrayItem.Separator -> continue
            }
            assertTrue(text, text.startsWith(RLM) || text.first() in '֐'..'׿')
        }
    }

    @Test
    fun `the busy sample - every chat that needs you is listed once`() {
        val state = SampleNodes.busy().state.value
        val model = TrayModel(state, en)
        val needy = state.chats.filter { it.needsYou && it.parentChatId == null }
        assertEquals(needy.size, model.needYou)
        assertEquals(needy.map { it.id }.toSet(), model.items.filterIsInstance<TrayItem.Chat>().map { it.chatId }.toSet())
        assertEquals(state.chats.count { it.inProgress && it.parentChatId == null }, model.working)
    }

    @Test
    fun `an unknown status is neither needy nor working`() {
        val model = TrayModel(node(chat("u", ChatStatus.UNKNOWN)), en)
        assertEquals(0, model.needYou)
        assertEquals(0, model.working)
        assertEquals("Mike", model.tooltip)
    }

    @Test
    fun `the close-to-tray notice is shown once`() {
        val notice = TrayNotice(en)
        assertEquals(dev.androidagent.desktop.env.Notification(null, "Mike is still running in the tray", ""), notice.closedToTray())
        assertEquals(null, notice.closedToTray())
        assertTrue(notice.shown)
        assertEquals(null, TrayNotice(en, shown = true).closedToTray())
        assertEquals("${RLM}Mike ממשיך לפעול במגש", TrayNotice(he).closedToTray()!!.title)
    }
}

/** What `OsText.isolated` writes: text for the system keeps a first-strong isolate (it is never drawn by Compose). */
private fun fsi(text: String): String = "\u2068$text\u2069"
