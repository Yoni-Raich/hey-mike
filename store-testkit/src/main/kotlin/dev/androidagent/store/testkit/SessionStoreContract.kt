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

package dev.androidagent.store.testkit

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.ChatTitles
import dev.androidagent.core.EngineKind
import dev.androidagent.core.ForkPoint
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.SessionStore
import dev.androidagent.core.SyncPage
import dev.androidagent.core.TurnPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID

/**
 * The behaviour every [SessionStore] of Hey Mike shares, written once. The
 * phone's store and the desktop's store each run it through a subclass.
 */
abstract class SessionStoreContract {
    /** A store over [root]. Called again with the same folder to reopen it. */
    protected abstract fun open(root: File): SessionStore
    /** Release [store] so that [open] can be called again on the same folder. */
    protected abstract fun close(store: SessionStore)

    private lateinit var root: File
    private val opened = mutableListOf<SessionStore>()
    /** Folders a test made outside [root]. */
    private val outside = mutableListOf<File>()

    @Before fun makeRoot() {
        root = Files.createTempDirectory("session-store-contract").toFile()
    }

    @After fun removeRoot() {
        opened.forEach(::close)
        opened.clear()
        root.deleteRecursively()
        outside.forEach { it.deleteRecursively() }
    }

    private fun store(): SessionStore = open(root).also { opened += it }

    /** Close [store] and open the same folder again, as an app restart does. */
    private fun reopen(store: SessionStore): SessionStore {
        close(store)
        opened -= store
        return store()
    }

    @Test fun aNewChatRunsOnCodexByDefaultAndIsBlank() = runBlocking {
        val store = store()
        val chat = store.createSession()
        assertEquals(EngineKind.CODEX, chat.engine)
        assertFalse(chat.hasMessages)
        assertTrue(chat.titlePending)
        assertEquals("New chat", chat.title)
        assertEquals(chat, store.sessions.value.single { it.id == chat.id })
        assertEquals(chat, store.getSession(chat.id))
    }

