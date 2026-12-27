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

package dev.androidagent.core

import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceMessagesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun aRecordingIsWrittenDownAndStartsATurnOfItsOwnChat() = runTest {
        val rig = Rig(this)
        val note = rig.note("A", 1)
        rig.voice.send(note)
        assertEquals("shown at once", listOf(note.id), rig.voice.pending.value.map { it.id })
        advanceUntilIdle()
        val turn = rig.runs.started.single()
        assertEquals("A", turn.sessionId)
        assertEquals("said 1", turn.prompt)
        assertEquals(note.path, turn.recording)
        assertEquals("sonnet", turn.model)
        assertTrue(turn.imagePaths.isEmpty())
        assertTrue(rig.voice.pending.value.isEmpty())
        assertTrue(File(note.path).exists())
        rig.close()
    }

    @Test fun aModelThatHearsGetsTheRecordingAndNothingIsWrittenDown() = runTest {
        val rig = Rig(this)
        rig.engine.hears = true
        val note = rig.note("A", 1)
        rig.voice.send(note)
        assertEquals("not called transcribing before that is known", VoiceNoteState.CHECKING, rig.voice.pending.value.single().state)
        advanceUntilIdle()
        val turn = rig.runs.started.single()
        assertTrue(turn.sendRecording)
        assertEquals(note.path, turn.recording)
        assertEquals("the chat shows only the recording", "", turn.displayPrompt)
        assertEquals(VoiceNotes.NOTE, turn.prompt)
        assertEquals(0, rig.heard)
        assertEquals("sonnet", rig.engine.asked.single())
        rig.close()
    }

    @Test fun anEngineThatCannotSayWhetherItsModelHearsGetsTheWords() = runTest {
        val rig = Rig(this)
        rig.engine.fails = true
        rig.voice.send(rig.note("A", 1)); advanceUntilIdle()
        rig.engine.fails = false; rig.engine.hangs = true
        rig.voice.send(rig.note("B", 2)); advanceUntilIdle()
        assertEquals(listOf("said 1", "said 2"), rig.runs.started.map { it.prompt })
        assertTrue(rig.runs.started.none { it.sendRecording })
        rig.close()
    }

    @Test fun aRecordingForTheModelWaitsForARunAndKeepsItsKindInTheQueue() = runTest {
        val rig = Rig(this)
        rig.stops.send(QueuedTurn(sessionId = "A", prompt = "typed")); advanceUntilIdle()
        rig.engine.hears = true
        rig.voice.send(rig.note("A", 1)); advanceUntilIdle()
        val waiting = rig.queue.turns.value.single()
        assertTrue(waiting.sendRecording)
        val json = kotlinx.serialization.json.Json
        assertEquals(waiting, json.decodeFromString(QueuedTurn.serializer(), json.encodeToString(QueuedTurn.serializer(), waiting)))
        // A queue saved by an earlier version has only words.
        assertFalse(json.decodeFromString(QueuedTurn.serializer(), json.encodeToString(QueuedTurn.serializer(), waiting.copy(sendRecording = false))).sendRecording)
        rig.end("A")
        assertTrue(rig.runs.started.last().sendRecording)
        assertTrue(rig.runs.steered.isEmpty())
        rig.close()
    }

    @Test fun aRunThatStartedMeanwhileIsNotSteered() = runTest {
        val rig = Rig(this)
        rig.hearing = CompletableDeferred()
        val note = rig.note("A", 1)
        rig.voice.send(note); advanceUntilIdle()
        rig.stops.send(QueuedTurn(sessionId = "A", prompt = "typed")); advanceUntilIdle()
        rig.hearing!!.complete(Unit); advanceUntilIdle()
        assertEquals(listOf("typed"), rig.runs.started.map { it.prompt })
        assertEquals("it waits in the queue card", listOf(note.id), rig.queue.turns.value.map { it.id })
        assertTrue(rig.voice.pending.value.isEmpty())
        assertTrue(rig.runs.steered.isEmpty())
        rig.end("A")
        assertEquals(listOf("typed", "said 1"), rig.runs.started.map { it.prompt })
        rig.close()
    }

    @Test fun aMessageRunsBesideHeldTurnsButAStopAfterItHoldsIt() = runTest {
        val rig = Rig(this)
        rig.stops.send(QueuedTurn(sessionId = "A", prompt = "first")); advanceUntilIdle()
        rig.stops.enqueue(QueuedTurn(sessionId = "A", prompt = "held"))
        rig.stops.stop("A"); rig.end("A")
        rig.voice.send(rig.note("A", 1)); advanceUntilIdle()
        assertEquals(listOf("first", "said 1"), rig.runs.started.map { it.prompt })
        rig.end("A")

        rig.hearing = CompletableDeferred()
        rig.voice.send(rig.note("A", 2)); advanceUntilIdle()
        rig.stops.stop("A")
        rig.hearing!!.complete(Unit); advanceUntilIdle()
        assertEquals(2, rig.runs.started.size)
        assertEquals(listOf("held", "said 2"), rig.queue.turns.value.map { it.prompt })
        rig.close()
    }

    @Test fun messagesOfOneChatArriveInOrderAndAnotherChatDoesNotWait() = runTest {
        val rig = Rig(this)
        rig.slow["A"] = 5_000L
        rig.voice.send(rig.note("A", 1)); rig.voice.send(rig.note("A", 2)); rig.voice.send(rig.note("B", 3))
        testScheduler.advanceTimeBy(1_000)
        assertEquals(listOf("said 3"), rig.runs.started.map { it.prompt })
        advanceUntilIdle(); rig.end("A")
        assertEquals(listOf("said 3", "said 1", "said 2"), rig.runs.started.map { it.prompt })
        rig.close()
    }

    @Test fun aMessageForAChatAtItsUsageLimitWaitsInTheQueue() = runTest {
        val rig = Rig(this)
        rig.limited = true
        val note = rig.note("A", 1)
        rig.voice.send(note); advanceUntilIdle()
        assertTrue(rig.runs.started.isEmpty())
        val waiting = rig.queue.turns.value.single()
        assertEquals("said 1", waiting.prompt)
        assertEquals(note.path, waiting.recording)
        assertTrue(waiting.afterLimit)
        assertTrue(rig.voice.pending.value.isEmpty())
        rig.close()
    }

    @Test fun aFailedTranscriptKeepsTheRecordingForAnotherTry() = runTest {
        val rig = Rig(this)
        rig.fail = "No network"
        val note = rig.note("A", 1)
        rig.voice.send(note); advanceUntilIdle()
        rig.voice.pending.value.single().let {
            assertEquals(VoiceNoteState.FAILED, it.state); assertEquals("No network", it.problem)
        }
        assertTrue(File(note.path).exists())
        rig.fail = null
        rig.voice.retry(note.id); advanceUntilIdle()
        assertEquals("said 1", rig.runs.started.single().prompt)
        assertTrue(rig.voice.pending.value.isEmpty())
        rig.close()
    }

    @Test fun aFailedDeliveryDoesNotListenAgain() = runTest {
        val rig = Rig(this)
        rig.refuse = "The chat is being shortened."
        val note = rig.note("A", 1)
        rig.voice.send(note); advanceUntilIdle()
        assertEquals("said 1", rig.voice.pending.value.single().transcript)
        rig.refuse = null
        rig.voice.retry(note.id); advanceUntilIdle()
        assertEquals(1, rig.heard)
        assertEquals(1, rig.runs.started.size)
        rig.close()
    }

    @Test fun silenceIsNotSent() = runTest {
        val rig = Rig(this)
        rig.silent = true
        rig.voice.send(rig.note("A", 1)); advanceUntilIdle()
        assertEquals(VoiceMessages.SILENT, rig.voice.pending.value.single().problem)
        assertTrue(rig.runs.started.isEmpty())
        rig.close()
    }

    @Test fun afterARestartNothingIsSentAlone() = runTest {
        val first = Rig(this)
        first.hearing = CompletableDeferred()
        val note = first.note("A", 1)
        first.voice.send(note); advanceUntilIdle(); first.close(); advanceUntilIdle()
        val rig = Rig(this)
        advanceUntilIdle()
        rig.voice.pending.value.single().let {
            assertEquals(note.id, it.id); assertEquals(VoiceNoteState.FAILED, it.state); assertEquals(VoiceMessages.CLOSED, it.problem)
        }
        assertTrue(rig.runs.started.isEmpty())
        rig.voice.retry(note.id); advanceUntilIdle()
        assertEquals("sonnet", rig.runs.started.single().model)
        rig.close(); advanceUntilIdle()
        val last = Rig(this); advanceUntilIdle()
        assertTrue(last.voice.pending.value.isEmpty())
        last.close()
    }

    @Test fun aRetryNeverSendsTwice() = runTest {
        val rig = Rig(this)
        // The chat took it, but too late for the first try to see.
        rig.runs.stores = false
        val note = rig.note("A", 1)
        rig.voice.send(note); advanceUntilIdle()
        assertEquals(VoiceNoteState.FAILED, rig.voice.pending.value.single().state)
        rig.store.add("A", note.path)
        rig.voice.retry(note.id); advanceUntilIdle()
        assertEquals(1, rig.runs.started.size)
        assertTrue(rig.voice.pending.value.isEmpty())
        rig.close()
    }

    @Test fun discardStopsTheWorkAndDeletesTheRecording() = runTest {
        val rig = Rig(this)
        rig.hearing = CompletableDeferred()
        val note = rig.note("A", 1)
        VoiceNotes.saveShape(File(note.path), RecordingShape(1_000, listOf(1, 2)))
        rig.voice.send(note); advanceUntilIdle()
        assertTrue(rig.voice.discard(note.id))
        rig.hearing!!.complete(Unit); advanceUntilIdle()
        assertTrue(rig.runs.started.isEmpty())
        assertEquals(emptyList<String>(), File(note.path).parentFile!!.list()!!.toList())
        rig.close()
    }

    @Test fun deletingAChatForgetsItsMessages() = runTest {
        val rig = Rig(this)
        rig.hearing = CompletableDeferred()
        rig.voice.send(rig.note("A", 1)); val other = rig.note("B", 2); rig.voice.send(other); advanceUntilIdle()
        rig.voice.discardChat("A"); advanceUntilIdle()
        assertEquals(listOf(other.id), rig.voice.pending.value.map { it.id })
        rig.close()
    }

    @Test fun onlyAMarkedReplyIsATranscript() {
        assertEquals("שלום, open Chrome", VoiceNotes.transcript("Sure.\n<transcript>\nשלום, open Chrome\n</transcript>"))
        assertNull(VoiceNotes.transcript("<transcript> </transcript>"))
        assertThrows(IllegalStateException::class.java) { VoiceNotes.transcript("I can help you with that!") }
        assertThrows(IllegalStateException::class.java) { VoiceNotes.transcript("<transcript>cut off") }
    }

    @Test fun recordingsAreKnownByNameAndDrawAsBars() {
        val id = "0f8fad5b-d9cb-469f-a165-70867728950e"
        assertEquals(id, VoiceNotes.idOf(VoiceNotes.file(File("chat/attachments"), id).path))
        assertFalse(VoiceNotes.isRecording("/chat/voice-memo.m4a"))
        assertFalse(VoiceNotes.isRecording("/chat/voice-$id.m4a/photo.png"))
        assertEquals(List(4) { 0 }, VoiceNotes.bars(emptyList(), 4))
        assertEquals(listOf(50, 50, 100, 100), VoiceNotes.bars(listOf(20, 40), 4))
        assertEquals(listOf(50, 100), VoiceNotes.bars(listOf(1, 20, 40, 3), 2))
        assertEquals(100, VoiceNotes.level(32_767))
        assertEquals(0, VoiceNotes.level(0))
    }

    @Test fun anotherEngineReadsTheWordsAndNotTheFile() {
        val id = "0f8fad5b-d9cb-469f-a165-70867728950e"
        val text = ChatHandoff.build(listOf(
            ChatMessage("1", "A", "user", "open Chrome", 1, attachmentPaths = listOf("/x/voice-$id.m4a")),
            ChatMessage("2", "A", "user", "and this", 2, attachmentPaths = listOf("/x/a.png")),
        ))!!
        assertTrue("open Chrome" in text)
        assertFalse("voice-" in text)
        assertTrue("/x/a.png" in text)
    }

    @Test fun aMessageWithoutWordsIsNamedWhereItCannotBeHeard() {
        val spoken = ChatMessage("1", "A", "user", "", 1, attachmentPaths = listOf("/x/voice-0f8fad5b-d9cb-469f-a165-70867728950e.m4a"))
        assertTrue(VoiceNotes.UNWRITTEN in ChatHandoff.build(listOf(spoken))!!)
        assertFalse(VoiceNotes.wordless(spoken.copy(text = "open Chrome")))
        assertFalse(VoiceNotes.wordless(spoken.copy(attachmentPaths = listOf("/x/a.png"))))
        val told = VoiceWords.told(listOf(spoken.copy(id = "2", createdAt = 2), spoken), mapOf("1" to "first", "2" to "second"))
        assertTrue(told.indexOf("first") in 0 until told.indexOf("second"))
    }

    @Test fun wordsOfEarlierRecordingsComeNewestFirstAndAFailureEndsIt() = runTest {
        fun at(time: Long) = ChatMessage("$time", "A", "user", "", time,
            attachmentPaths = listOf("/x/voice-0f8fad5b-d9cb-469f-a165-70867728950$time.m4a"))
        val tried = mutableListOf<String>()
        val words = VoiceWords { file, _ -> tried += file.name.takeLast(5).take(1); if (tried.size == 2) error("No network") else "said" }
        assertEquals(mapOf("3" to "said"), words.of(listOf(at(1), at(3), at(2))))
        assertEquals(listOf("3", "2"), tried)
        assertEquals(setOf("1", "2"), words.of(listOf(at(1), at(2))).keys)
        val slow = VoiceWords { _, _ -> kotlinx.coroutines.delay(45_000); "said" }
        assertEquals("a turn does not wait for all of them", setOf("3"), slow.of(listOf(at(1), at(2), at(3))).keys)
    }

    private inner class Rig(private val test: TestScope) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val store = Store()
        val runs = Runs(store)
        val queue = SessionRunQueue(scope, runs, store, holdPerChat = true)
        val stops = ChatStops(scope, queue, runs)
        val engine = Ears()
        var hearing: CompletableDeferred<Unit>? = null
        val slow = mutableMapOf<String, Long>()
        var fail: String? = null
        var refuse: String? = null
        var silent = false
        var limited = false
        var heard = 0
        private val said = mutableMapOf<String, String>()
        private val chats = mutableMapOf<String, String>()
        val voice = VoiceMessages(scope, File(folder.root, "pending.json"), { recording, _ ->
            heard++
            hearing?.await()
            kotlinx.coroutines.delay(slow[chats[recording.path]] ?: 0L)
            fail?.let { error(it) }
            if (silent) null else said[recording.path] ?: "again"
        }, ChatVoiceNotes(store, queue, stops, { refuse?.let { why -> error(why) } }, { limited }, engine))

        fun note(chat: String, number: Int): VoiceNote {
            val id = java.util.UUID.randomUUID().toString()
            val file = VoiceNotes.file(File(folder.root, chat).apply { mkdirs() }, id).apply { writeText("sound") }
            said[file.path] = "said $number"
            chats[file.path] = chat
            return VoiceNote(id, chat, file.path, 1_000, number.toLong(),
                QueuedTurn(sessionId = chat, prompt = "", model = "sonnet"), seenStops = stops.stopsOf(chat))
        }
        suspend fun end(chat: String) { runs.phases.remove(chat); runs.freed.emit(Unit); test.advanceUntilIdle() }
        fun close() = scope.cancel()
    }

    /** An engine that is only asked whether its model listens. */
    private class Ears(
        private val none: AgentEngine = java.lang.reflect.Proxy.newProxyInstance(
            AgentEngine::class.java.classLoader, arrayOf(AgentEngine::class.java),
        ) { _, method, _ -> error("${method.name} is not for this test") } as AgentEngine,
    ) : AgentEngine by none {
        var hears = false
        var fails = false
        var hangs = false
        val asked = mutableListOf<String?>()
        override suspend fun hears(kind: EngineKind, workspace: File, threadId: String?, model: String?, recording: File?): Boolean {
            asked += model
            if (fails) error("Not connected")
            if (hangs) kotlinx.coroutines.awaitCancellation()
            return hears
        }
    }

    private class Runs(private val store: Store) : StoppableRuns {
        override val freed = MutableSharedFlow<Unit>()
        val phases = linkedMapOf<String, RunPhase>()
        val started = mutableListOf<QueuedTurn>()
        val steered = mutableListOf<String>()
        var stores = true
        override fun canStart() = true
        override fun phaseOf(sessionId: String) = phases[sessionId]
        override fun family(sessionId: String) = listOf(sessionId)
        override fun ancestorsOf(sessionId: String) = emptyList<String>()
        override fun runningChats() = phases.keys.toList()
        override fun stop(sessionId: String) { if (sessionId in phases) phases[sessionId] = RunPhase.STOPPING }
        override fun stop() = phases.keys.toList().forEach(::stop)
        override fun steer(sessionId: String, prompt: String) { steered += prompt }
        override fun start(turn: QueuedTurn): Boolean {
            if (turn.sessionId in phases) return false
            started += turn
            phases[turn.sessionId] = RunPhase.THINKING
            if (stores) turn.recording?.let { store.add(turn.sessionId, it) }
            return true
        }
        override fun send(
            sessionId: String, prompt: String, images: List<File>, model: String?, reasoningEffort: String?,
            skill: AgentSkill?, planMode: Boolean, engineKind: EngineKind?,
        ) = Unit
    }

    private class Store : SessionStore {
        private var queued = emptyList<QueuedTurn>()
        private val all = MutableStateFlow(emptyList<ChatMessage>())
        fun add(chat: String, path: String) { all.value += ChatMessage(path, chat, "user", "", 0, attachmentPaths = listOf(path)) }
        override suspend fun loadQueuedTurns() = queued
        override suspend fun saveQueuedTurns(turns: List<QueuedTurn>) { queued = turns }
        override val sessions = MutableStateFlow(listOf("A", "B", "C").map { ChatSession(it, it, 0, 0) })
        override suspend fun createSession(engine: EngineKind) = sessions.value.first()
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String) = all.map { list -> list.filter { it.sessionId == sessionId } }
        override suspend fun append(message: ChatMessage) = Unit
        override suspend fun updateMessage(id: String, text: String, state: String) = Unit
        override suspend fun setThread(sessionId: String, threadId: String) = Unit
        override suspend fun rename(sessionId: String, title: String) = Unit
        override suspend fun deleteSession(sessionId: String) = Unit
        override fun workspace(sessionId: String) = File("session-$sessionId")
    }
}
