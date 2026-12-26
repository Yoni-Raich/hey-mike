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

import dev.androidagent.core.AgentEngine
import dev.androidagent.core.ChatContext
import dev.androidagent.core.EarlierMessages
import dev.androidagent.core.EngineKind
import dev.androidagent.core.EngineTurn
import dev.androidagent.core.ToolDefinition
import dev.androidagent.node.ChatState
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.ContinueInNewChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.EditAndRun
import dev.androidagent.node.MessageRole
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SetPermission
import dev.androidagent.node.StageFiles
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.uilogic.ChatWords
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** `EditAndRun` and `ContinueInNewChat` on the real node: what goes, what stays, and what the engine is given. */
class EditAndContinueTest : SubmitNodeTest() {
    /**
     * The fake with a history, as the real engines have: a turn's point is `<thread>@<number>`, and a
     * fork is a new thread. [history] replaces what reading the history answers; the points of turns
     * that end are kept only with [keepsPoints], so a chat from before them can be played.
     */
    private class HistoryEngine(
        private val inner: FakeAgentEngine,
        var keepsPoints: Boolean = true,
        var history: (suspend () -> List<EngineTurn>)? = null,
    ) : AgentEngine by inner {
        val forks = mutableListOf<Pair<String, String>>()
        var reads = 0

        override suspend fun turnPoint(threadId: String, turnId: String): String? =
            if (keepsPoints) "$threadId@${inner.turns.count { it.threadId == threadId }}" else null

        override suspend fun earlierTurns(workspace: File, threadId: String): List<EngineTurn> {
            reads++
            history?.let { return it() }
            return inner.turns.filter { it.threadId == threadId }.mapIndexed { i, turn -> EngineTurn("$threadId@${i + 1}", turn.prompt, "ok ${turn.prompt}") }
        }

        override suspend fun forkSession(
            chat: ChatContext, workspace: File, sourceThreadId: String, point: String, model: String?, tools: List<ToolDefinition>,
        ): String? {
            forks += sourceThreadId to point
            return "$point-fork".also { inner.openSession(chat, workspace, it, model, tools) }
        }
    }

    private var engine: HistoryEngine? = null

    private fun history(fake: FakeAgentEngine, keepsPoints: Boolean = true): AgentEngine =
        HistoryEngine(fake, keepsPoints).also { if (fake.kind == EngineKind.CLAUDE) engine = it }

    /** Three finished turns: "one", "two", "three", each answered "ok <word>". */
    private suspend fun LocalNodeHarness.threeWords(id: String): String {
        val chatId = chatOn(EngineKind.CLAUDE, id)
        for (word in listOf("one", "two", "three")) say(chatId, word)
        return chatId
    }

    private suspend fun LocalNodeHarness.say(chatId: String, word: String) {
        script(chatId, ScriptedRun.build { reply("ok $word") })
        accepted(Submit(id(), chatId, word))
        quiet()
    }

    private fun ChatState.said(): List<String> = messages.filter { it.role == MessageRole.USER || it.role == MessageRole.ASSISTANT }.map { it.text }

    private fun ChatState.idOf(text: String): String = messages.single { it.text == text }.id

    private fun notes(name: String = "notes one.txt"): File =
        File(File(temp.root, "הקבצים שלי").apply { mkdirs() }, name).apply { writeText("Buy milk") }

    // ---- Edit and run again ----

    @Test
    fun `an edit removes the message and all after it, and starts one run that goes on from before it`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.threeWords("edit")
        val thread = h.store.getSession(chatId)!!.engineThreadId!!
        h.script(chatId, ScriptedRun.build { reply("ok four") })
        h.accepted(EditAndRun(id(), chatId, h.chat(chatId).idOf("two"), "four"))
        h.quiet()