    @Test fun `the private folder of a general chat is its workspace`() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val private = store.privateFolder(chat.id)
        assertEquals(store.workspace(chat.id).canonicalFile, private.canonicalFile)
        assertTrue(private.isDirectory)
    }

    @Test fun sessionsAreListedByLatestActivity() = runBlocking {
        val store = store()
        val older = store.createSession()
        val newer = store.createSession()
        store.append(ChatMessage("m1", newer.id, "user", "first", System.currentTimeMillis() + 1_000))
        assertEquals(listOf(newer.id, older.id), store.sessions.value.map { it.id })
        store.append(ChatMessage("m2", older.id, "user", "second", System.currentTimeMillis() + 2_000))
        assertEquals(listOf(older.id, newer.id), store.sessions.value.map { it.id })
        assertTrue(store.getSession(older.id)!!.hasMessages)
    }

    @Test fun aMessageIsAppendedUpdatedAndReadBackInOrder() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.append(ChatMessage("b", chat.id, "user", "question", 10))
        store.append(ChatMessage("a", chat.id, "assistant", "", 10, state = "streaming"))
        assertEquals(listOf("b", "a"), store.messages(chat.id).first().map { it.id })
        store.updateMessage("a", "answer", "complete")
        val messages = store.messages(chat.id).first()
        assertEquals(listOf("question", "answer"), messages.map { it.text })
        assertEquals(listOf("complete", "complete"), messages.map { it.state })
        assertEquals(messages, reopen(store).messages(chat.id).first())
    }

    @Test fun updateMessageDoesNotReorderChats() = runBlocking {
        val store = store()
        val first = store.createSession()
        val second = store.createSession()
        val now = System.currentTimeMillis()
        store.append(ChatMessage("m1", first.id, "assistant", "", now + 1_000, state = "streaming"))
        store.append(ChatMessage("m2", second.id, "user", "later", now + 2_000))
        val before = store.sessions.value
        store.updateMessage("m1", "streamed text", "complete")
        assertEquals(before, store.sessions.value)
        assertEquals(listOf(second.id, first.id), store.sessions.value.map { it.id })
        assertEquals(now + 1_000, store.getSession(first.id)!!.updatedAt)
    }

    @Test fun attachmentPathsSurviveAReopen() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val paths = listOf("/files/a.png", "/files/b c.jpg")
        store.append(ChatMessage("m", chat.id, "user", "look", 5, attachmentPaths = paths))
        assertEquals(paths, reopen(store).messages(chat.id).first().single().attachmentPaths)
    }

    @Test fun aStreamingMessageReadsInterruptedAfterAReopen() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.append(ChatMessage("m", chat.id, "assistant", "half a reply", 5, state = "streaming"))
        val message = reopen(store).messages(chat.id).first().single()
        assertEquals("interrupted", message.state)
        assertEquals("half a reply", message.text)
    }

    @Test fun theEngineOfAChatSurvivesAReopen() = runBlocking {
        val store = store()
        val claude = store.createSession(EngineKind.CLAUDE)
        val codex = store.createSession(EngineKind.CODEX)
        assertEquals(EngineKind.CLAUDE, claude.engine)
        val reopened = reopen(store)
        assertEquals(EngineKind.CLAUDE, reopened.getSession(claude.id)!!.engine)
        assertEquals(EngineKind.CODEX, reopened.getSession(codex.id)!!.engine)
        assertEquals(EngineKind.CLAUDE, reopened.sessions.value.first { it.id == claude.id }.engine)
    }

    @Test fun aChatKeepsOneThreadPerEngineAcrossSwitchesAndReopens() = runBlocking {
        var store = store()
        val chat = store.createSession(EngineKind.CODEX)
        store.setThread(chat.id, "codex-thread")
        store.append(ChatMessage("m1", chat.id, "user", "hello", 10))

        store.setEngine(chat.id, EngineKind.CLAUDE)
        store = reopen(store)
        val onClaude = store.getSession(chat.id)!!
        assertEquals(EngineKind.CLAUDE, onClaude.engine)
        assertNull(onClaude.engineThreadId)
        assertEquals("codex-thread", onClaude.parked[EngineKind.CODEX]?.threadId)
        // Claude has no thread in this chat yet, so it has seen nothing.
        assertEquals(0L, onClaude.catchUpFrom)

        store.setThread(chat.id, "claude-thread")
        store.markCaughtUp(chat.id)
        assertNull(store.getSession(chat.id)!!.catchUpFrom)

        store.setEngine(chat.id, EngineKind.CODEX)
        store = reopen(store)
        val back = store.getSession(chat.id)!!
        assertEquals(EngineKind.CODEX, back.engine)
        assertEquals("codex-thread", back.engineThreadId)
        assertEquals("claude-thread", back.parked[EngineKind.CLAUDE]?.threadId)
        // Codex missed what was said while the chat ran on Claude.
        assertEquals(onClaude.parked[EngineKind.CODEX]?.seenUntil, back.catchUpFrom)
    }

    @Test fun anEmptyChatChangesEngineWithNothingToCatchUp() = runBlocking {
        val store = store()
        val chat = store.createSession(EngineKind.CODEX)
        store.setEngine(chat.id, EngineKind.CLAUDE)
        val moved = store.getSession(chat.id)!!
        assertEquals(EngineKind.CLAUDE, moved.engine)
        assertNull(moved.catchUpFrom)
        assertEquals(emptyMap<EngineKind, Any>(), moved.parked)
    }

    @Test fun setEngineClearsTheModelChoice() = runBlocking {
        val store = store()
        val chat = store.createSession(EngineKind.CODEX)
        store.setModelChoice(chat.id, "model-a", "high")
        store.setEngine(chat.id, EngineKind.CLAUDE)
        val moved = reopen(store).getSession(chat.id)!!
        assertEquals(EngineKind.CLAUDE, moved.engine)
        assertNull(moved.model)
        assertNull(moved.reasoningEffort)
    }

    @Test fun markCaughtUpClearsCatchUpFrom() = runBlocking {
        val store = store()
        val chat = store.createSession(EngineKind.CODEX)
        store.append(ChatMessage("m1", chat.id, "user", "hello", 10))
        store.setEngine(chat.id, EngineKind.CLAUDE)
        assertEquals(0L, store.getSession(chat.id)!!.catchUpFrom)
        store.markCaughtUp(chat.id)
        assertNull(store.getSession(chat.id)!!.catchUpFrom)
        assertNull(reopen(store).getSession(chat.id)!!.catchUpFrom)
    }

    @Test fun whatAnEngineIsOwedReachesBackToTheOldestUntoldMessage() = runBlocking {
        val store = store()
        val chat = store.createSession(EngineKind.CLAUDE)
        store.oweFrom(chat.id, 50)
        store.oweFrom(chat.id, 90)
        assertEquals(50L, store.getSession(chat.id)!!.catchUpFrom)
        store.oweFrom(chat.id, 20)
        val again = reopen(store)
        assertEquals(20L, again.getSession(chat.id)!!.catchUpFrom)
        again.markCaughtUp(chat.id)
        assertNull(again.getSession(chat.id)!!.catchUpFrom)
    }

    @Test fun provisionalAndChosenTitlesSurviveAReopenAndManualNamesAreProtected() = runBlocking {
        var store = store()
        val chat = store.createSession()
        assertTrue(chat.titlePending)
        assertTrue(store.setAutomaticTitle(chat.id, "First request", complete = false))
        store = reopen(store)
        assertEquals("First request", store.getSession(chat.id)!!.title)
        assertTrue(store.getSession(chat.id)!!.titlePending)
        assertTrue(store.setAutomaticTitle(chat.id, "A short topic", complete = true))
        store = reopen(store)
        assertFalse(store.getSession(chat.id)!!.titlePending)
        assertFalse(store.setAutomaticTitle(chat.id, "A later topic", complete = true))
        store.rename(chat.id, "שם שבחרתי")
        assertFalse(store.setAutomaticTitle(chat.id, "An automatic override", complete = true))
        assertEquals("שם שבחרתי", reopen(store).getSession(chat.id)!!.title)
    }

    @Test fun renameNormalizesAndNeverStoresABlankTitle() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.rename(chat.id, "  two   words \n")
        assertEquals("two words", store.getSession(chat.id)!!.title)
        assertFalse(store.getSession(chat.id)!!.titlePending)
        store.rename(chat.id, "   ")
        assertEquals("New chat", store.getSession(chat.id)!!.title)
        store.rename(chat.id, "x".repeat(ChatTitles.MAX_LENGTH + 20))
        assertEquals("x".repeat(ChatTitles.MAX_LENGTH), reopen(store).getSession(chat.id)!!.title)
    }

    @Test fun childLinksAndTaskReceiptsSurviveAReopen() = runBlocking {
        val store = store()
        val parent = store.createSession()
        val child = store.createChildSession(parent.id, EngineKind.CLAUDE, "Read notes")
        assertEquals(parent.id, child.parentSessionId)
        assertFalse(child.titlePending)
        val task = SessionAgentTask("t1", "request", parent.id, "Read notes", "  exact task\n  ",
            EngineKind.CLAUDE, sessionId = child.id, createdAt = 10, status = "running")
        store.saveAgentTask(task)
        val other = task.copy(id = "t2", requestId = "request-2", createdAt = 11)
        store.saveAgentTask(other)
        store.saveAgentTask(task.copy(status = "completed", result = "done"))
        store.setThread(child.id, "child-thread")
        val reopened = reopen(store)
        val read = reopened.getSession(child.id)!!
        assertEquals(parent.id, read.parentSessionId)
        assertEquals("Read notes", read.title)
        assertFalse(read.titlePending)
        assertEquals(EngineKind.CLAUDE, read.engine)
        assertEquals("child-thread", read.engineThreadId)
        assertEquals(setOf(task.copy(status = "completed", result = "done"), other), reopened.loadAgentTasks().toSet())
    }

    @Test fun aChildOfAMissingParentIsRefused() = runBlocking {
        val store = store()
        val missing = UUID.randomUUID().toString()
        assertTrue(runCatching { store.createChildSession(missing, EngineKind.CODEX, "Orphan") }.isFailure)
        assertTrue(store.sessions.value.isEmpty())
    }

    @Test fun aParentLinkThatWouldFormACycleIsRefused() = runBlocking {
        val store = store()
        val parent = store.createSession()
        val child = store.createChildSession(parent.id, EngineKind.CODEX, "Child")
        val grandchild = store.createChildSession(child.id, EngineKind.CODEX, "Grandchild")
        assertTrue(runCatching { store.setParent(parent.id, child.id) }.isFailure)
        assertTrue(runCatching { store.setParent(parent.id, grandchild.id) }.isFailure)
        assertTrue(runCatching { store.setParent(parent.id, parent.id) }.isFailure)
        assertNull(store.getSession(parent.id)!!.parentSessionId)
    }

    @Test fun aChildKeepsItsFirstParent() = runBlocking {
        val store = store()
        val parent = store.createSession()
        val child = store.createChildSession(parent.id, EngineKind.CODEX, "Child")
        val other = store.createSession()
        assertTrue(runCatching { store.setParent(child.id, other.id) }.isFailure)
        assertEquals(parent.id, store.getSession(child.id)!!.parentSessionId)
        // Linking it again to the same parent is allowed and changes nothing.
        store.setParent(child.id, parent.id)
        assertEquals(parent.id, store.getSession(child.id)!!.parentSessionId)
        // A chat that has no parent yet can be given one.
        store.setParent(other.id, parent.id)
        assertEquals(parent.id, store.getSession(other.id)!!.parentSessionId)
    }

    @Test fun deletingAParentKeepsTheChildWithoutAParent() = runBlocking {
        val store = store()
        val parent = store.createSession()
        val child = store.createChildSession(parent.id, EngineKind.CODEX, "Child")
        store.append(ChatMessage("c1", child.id, "user", "Continue here", 12))
        store.deleteSession(parent.id)
        assertNull(store.getSession(parent.id))
        assertNull(store.getSession(child.id)!!.parentSessionId)
        assertEquals("Continue here", store.messages(child.id).first().single().text)
        assertNull(reopen(store).getSession(child.id)!!.parentSessionId)
    }

    @Test fun modelChoiceSurvivesAReopen() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.setModelChoice(chat.id, "model-a", "high")
        val reopened = reopen(store)
        var read = reopened.getSession(chat.id)!!
        assertEquals("model-a", read.model)
        assertEquals("high", read.reasoningEffort)
        reopened.setModelChoice(chat.id, null, null)
        read = reopen(reopened).getSession(chat.id)!!
        assertNull(read.model)
        assertNull(read.reasoningEffort)
    }

    @Test fun draftsSurviveAReopenKeepExactWhitespaceAndAnEmptyDraftIsRemoved() = runBlocking {
        val store = store()
        val first = store.createSession()
        val second = store.createSession()
        val text = "  שלום\nreview this exactly  "
        store.saveComposerDraft(first.id, text)
        store.saveComposerDraft(second.id, "Other")
        val reopened = reopen(store)
        assertEquals(text, reopened.composerDraft(first.id))
        assertEquals("Other", reopened.composerDraft(second.id))
        assertTrue(reopened.messages(first.id).first().isEmpty())
        reopened.saveComposerDraft(first.id, "")
        assertNull(reopened.composerDraft(first.id))
        assertEquals("Other", reopened.composerDraft(second.id))
        assertNull(reopen(reopened).composerDraft(first.id))
    }

    @Test fun queuedTurnsSurviveAReopenInOrderAndAreReplacedAsAWhole() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val turns = listOf(
            QueuedTurn(id = "q1", sessionId = chat.id, prompt = "first"),
            QueuedTurn(id = "q2", sessionId = chat.id, prompt = "second", imagePaths = listOf("/a.png"), engine = EngineKind.CLAUDE),
            QueuedTurn(id = "q3", sessionId = chat.id, prompt = "third", planMode = true),
        )
        store.saveQueuedTurns(turns)
        val reopened = reopen(store)
        assertEquals(turns, reopened.loadQueuedTurns())
        reopened.saveQueuedTurns(listOf(turns[2], turns[0]))
        assertEquals(listOf(turns[2], turns[0]), reopened.loadQueuedTurns())
        reopened.saveQueuedTurns(emptyList())
        assertTrue(reopen(reopened).loadQueuedTurns().isEmpty())
    }

    @Test fun deletingAChatRemovesItsMessagesDraftAndFolder() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val kept = store.createSession()
        store.append(ChatMessage("m1", chat.id, "user", "hello", 10))
        store.append(ChatMessage("k1", kept.id, "user", "keep me", 11))
        store.saveComposerDraft(chat.id, "draft")
        store.saveComposerDraft(kept.id, "kept draft")
        val folder = store.workspace(chat.id)
        File(folder, "note.txt").writeText("chat file")
        assertTrue(folder.isDirectory)

        store.deleteSession(chat.id)

        assertNull(store.getSession(chat.id))
        assertTrue(store.messages(chat.id).first().isEmpty())
        assertNull(store.composerDraft(chat.id))
        assertFalse(folder.exists())
        assertEquals(listOf(kept.id), store.sessions.value.map { it.id })
        val reopened = reopen(store)
        assertNull(reopened.getSession(chat.id))
        assertTrue(reopened.messages(chat.id).first().isEmpty())
        assertNull(reopened.composerDraft(chat.id))
        assertEquals("keep me", reopened.messages(kept.id).first().single().text)
        assertEquals("kept draft", reopened.composerDraft(kept.id))
    }

    @Test fun aChatIdThatIsNotAUuidIsRefused() {
        val store = store()
        assertThrows(IllegalArgumentException::class.java) { store.workspace("..") }
        assertThrows(IllegalArgumentException::class.java) { store.workspace("") }
        assertThrows(IllegalArgumentException::class.java) { store.workspace("a/b") }
    }

    @Test fun theTraceIsOneJsonLinePerEvent() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.appendTrace(chat.id, buildJsonObject { put("event", JsonPrimitive("start")); put("n", JsonPrimitive(1)) })
        store.appendTrace(chat.id, buildJsonObject { put("event", JsonPrimitive("end")); put("text", JsonPrimitive("line\nbreak")) })
        val lines = File(store.workspace(chat.id), "session-trace.jsonl").readLines()
        assertEquals(listOf("""{"event":"start","n":1}""", """{"event":"end","text":"line\nbreak"}"""), lines)
    }

    @Test fun getSessionOfAnUnknownIdIsNull() = runBlocking {
        val store = store()
        store.createSession()
        assertNull(store.getSession(UUID.randomUUID().toString()))
    }

    /** Two turns on Claude, "one"/"uno" and "two"/"dos", each with its point, then a run's own closing row. */
    private suspend fun twoTurns(store: SessionStore): String {
        val chat = store.createSession(EngineKind.CLAUDE).id
        store.setThread(chat, "thread-1")
        store.append(ChatMessage("u1", chat, "user", "one", 10))
        store.append(ChatMessage("a1", chat, "assistant", "uno", 20))
        store.saveTurnPoint(TurnPoint("a1", EngineKind.CLAUDE, "thread-1", "p1"))
        store.append(ChatMessage("s1", chat, "system", "Run summary", 21))
        assertEquals("the app's own rows do not end a turn", "a1", store.lastSaid(chat))
        store.append(ChatMessage("u2", chat, "user", "two", 30))
        store.append(ChatMessage("a2", chat, "assistant", "dos", 40))
        store.saveTurnPoint(TurnPoint("a2", EngineKind.CLAUDE, "thread-1", "p2"))
        return chat
    }

    @Test fun changingASentMessageDeletesWhatCameAfterAndGoesOnFromBeforeIt() = runBlocking {
        var store = store()
        val chat = twoTurns(store)
        val held = store.messages(chat)
        store.replaceFrom("u2", ChatMessage("u2b", chat, "user", "two again", 50))
        assertEquals(listOf("u1", "a1", "s1", "u2b"), held.first().map { it.id })
        assertEquals(ForkPoint("p1", listOf("thread-1")), store.getSession(chat)!!.fork)
        store = reopen(store)
        val session = store.getSession(chat)!!
        assertEquals(ForkPoint("p1", listOf("thread-1")), session.fork)
        assertNull(session.engineThreadId)
        assertEquals("only what is said after the point is owed", 20L, session.catchUpFrom)
        assertEquals("u2b", store.lastSaid(chat))
        assertEquals(listOf("a1"), store.turnPoints(chat).map { it.messageId })
        assertEquals(listOf("one", "uno", "Run summary", "two again"), store.messages(chat).first().map { it.text })
        // The new thread was given its first turn.
        store.setThread(chat, "thread-2")
        assertEquals("a thread alone does not end the fork", "p1", store.getSession(chat)!!.fork?.point)
        store.markCaughtUp(chat)
        assertNull(reopen(store).getSession(chat)!!.fork)
    }

    @Test fun changingTheFirstMessageStartsWithNothing() = runBlocking {
        val store = store()
        val chat = twoTurns(store)
        store.replaceFrom("u1", ChatMessage("u1b", chat, "user", "one again", 50))
        val session = store.getSession(chat)!!
        assertNull(session.fork)
        assertNull(session.engineThreadId)
        assertNull(session.catchUpFrom)
        assertEquals(listOf("u1b"), store.messages(chat).first().map { it.id })
    }

    @Test fun anImpossibleChangeLeavesTheChatAsItWas() = runBlocking {
        val store = store()
        val chat = twoTurns(store)
        val before = store.getSession(chat)
        for (id in listOf("a1", "s1", "gone")) {
            assertThrows(IllegalArgumentException::class.java) { runBlocking { store.replaceFrom(id, ChatMessage("new", chat, "user", "x", 50)) } }
        }
        // The new row cannot be written: its id is taken by a message that stays.
        assertThrows(Exception::class.java) { runBlocking { store.replaceFrom("u2", ChatMessage("u1", chat, "user", "x", 50)) } }
        assertEquals(before, store.getSession(chat))
        assertEquals(listOf("u1", "a1", "s1", "u2", "a2"), store.messages(chat).first().map { it.id })
        assertEquals(listOf("p1", "p2"), store.turnPoints(chat).map { it.point })
    }

    @Test fun aRemovedMessageDoesNotComeBackFromAnotherDevice() = runBlocking {
        val store = store()
        val chat = store.createSession().id
        val ids = List(3) { UUID.randomUUID().toString() }
        store.append(ChatMessage(ids[0], chat, "user", "one", 10))
        store.append(ChatMessage(ids[1], chat, "assistant", "uno", 20))
        val page = (store as ChatSyncStore).page(0)
        store.replaceFrom(ids[0], ChatMessage(ids[2], chat, "user", "one again", 30))
        store.merge(page)
        assertEquals(listOf(ids[2]), store.messages(chat).first().map { it.id })
    }

    /** Two finished turns with real ids and a point after each; the ids, oldest first. */
    private suspend fun sharedTurns(store: SessionStore, chat: String): List<String> {
        val ids = List(4) { UUID.randomUUID().toString() }
        store.setThread(chat, "thread-1")
        ids.forEachIndexed { i, id -> store.append(ChatMessage(id, chat, if (i % 2 == 0) "user" else "assistant", "text $i", 10L * i)) }
        store.saveTurnPoint(TurnPoint(ids[1], EngineKind.CLAUDE, "thread-1", "p1"))
        store.saveTurnPoint(TurnPoint(ids[3], EngineKind.CLAUDE, "thread-1", "p2"))
        return ids
    }

    @Test fun whatAnotherDeviceRemovedGoesAndTheEngineForgetsIt() = runBlocking {
        var store = store()
        val sync = { store as ChatSyncStore }
        val chat = store.createSession(EngineKind.CLAUDE).id
        val ids = sharedTurns(store, chat)
        store.append(ChatMessage(UUID.randomUUID().toString(), chat, "system", "Run summary", 31))
        val later = ChatMessage(UUID.randomUUID().toString(), chat, "user", "said here since", 40)
        store.append(later)
        val other = store.createSession(EngineKind.CLAUDE).id
        store.setThread(other, "thread-2")
        val seen = sync().page(0).cursor
        val unknown = UUID.randomUUID().toString()

        val removal = SyncPage(1, emptyList(), removed = ids.drop(2) + unknown)
        sync().merge(removal)
        store = reopen(store)
        assertEquals("the run's own row goes with its turn", ids.take(2) + later.id, store.messages(chat).first().map { it.id })
        val session = store.getSession(chat)!!
        assertNull(session.engineThreadId)
        assertEquals(ForkPoint("p1", listOf("thread-1")), session.fork)
        assertEquals("the later words are owed as text", 10L, session.catchUpFrom)
        assertEquals("another chat is not touched", "thread-2", store.getSession(other)!!.engineThreadId)

        // This device passes it on once, and hearing it again changes nothing.
        val passed = sync().page(seen)
        assertEquals(ids.drop(2), passed.removed)
        assertEquals(2, sync().waiting(seen))
        store.setThread(chat, "thread-3")
        sync().merge(removal)
        assertEquals("thread-3", store.getSession(chat)!!.engineThreadId)
        assertEquals(SyncPage(passed.cursor, emptyList()), sync().page(passed.cursor))

        // A message that was removed before it ever got here stays away.
        val row = sync().page(0).messages.first { it.id == ids[0] }
        sync().merge(SyncPage(2, listOf(row.copy(id = unknown, text = "late", time = 50))))
        assertEquals(3, store.messages(chat).first().size)
    }

    @Test fun aCutIsSharedAndADeletedChatIsNot() = runBlocking {
        val store = store()
        val sync = store as ChatSyncStore
        val chat = store.createSession(EngineKind.CLAUDE).id
        val ids = sharedTurns(store, chat)
        val gone = store.createSession(EngineKind.CLAUDE).id
        store.append(ChatMessage(UUID.randomUUID().toString(), gone, "user", "private", 5))
        val seen = sync.page(0).cursor
        store.deleteSession(gone)
        val next = ChatMessage(UUID.randomUUID().toString(), chat, "user", "again", 60)
        store.replaceFrom(ids[2], next)
        val page = sync.page(seen)
        assertEquals("what is gone is told before what took its place", ids.drop(2), page.removed)
        assertEquals(listOf(next.id), page.messages.map { it.id })
        // From the start: a device that learns of removals only now is told of them too.
        val all = sync.page(0)
        assertEquals(ids.drop(2), all.removed)
        assertEquals(ids.take(2) + next.id, all.messages.map { it.id })
    }

    @Test fun manyRemovalsComeInFullPages() = runBlocking {
        val store = store()
        val sync = store as ChatSyncStore
        val chat = store.createSession(EngineKind.CLAUDE).id
        val ids = List(ChatSyncStore.PAGE_SIZE + 3) { UUID.randomUUID().toString() }
        ids.forEachIndexed { i, id -> store.append(ChatMessage(id, chat, "user", "text $i", 10L + i)) }
        store.replaceFrom(ids[0], ChatMessage(UUID.randomUUID().toString(), chat, "user", "again", 60))
        val first = sync.page(0)
        first.validate()
        assertTrue(first.full)
        val second = sync.page(first.cursor)
        assertFalse(second.full)
        assertEquals(ids, first.removed + second.removed)
        assertEquals("again", second.messages.single().text)
    }

    @Test fun aChatContinuedFromAReplyHoldsWhatWasSaidUpToIt() = runBlocking {
        val store = store()
        val chat = twoTurns(store)
        store.setModelChoice(chat, "opus", "high")
        val before = store.getSession(chat)
        val made = store.copySession(chat, "a1", inclusive = true, title = "Numbers (2)").session
        assertEquals("Numbers (2)", made.title)
        assertFalse(made.titlePending)
        assertEquals(EngineKind.CLAUDE, made.engine)
        assertEquals("opus" to "high", made.model to made.reasoningEffort)
        assertNull(made.parentSessionId)
        assertNull(made.engineThreadId)
        assertEquals(ForkPoint("p1", listOf("thread-1")), made.fork)
        val copied = store.messages(made.id).first()
        assertEquals(listOf("one", "uno"), copied.map { it.text })
        assertTrue(copied.none { it.id in setOf("u1", "a1") })
        assertEquals("the copy can be cut again", listOf(copied[1].id), store.turnPoints(made.id).map { it.messageId })
        assertEquals(before, store.getSession(chat))
        assertEquals(5, store.messages(chat).first().size)
        assertEquals(made, reopen(store).getSession(made.id))
    }

    @Test fun aChatContinuedFromBeforeTheFirstMessageIsBlank() = runBlocking {
        val store = store()
        val made = store.copySession(twoTurns(store), "u1", inclusive = false, title = "t").session
        assertFalse(made.hasMessages)
        assertNull(made.fork)
        assertNull(made.catchUpFrom)
    }

    @Test fun aChatContinuedFromAnotherHasItsOwnFiles() = runBlocking {
        val store = store()
        val chat = store.createSession().id
        val folder = store.privateFolder(chat)
        File(folder, "notes").mkdirs()
        File(folder, "notes/a.txt").writeText("first")
        val shown = File(folder, "photo.jpg").apply { writeText("picture") }
        store.appendTrace(chat, buildJsonObject { put("kind", JsonPrimitive("x")) })
        store.append(ChatMessage("u1", chat, "user", "look", 10, attachmentPaths = listOf(shown.absolutePath, "remote://elsewhere")))
        val made = store.copySession(chat, "u1", inclusive = true, title = "t")
        assertEquals(emptyList<String>(), made.leftOut)
        val own = store.privateFolder(made.session.id)
        assertEquals("first", File(own, "notes/a.txt").readText())
        assertFalse(File(own, "session-trace.jsonl").exists())
        val paths = store.messages(made.session.id).first().single().attachmentPaths
        assertEquals(listOf(File(own, "photo.jpg").absolutePath, "remote://elsewhere"), paths)
        store.deleteSession(chat)
        assertEquals("picture", File(paths[0]).readText())
    }

    @Test fun aHeldMessagesFlowSeesLaterWrites() = runBlocking {
        val store = store()
        val chat = store.createSession()
        // Taken before any message exists, as a chat screen opened on a new chat does.
        val held = store.messages(chat.id)
        assertTrue(held.first().isEmpty())
        store.append(ChatMessage("m", chat.id, "assistant", "", 5, state = "streaming"))
        assertEquals(listOf("m"), held.first().map { it.id })
        store.updateMessage("m", "the answer", "complete")
        val updated = held.first().single()
        assertEquals("the answer", updated.text)
        assertEquals("complete", updated.state)
        store.deleteSession(chat.id)
        assertTrue(held.first().isEmpty())
    }

    @Test fun updatingAnUnknownMessageChangesNothing() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.append(ChatMessage("m", chat.id, "user", "hello", 5))
        val messages = store.messages(chat.id).first()
        val sessions = store.sessions.value
        store.updateMessage("no-such-message", "changed", "complete")
        assertEquals(messages, store.messages(chat.id).first())
        assertEquals(sessions, store.sessions.value)
        assertEquals(messages, reopen(store).messages(chat.id).first())
    }

    // Open so that a store which differs can record it with @Ignore in its subclass.
    @Test open fun deletingAChatDoesNotFollowALinkOutOfItsFolder(): Unit = runBlocking {
        val store = store()
        val chat = store.createSession()
        val target = Files.createTempDirectory("session-store-target").toFile().also { outside += it }
        val kept = File(target, "keep.txt").apply { writeText("keep") }
        val link = File(store.workspace(chat.id), "outside-link")
        assumeTrue("This system lets the test make neither a link nor a junction.", makeDirectoryLink(link, target))
        assertTrue(File(link, "keep.txt").exists())

        store.deleteSession(chat.id)

        assertTrue("The file the link points to was deleted.", kept.exists())
        assertEquals("keep", kept.readText())
        assertFalse(Files.exists(link.toPath(), LinkOption.NOFOLLOW_LINKS))
    }

    /**
     * A symbolic link where the system lets this account make one. Otherwise,
     * on Windows, a directory junction, which needs no special right and
     * which Java reports as a plain folder.
     */
    private fun makeDirectoryLink(link: File, target: File): Boolean {
        if (runCatching { Files.createSymbolicLink(link.toPath(), target.toPath()) }.isSuccess) return true
        if (!System.getProperty("os.name").startsWith("Windows")) return false
        return runCatching {
            ProcessBuilder("cmd", "/c", "mklink", "/J", link.path, target.path).redirectErrorStream(true).start().waitFor() == 0
        }.getOrDefault(false)
    }
}
