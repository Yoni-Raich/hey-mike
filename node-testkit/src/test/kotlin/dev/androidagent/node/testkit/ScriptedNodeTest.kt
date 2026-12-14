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

package dev.androidagent.node.testkit

import dev.androidagent.node.ChatState
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.Draft
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameChat
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.StageChatFile
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScriptedNodeTest {
    private suspend fun ScriptedNode.newChat(intentId: String): String =
        (perform(CreateChat(intentId)) as IntentResult.Accepted).value!!

    @Test
    fun anIntentIdActsOnce() = runTest {
        val node = ScriptedNode()
        val first = node.perform(CreateChat("i1"))
        val second = node.perform(CreateChat("i1"))
        assertEquals(first, second)
        val chatId = (first as IntentResult.Accepted).value
        assertEquals(listOf(chatId), node.state.value.chats.map { it.id })
    }

    @Test
    fun anIntentIdActsOnceUnderConcurrentCalls() = runBlocking(Dispatchers.Default) {
        val node = ScriptedNode()
        val repeated = (1..50).map { async { node.perform(CreateChat("same")) } }
        val distinct = (1..50).map { n -> async { node.perform(CreateChat("other-$n")) } }
        assertEquals(1, repeated.awaitAll().toSet().size)
        distinct.awaitAll()
        assertEquals(51, node.state.value.chats.size)
        assertEquals(51, node.state.value.chats.map { it.id }.toSet().size)
        assertEquals(51, node.performed.size)
    }

    @Test
    fun anUnknownChatIsRefused() = runTest {
        val result = ScriptedNode().perform(RenameChat("i2", "nope", "x"))
        assertTrue(result is IntentResult.Refused)
        assertEquals(RefusalCode.NOT_FOUND, (result as IntentResult.Refused).code)
    }

    @Test
    fun aDeletedChatTellsItsCollectors() = runTest {
        val node = ScriptedNode()
        val chatId = node.newChat("i1")
        val seen = mutableListOf<ChatState>()
        val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { node.chat(chatId).toList(seen) }
        assertFalse(seen.single().gone)
        node.perform(DeleteChat("i2", chatId))
        assertTrue(seen.last().gone)
        assertTrue(collector.isCompleted)
        assertTrue(node.state.value.chats.none { it.id == chatId })
    }

    @Test
    fun aChatNeverCreatedIsGone() = runTest {
        assertTrue(ScriptedNode().chat("nope").first().gone)
    }

    @Test
    fun aLateCollectorGetsTheCurrentChat() = runTest {
        val node = ScriptedNode()
        node.setChat("c") { it.copy(planMode = true) }
        val chat = node.chat("c")
        node.setChat("c") { it.copy(summary = it.summary!!.copy(title = "Later")) }
        val current = chat.first()
        assertTrue(current.planMode)
        assertEquals("Later", current.summary!!.title)
    }

    @Test
    fun theChatListFollowsTheChats() = runTest {
        val node = ScriptedNode()
        node.setChat("c") { it.copy(summary = it.summary!!.copy(title = "T")) }
        assertEquals("T", node.state.value.chats.single { it.id == "c" }.title)
        assertEquals(node.state.value.chats.single(), node.chat("c").first().summary)
        node.removeChat("c")
        assertTrue(node.state.value.chats.isEmpty())
    }

    @Test
    fun submitWhileIdleAppendsTheMessageAndClearsTheDraft() = runTest {
        val node = ScriptedNode()
        val chatId = node.newChat("i1")
        val file = FileRef(chatId = chatId, root = FileRoot.CHAT, path = "notes/a.txt", name = "a.txt", sizeBytes = 3)
        node.perform(SaveDraft("i2", chatId, "hello"))
        node.perform(StageChatFile("i3", chatId, file))
        val before = node.chat(chatId).first()
        assertEquals("hello", before.draft.text)
        assertEquals(listOf(file), before.staged)

        val result = node.perform(Submit("i4", chatId, "hello")) as IntentResult.Accepted
        val after = node.chat(chatId).first()
        val message = after.messages.single()
        assertNull(result.value)
        assertFalse(message.steered)
        assertEquals(MessageRole.USER, message.role)
        assertEquals("hello", message.text)
        assertEquals(listOf(file), message.attachments)
        assertTrue(after.staged.isEmpty())
        assertEquals("", after.draft.text)
        assertEquals(before.draft.version, after.draft.version)
        assertFalse(after.summary!!.blank)
        assertFalse(after.composer.canChangeFolder)
    }

    @Test
    fun aDeliveryThatIsNotOfferedIsRefused() = runTest {
        val node = ScriptedNode()
        val chatId = node.newChat("i1")
        val result = node.perform(Submit("i2", chatId, "hi", delivery = Delivery.STEER))
        assertEquals(RefusalCode.INVALID, (result as IntentResult.Refused).code)
        assertTrue(node.chat(chatId).first().messages.isEmpty())
    }

    @Test
    fun stopHoldsThatChatsQueueOnly() = runTest {
        val node = ScriptedNode()
        node.setLive("a") { it.copy(queued = listOf(QueuedItem("qa", "a", "one"))) }
        node.setLive("b") { it.copy(queued = listOf(QueuedItem("qb", "b", "two"))) }
        node.perform(StopChat("i1", "a"))
        node.settle("a")
        val a = node.chat("a").first()
        val b = node.chat("b").first()
        assertTrue(a.queued.single().held)
        assertTrue(a.queueHeld)
        assertFalse(b.queued.single().held)
        assertFalse(b.queueHeld)
        assertTrue(node.state.value.queue.single { it.id == "qa" }.held)
        assertFalse(node.state.value.queue.single { it.id == "qb" }.held)
    }

    @Test
    fun theOutcomeQueryAnswersWhatPerformReturned() = runTest {
        val node = ScriptedNode()
        val created = node.perform(CreateChat("i1"))
        val refused = node.perform(RenameChat("i2", "nope", "x"))
        assertEquals(created, (node.ask(Query.Outcome("i1")) as QueryResult.Outcome).result)
        assertEquals(refused, (node.ask(Query.Outcome("i2")) as QueryResult.Outcome).result)
        assertNull((node.ask(Query.Outcome("never")) as QueryResult.Outcome).result)
    }

    @Test
    fun everyIntentIsRecordedOnce() = runTest {
        val node = ScriptedNode()
        val create = CreateChat("i1")
        val refused = RenameChat("i2", "nope", "x")
        node.perform(create)
        node.perform(refused)
        val snapshot = node.performed
        node.perform(create)
        assertEquals(listOf(create, refused), node.performed)
        node.perform(CreateChat("i3"))
        assertEquals(listOf(create, refused), snapshot)
    }

    @Test
    fun aChatsReaderNeverSeesTheListBehindIt() = runTest {
        val node = ScriptedNode()
        node.setChat("c") { it }
        val mismatches = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            node.chat("c").collect { chat ->
                val listed = node.state.value.chats.singleOrNull { it.id == "c" }
                if (!chat.gone && listed != chat.summary) mismatches += "${chat.summary?.title} vs ${listed?.title}"
            }
        }
        for (n in 1..3) node.setChat("c") { it.copy(summary = it.summary!!.copy(title = "T$n")) }
        node.perform(SaveDraft("i1", "c", "x"))
        assertEquals(emptyList<String>(), mismatches)
    }

    @Test
    fun setStateNeverShowsTheCallersChats() = runTest {
        val node = ScriptedNode()
        node.setChat("c") { it }
        val seen = mutableListOf<Int>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { node.state.collect { seen += it.chats.size } }
        node.setState { it.copy(chats = emptyList(), problem = "x") }
        assertEquals("x", node.state.value.problem)
        assertEquals(listOf(1), seen.distinct())
    }

    @Test
    fun aCancelledFirstHandlingForgetsTheId() = runTest {
        val node = ScriptedNode()
        var calls = 0
        node.onIntent {
            calls++
            if (calls == 1) awaitCancellation()
            null
        }
        val first = launch { node.perform(CreateChat("i1")) }
        runCurrent()
        first.cancel()
        runCurrent()
        val again = node.perform(CreateChat("i1"))
        assertTrue(again is IntentResult.Accepted)
        assertEquals(1, node.state.value.chats.size)
        assertEquals(listOf("i1"), node.performed.map { it.id })
        assertEquals(again, (node.ask(Query.Outcome("i1")) as QueryResult.Outcome).result)
    }

    @Test
    fun saveDraftKeepsTheDraftVersion() = runTest {
        val node = ScriptedNode()
        node.setChat("c") { it.copy(draft = Draft(text = "old", version = 3)) }
        node.perform(SaveDraft("i1", "c", "new"))
        assertEquals(Draft(text = "new", version = 3), node.chat("c").first().draft)
    }

    @Test
    fun theFilesQueryAnswersTheLocalFilesOfThatFolder() = runTest {
        val node = ScriptedNode(clock = { 77L })
        node.setChat("c") { it }
        val top = FileRef("c", FileRoot.PROJECT, "a.txt", "a.txt", 1)
        val nested = FileRef("c", FileRoot.PROJECT, "src/b.kt", "b.kt", 2)
        val deeper = FileRef("c", FileRoot.PROJECT, "src/main/c.kt", "c.kt", 3)
        val otherRoot = FileRef("c", FileRoot.CHAT, "src/d.kt", "d.kt", 4)
        listOf(top, nested, deeper, otherRoot).forEach { node.putLocalFile(it, File("unused-${it.name}")) }

        val src = node.ask(Query.Files("c", FileRoot.PROJECT, "src")) as QueryResult.Files
        assertEquals(listOf(nested), src.entries.map { it.ref })
        assertTrue(src.entries.none { it.isDirectory })
        assertEquals(listOf(77L), src.entries.map { it.modifiedAt })
        val root = node.ask(Query.Files("c", FileRoot.PROJECT)) as QueryResult.Files
        assertEquals(listOf(top), root.entries.map { it.ref })
        assertEquals(File("unused-b.kt"), node.localFile(nested))
        assertNull(node.localFile(FileRef("c", FileRoot.PROJECT, "missing.txt", "missing.txt", 1)))
    }
}