        assertEquals(listOf("one", "ok one", "four"), h.chat(chatId).said().take(3))
        assertFalse(h.chat(chatId).said().any { it == "two" || it == "ok two" || it == "three" || it == "ok three" })
        assertEquals(4, h.claude.turns.size)
        assertEquals(listOf(thread to "$thread@1"), engine!!.forks)
        val turn = h.claude.turns.last()
        assertEquals("$thread@1-fork", turn.threadId)
        assertEquals("four", turn.prompt)
    }

    @Test
    fun `the first message can be edited, and the engine starts anew`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.threeWords("first")
        val thread = h.store.getSession(chatId)!!.engineThreadId!!
        h.accepted(EditAndRun(id(), chatId, h.chat(chatId).idOf("one"), "start over"))
        h.quiet()
        assertEquals(listOf("start over"), h.chat(chatId).userTexts())
        assertTrue(engine!!.forks.isEmpty())
        assertNotEquals(thread, h.claude.turns.last().threadId)
        assertEquals("start over", h.claude.turns.last().prompt)
    }

    @Test
    fun `a chat without kept points finds the place in the engine's history`() = runTest {
        val h = harness(wrap = { history(it, keepsPoints = false) })
        val chatId = h.threeWords("old")
        val thread = h.store.getSession(chatId)!!.engineThreadId!!
        h.accepted(EditAndRun(id(), chatId, h.chat(chatId).idOf("three"), "four"))
        h.quiet()
        assertEquals(1, engine!!.reads)
        assertEquals(listOf(thread to "$thread@2"), engine!!.forks)
        assertEquals(listOf("one", "two", "four"), h.chat(chatId).userTexts())
    }

    @Test
    fun `an engine with no history is given the earlier messages as text`() = runTest {
        val h = harness()
        val chatId = h.threeWords("text")
        h.accepted(EditAndRun(id(), chatId, h.chat(chatId).idOf("two"), "four"))
        h.quiet()
        val prompt = h.claude.turns.last().prompt
        assertTrue(prompt, "one" in prompt && prompt.trimEnd().endsWith("four"))
        assertFalse(prompt, "three" in prompt)
        assertEquals(listOf("one", "four"), h.chat(chatId).userTexts())
    }

    @Test
    fun `an engine that cannot be reached, or does not answer, leaves the chat whole`() = runTest {
        val h = harness(wrap = { history(it, keepsPoints = false) })
        val chatId = h.threeWords("unreachable")
        val before = h.chat(chatId)
        engine!!.history = { error("The computer is not connected.") }
        val failed = h.refused(EditAndRun(id(), chatId, before.idOf("two"), "four"))
        assertEquals(RefusalCode.FAILED, failed.code)
        assertEquals("The computer is not connected.", failed.message)

        engine!!.history = { awaitCancellation() }
        val started = h.now()
        assertEquals(RefusalCode.FAILED, h.refusal(EditAndRun(id(), chatId, before.idOf("two"), "four")))
        assertTrue(h.now() - started <= EarlierMessages.HISTORY_WAIT_MILLIS + 1_000)
        h.quiet()
        assertEquals(before.messages, h.chat(chatId).messages)
        assertEquals(3, h.claude.turns.size)
    }

    @Test
    fun `a chat that is working, or has a message queued, is not edited and nothing of it changes`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.threeWords("busy")
        h.accepted(SaveDraft(id(), chatId, "half a thought"))
        h.accepted(StageFiles(id(), chatId, listOf(notes().absolutePath)))
        h.script(chatId, ScriptedRun.build { thinking(60_000); reply("ok long") })
        // The staged file goes with this one; another waits for the edit.
        h.accepted(Submit(id(), chatId, "long"))
        h.advance(1_000)
        h.accepted(StageFiles(id(), chatId, listOf(notes("two.txt").absolutePath)))
        val before = h.chat(chatId)
        val edit = EditAndRun(id(), chatId, before.idOf("two"), "four")
        val live = h.refused(edit)
        assertEquals(RefusalCode.BUSY, live.code)
        assertEquals("Mike is working in this chat. Stop it first, or continue in a new chat.", live.message)
        val after = h.chat(chatId)
        assertEquals(before.userTexts(), after.userTexts())
        assertEquals(before.draft, after.draft)
        assertEquals(before.staged, after.staged)
        assertEquals(4, h.claude.turns.size)

        h.accepted(Submit(id(), chatId, "next", Delivery.QUEUE))
        assertEquals(RefusalCode.BUSY, h.refusal(edit.copy(id = id())))
        assertEquals(1, h.chat(chatId).queued.size)
    }

    @Test
    fun `only a message of the user's own that is still there can be edited, with some text`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.threeWords("which")
        val chat = h.chat(chatId)
        assertEquals(RefusalCode.INVALID, h.refusal(EditAndRun(id(), chatId, chat.idOf("ok one"), "four")))
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(EditAndRun(id(), chatId, "gone", "four")))
        assertEquals(RefusalCode.INVALID, h.refusal(EditAndRun(id(), chatId, chat.idOf("two"), "  ")))
        assertEquals(RefusalCode.INVALID, h.refusal(EditAndRun(id(), chatId, chat.idOf("two"), "four", skill = "no-such")))
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(EditAndRun(id(), "no-chat", chat.idOf("two"), "four")))
        assertEquals(chat.messages, h.chat(chatId).messages)
        assertEquals(3, h.claude.turns.size)
    }

    @Test
    fun `an edit is never a command, and leaves the draft`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.threeWords("slash")
        h.accepted(SaveDraft(id(), chatId, "/stop"))
        val draft = h.chat(chatId).draft
        h.accepted(EditAndRun(id(), chatId, h.chat(chatId).idOf("two"), "/stop"))
        h.quiet()
        assertEquals("/stop", h.claude.turns.last().prompt)
        assertEquals(listOf("one", "/stop"), h.chat(chatId).userTexts())
        assertEquals(draft, h.chat(chatId).draft)
    }

    @Test
    fun `an edit keeps the files it names and takes the staged ones, and refuses one that is gone`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.chatOn(EngineKind.CLAUDE, "files")
        h.accepted(StageFiles(id(), chatId, listOf(notes().absolutePath)))
        h.say(chatId, "read it")
        val message = h.chat(chatId).messages.first { it.role == MessageRole.USER }
        val old = message.attachments.single()
        h.accepted(StageFiles(id(), chatId, listOf(notes("two.txt").absolutePath)))
        h.accepted(EditAndRun(id(), chatId, message.id, "read both", listOf(old)))
        h.quiet()
        val edited = h.chat(chatId).messages.single { it.role == MessageRole.USER }
        assertEquals(listOf("notes one.txt", "two.txt"), edited.attachments.map { it.name })
        assertTrue(h.chat(chatId).staged.isEmpty())

        assertTrue(h.node.localFile(old)!!.delete())
        val gone = h.refused(EditAndRun(id(), chatId, edited.id, "again", listOf(old)))
        assertEquals(RefusalCode.NOT_FOUND, gone.code)
        assertEquals(edited.id, h.chat(chatId).messages.single { it.role == MessageRole.USER }.id)
        val other = h.chatOn(EngineKind.CLAUDE, "other")
        assertEquals(RefusalCode.INVALID, h.refusal(EditAndRun(id(), chatId, edited.id, "again", listOf(old.copy(chatId = other)))))
    }

    @Test
    fun `an edited chat is still cut after a restart, and goes on in the new thread`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.threeWords("restart")
        h.accepted(EditAndRun(id(), chatId, h.chat(chatId).idOf("two"), "four"))
        h.quiet()
        val thread = h.store.getSession(chatId)!!.engineThreadId
        h.restart()
        h.quiet()
        h.say(chatId, "five")
        assertEquals(listOf("one", "four", "five"), h.chat(chatId).userTexts())
        assertEquals(thread, h.claude.turns.last().threadId)
    }

    // ---- Continue in a new chat ----

    @Test
    fun `a new chat holds the messages up to the reply, and the first chat stays as it was`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.threeWords("fork")
        val before = h.chat(chatId)
        val thread = h.store.getSession(chatId)!!.engineThreadId!!
        val newId = h.accepted(ContinueInNewChat(id(), chatId, before.idOf("ok two"))).value!!
        h.quiet()
        val new = h.chat(newId)
        assertEquals(listOf("one", "ok one", "two", "ok two"), new.said())
        assertEquals(ChatWords.continuedFrom(h.store.getSession(chatId)!!.title), new.messages.last().text)
        assertEquals(MessageRole.NOTE, new.messages.last().role)
        assertEquals("", new.draft.text)
        assertEquals(3, h.claude.turns.size)

        h.say(newId, "other")
        assertEquals(listOf(thread to "$thread@2"), engine!!.forks)
        h.say(chatId, "four")
        assertEquals(thread, h.claude.turns.last().threadId)
        assertEquals(before.messages, h.chat(chatId).messages.take(before.messages.size))
        assertEquals(listOf("one", "two", "other"), h.chat(newId).userTexts())
    }

    @Test
    fun `from the user's own message its words and files wait in the new chat`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.chatOn(EngineKind.CLAUDE, "own")
        h.accepted(StageFiles(id(), chatId, listOf(notes().absolutePath)))
        h.say(chatId, "read it")
        val message = h.chat(chatId).messages.first { it.role == MessageRole.USER }
        val newId = h.accepted(ContinueInNewChat(id(), chatId, message.id)).value!!
        h.quiet()
        // Only a note and a draft: closing the chat unsent must not lose them.
        h.accepted(CloseBlankChat(id(), newId))
        h.quiet()
        val new = h.chat(newId)
        assertTrue(new.userTexts().isEmpty())
        assertEquals("read it", new.draft.text)
        val staged = new.staged.single()
        assertEquals("notes one.txt", staged.name)
        assertEquals(newId, staged.chatId)
        assertTrue(h.node.localFile(staged)!!.canonicalPath.startsWith(h.store.privateFolder(newId).canonicalPath))
        assertEquals(1, h.claude.turns.size)
    }

    @Test
    fun `a new chat keeps the level of the first from this computer, and asks from another device`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.threeWords("level")
        h.accepted(SetPermission(id(), chatId, PermissionLevel.FULL))
        val at = h.chat(chatId).idOf("ok one")
        val here = h.accepted(ContinueInNewChat(id(), chatId, at)).value!!
        val remote = h.accepted(ContinueInNewChat(id(), chatId, at), Origin.Remote("phone-ui")).value!!
        h.quiet()
        assertEquals(PermissionLevel.FULL, h.chat(here).permission)
        assertEquals(PermissionLevel.ASK, h.chat(remote).permission)
    }

    @Test
    fun `a chat that works can be continued from a finished message, not from the answer being written`() = runTest {
        val h = harness(wrap = ::history)
        val chatId = h.threeWords("working")
        h.script(chatId, ScriptedRun.build { reply("so far"); thinking(60_000); reply("ok long") })
        h.accepted(Submit(id(), chatId, "long"))
        h.advance(1_000)
        val chat = h.chat(chatId)
        val chats = h.store.sessions.value.size
        assertEquals(RefusalCode.BUSY, h.refusal(ContinueInNewChat(id(), chatId, chat.idOf("so far"))))
        assertEquals(chats, h.store.sessions.value.size)
        val newId = h.accepted(ContinueInNewChat(id(), chatId, chat.idOf("ok one"))).value!!
        assertEquals(listOf("one", "ok one"), h.chat(newId).said())
        h.quiet()
        assertNotNull(h.chat(chatId).messages.lastOrNull { it.text == "ok long" })
    }

    @Test
    fun `a new chat that cannot be made leaves nothing behind`() = runTest {
        val h = harness(wrap = { history(it, keepsPoints = false) })
        val chatId = h.threeWords("fails")
        val chats = h.store.sessions.value.map { it.id }
        engine!!.history = { error("The computer is not connected.") }
        val refused = h.refused(ContinueInNewChat(id(), chatId, h.chat(chatId).idOf("ok two")))
        assertEquals(RefusalCode.FAILED, refused.code)
        assertNull(refused.message.takeIf { it != "The computer is not connected." })
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(ContinueInNewChat(id(), chatId, "gone")))
        assertEquals(chats, h.store.sessions.value.map { it.id })
    }
}
