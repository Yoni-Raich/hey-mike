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

package dev.androidagent.desktop.overlays

import androidx.compose.ui.input.key.Key
import dev.androidagent.desktop.app.Chord
import dev.androidagent.desktop.app.Command
import dev.androidagent.node.ChatHit
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.Engine
import dev.androidagent.node.NodeState
import dev.androidagent.node.RecentFolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteModelTest {
    private fun chat(id: String, title: String, needsYou: Boolean = false, parent: String? = null) = ChatSummary(
        id = id, title = title, homeNodeId = "n", engine = Engine.CODEX, createdAt = 0, lastActivityAt = 0,
        parentChatId = parent, needsYou = needsYou, status = if (needsYou) ChatStatus.NEEDS_APPROVAL else ChatStatus.IDLE,
    )

    private fun node(vararg chats: ChatSummary, folders: List<RecentFolder> = emptyList()) =
        NodeState(chats = chats.toList(), recentFolders = folders)

    private val actions = listOf(
        PaletteAction(Command.NEW_CHAT, "New chat", Command.NEW_CHAT.default),
        PaletteAction(Command.SETTINGS, "Settings", Command.SETTINGS.default),
        PaletteAction(Command.ZOOM_RESET, "Reset zoom", Command.ZOOM_RESET.default),
        PaletteAction(Command.KEY_MAP, "Keyboard map", Command.KEY_MAP.default),
        PaletteAction(Command.QUIT, "Quit Mike", Command.QUIT.default),
        PaletteAction(Command.ZOOM_IN, "Zoom in", Command.ZOOM_IN.default),
        PaletteAction(Command.ZOOM_OUT, "Zoom out", Command.ZOOM_OUT.default),
    )
    private val model = PaletteModel(actions)

    private fun ids(group: PaletteGroup): List<String> = group.rows.map {
        when (it) {
            is PaletteRow.Chat -> it.chatId
            is PaletteRow.Folder -> it.path
            is PaletteRow.Action -> it.action.command.name
            is PaletteRow.ShowAll -> "showAll"
        }
    }

    @Test
    fun `the groups come in the design's order and empty ones are absent`() {
        val state = node(
            chat("a", "Build notes"), chat("b", "Fix the build", needsYou = true),
            folders = listOf(RecentFolder("C:\\work\\build-tools", "build-tools", 0)),
        )
        val withAll = model.results("build", state, emptyList()) // no action is named "build"
        assertEquals(listOf(PaletteGroupKind.NEEDS_YOU, PaletteGroupKind.CHATS, PaletteGroupKind.FOLDERS), withAll.map { it.kind })
        val zoom = PaletteModel(actions + PaletteAction(Command.FIND, "Build index", Chord(Key.F))).results("build", state, emptyList())
        assertEquals(PaletteGroupKind.entries.toList(), zoom.map { it.kind })
        assertEquals(listOf(PaletteGroupKind.CHATS), model.results("notes", state, emptyList()).map { it.kind })
        assertTrue(model.results("nothing like it", state, emptyList()).isEmpty())
    }

    @Test
    fun `an empty query lists needy chats first`() {
        val state = node(chat("a", "Recent"), chat("b", "Waits", needsYou = true), chat("h", "Helper", needsYou = true, parent = "a"), chat("c", "Older"))
        val groups = model.results("", state, emptyList())
        assertEquals(listOf(PaletteGroupKind.NEEDS_YOU, PaletteGroupKind.CHATS, PaletteGroupKind.ACTIONS), groups.map { it.kind })
        assertEquals("helpers are left out", listOf("b"), ids(groups[0]))
        assertEquals("the node's order", listOf("a", "c"), ids(groups[1]))
    }

    @Test
    fun `a title match ranks a start-of-word match above a contained one`() {
        val state = node(chat("contained", "Rebuild the cache"), chat("word", "Fix the build"), chat("start", "Build notes"))
        val chats = model.results("build", state, emptyList()).single { it.kind == PaletteGroupKind.CHATS }
        assertEquals(listOf("start", "word", "contained"), ids(chats))
        val word = chats.rows[1] as PaletteRow.Chat
        assertEquals("the match is marked in the title", 8..12, word.titleMatch)
    }

    @Test
    fun `a leading greater-than sign lists only actions and filters them by the rest`() {
        val state = node(chat("a", "Zoom call notes", needsYou = true))
        val only = model.results(">", state, emptyList())
        assertEquals(listOf(PaletteGroupKind.ACTIONS), only.map { it.kind })
        assertEquals("all of them, not cut", actions.size, only.single().rows.size)
        val zoom = model.results("> zoom", state, emptyList())
        assertEquals(listOf("ZOOM_RESET", "ZOOM_IN", "ZOOM_OUT").sorted(), ids(zoom.single()).sorted())
        assertEquals("a start match first", "ZOOM_IN", ids(zoom.single()).first())
        assertTrue(model.results(">nothing", state, emptyList()).isEmpty())
    }

    @Test
    fun `a hit in a message shows under Chats with its line, and a chat matched by title and by message appears once`() {
        val state = node(chat("title", "Queue on desktop"), chat("message", "Fix flaky test"), chat("needy", "Release", needsYou = true))
        val hits = listOf(
            ChatHit("title", "Queue on desktop", snippet = "the queue again", messageId = "m1"),
            ChatHit("message", "Fix flaky test", snippet = "…put both behind one lock in SessionRunQueue.kt…", messageId = "m2"),
            ChatHit("needy", "Release", snippet = "hold the queue", messageId = "m3"),
            ChatHit("gone", "Not in the state", snippet = "queue", messageId = "m4"),
        )
        val groups = model.results("queue", state, hits)
        val chats = groups.single { it.kind == PaletteGroupKind.CHATS }
        assertEquals(listOf("title", "message"), ids(chats))
        assertNull("matched by title: no line", (chats.rows[0] as PaletteRow.Chat).line)
        val hit = chats.rows[1] as PaletteRow.Chat
        assertEquals("…put both behind one lock in SessionRunQueue.kt…", hit.line)
        assertEquals("Queue", hit.line!!.substring(hit.lineMatch!!))
        assertEquals(listOf("needy"), ids(groups.single { it.kind == PaletteGroupKind.NEEDS_YOU }))
        assertFalse("a hit for a chat the state does not hold is dropped", groups.flatMap { ids(it) }.contains("gone"))
    }

    @Test
    fun `each group is cut at five with a Show all row`() {
        val state = node(*(1..7).map { chat("c$it", "Note $it") }.toTypedArray())
        val cut = model.results("note", state, emptyList()).single()
        assertEquals(6, cut.rows.size)
        assertEquals(PaletteRow.ShowAll(PaletteGroupKind.CHATS, 2), cut.rows.last())
        val open = PaletteModel(actions, expanded = setOf(PaletteGroupKind.CHATS)).results("note", state, emptyList()).single()
        assertEquals(7, open.rows.size)
        assertTrue(open.rows.none { it is PaletteRow.ShowAll })
    }

    @Test
    fun `text from the node is made one line, without control or direction marks, and cut`() {
        assertEquals("a b c", PaletteModel.oneLine("a\nb\u202Ec\u0007", 50).replace("  ", " "))
        assertEquals("a b", PaletteModel.oneLine("  a \t\r\n b  ", 50))
        val long = PaletteModel.oneLine("x".repeat(500), 20)
        assertEquals(20, long.length)
        assertTrue(long.endsWith("…"))
        val state = node(chat("evil", "Line one\nLine two\u202E\u2066"))
        val row = model.results("line", state, emptyList()).single().rows.single() as PaletteRow.Chat
        assertEquals("Line one Line two", row.title)
    }
}
