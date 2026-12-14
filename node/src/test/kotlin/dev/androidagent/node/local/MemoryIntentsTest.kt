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

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineKind
import dev.androidagent.core.SessionStore
import dev.androidagent.core.UserMemoryConfig
import dev.androidagent.core.UserMemoryConsolidator
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MemoryBackup
import dev.androidagent.node.MemorySummary
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RestoreMemoryBackup
import dev.androidagent.node.RunMemoryReviewNow
import dev.androidagent.node.SetMemoryAutoLearn
import dev.androidagent.node.SetMemoryEnabled
import dev.androidagent.node.SetMemoryNightlyHour
import dev.androidagent.node.WriteMemoryProfile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class MemoryIntentsTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: LocalNodeHarness? = null

    private fun TestScope.harness(): LocalNodeHarness = LocalNodeHarness(this, temp.root).also { opened = it }

    @After
    fun close() {
        opened?.close()
    }

    private val LocalNodeHarness.memory: MemorySummary get() = node.state.value.memory

    private val LocalNodeHarness.profileStore: UserMemoryStore get() = platform.memory

    private suspend fun LocalNodeHarness.ok(intent: dev.androidagent.node.Intent) {
        assertEquals(IntentResult.Accepted(intent.id), node.perform(intent))
        quiet()
    }

    // ---- The intents, on the node ----

    @Test
    fun `each intent changes NodeState memory and the store`() = runTest {
        val h = harness()
        h.quiet()
        assertTrue(h.memory.enabled)
        assertTrue(h.memory.autoLearn)
        assertEquals(UserMemoryConfig.DEFAULT_NIGHTLY_HOUR, h.memory.nightlyHour)
        assertFalse(h.memory.hasProfile)

        h.ok(SetMemoryEnabled("i1", on = false))
        assertFalse(h.memory.enabled)
        assertFalse(h.profileStore.config().enabled)

        h.ok(SetMemoryAutoLearn("i2", on = false))
        assertFalse(h.memory.autoLearn)
        assertFalse(h.profileStore.config().autoLearn)

        h.ok(WriteMemoryProfile("i3", "- Likes green tea"))
        assertTrue(h.memory.hasProfile)
        assertEquals("- Likes green tea", h.profileStore.read())

        h.ok(ClearMemory("i4"))
        assertFalse(h.memory.hasProfile)
        assertEquals("", h.profileStore.read())

        // Clearing backed the profile up; restoring that backup brings it back.
        val backup = h.profileStore.listBackups().first().id
        h.ok(RestoreMemoryBackup("i5", backup))
        assertTrue(h.memory.hasProfile)
        assertEquals("- Likes green tea", h.profileStore.read())

        h.ok(SetMemoryNightlyHour("i6", 5))
        assertEquals(5, h.memory.nightlyHour)
        assertEquals(5, h.profileStore.config().nightlyHour)
        assertFalse(h.memory.busy)
    }

    @Test
    fun `a profile written by the agent's memory tool shows in NodeState`() = runTest {
        val h = harness()
        h.quiet()
        h.profileStore.appendFact("Works on Hey Mike")
        h.quiet()
        assertTrue(h.memory.hasProfile)
    }

    @Test
    fun `nightly hour null turns the review off and keeps the store's hour, a number turns it on`() = runTest {
        val h = harness()
        h.ok(SetMemoryNightlyHour("i1", 4))
        h.ok(SetMemoryNightlyHour("i2", null))
        assertNull(h.memory.nightlyHour)
        assertEquals(4, h.profileStore.config().nightlyHour)
        assertTrue(h.node.core.settings.state.value.memoryNightlyOff)
        // It stays off after a restart: it is in the settings file.
        h.restart()
        h.quiet()
        assertNull(h.memory.nightlyHour)

        h.ok(SetMemoryNightlyHour("i3", 22))
        assertEquals(22, h.memory.nightlyHour)
        assertEquals(22, h.profileStore.config().nightlyHour)
        assertFalse(h.node.core.settings.state.value.memoryNightlyOff)

        // An hour outside 0..23 is INVALID and changes nothing.
        val refused = h.node.perform(SetMemoryNightlyHour("i4", 24)) as IntentResult.Refused
        assertEquals(RefusalCode.INVALID, refused.code)
        assertEquals(22, h.profileStore.config().nightlyHour)
    }

    @Test
    fun `restore of an unknown backup is NOT_FOUND`() = runTest {
        val h = harness()
        h.ok(WriteMemoryProfile("i1", "- One"))
        for (id in listOf("backup-00000000000001-001.md", "../profile.md", "nothing")) {
            val refused = h.node.perform(RestoreMemoryBackup("r-$id", id)) as IntentResult.Refused
            assertEquals(id, RefusalCode.NOT_FOUND, refused.code)
        }
        assertEquals("- One", h.profileStore.read())
    }

    @Test
    fun `a profile longer than the store holds is INVALID`() = runTest {
        val h = harness()
        h.quiet()
        val refused = h.node.perform(WriteMemoryProfile("i1", "x".repeat(UserMemoryStore.MAX_PROFILE_CHARS + 1))) as IntentResult.Refused
        assertEquals(RefusalCode.INVALID, refused.code)
        assertFalse(h.memory.hasProfile)
    }

    @Test
    fun `MemoryProfile lists backups newest first`() = runTest {
        val h = harness()
        h.ok(WriteMemoryProfile("i1", "- One"))
        h.advance(1_000)
        h.ok(WriteMemoryProfile("i2", "- Two"))
        h.advance(1_000)
        h.ok(WriteMemoryProfile("i3", "- Three"))
        val profile = h.node.ask(Query.MemoryProfile) as QueryResult.MemoryProfile
        assertEquals("- Three", profile.text)
        assertEquals(2, profile.backups.size)
        val times = profile.backups.map(MemoryBackup::savedAt)
        assertEquals(times.sortedDescending(), times)
        assertTrue(times[0] > times[1])
        // The newest backup is the profile before the last write.
        h.ok(RestoreMemoryBackup("i4", profile.backups.first().id))
        assertEquals("- Two", h.profileStore.read())
    }

    @Test
    fun `RunMemoryReviewNow is UNSUPPORTED on this node and nextRunAt is null`() = runTest {
        val h = harness()
        h.quiet()
        val refused = h.node.perform(RunMemoryReviewNow("i1")) as IntentResult.Refused
        assertEquals(RefusalCode.UNSUPPORTED, refused.code)
        assertNull(h.memory.nextRunAt)
        assertFalse(h.memory.busy)
    }

    // ---- The review itself, with a runner ----

    private class Calls {
        val engines = mutableListOf<EngineKind>()
        val prompts = mutableListOf<String>()
    }

    private fun TestScope.review(
        store: UserMemoryStore,
        sessions: SessionStore,
        calls: Calls,
        reply: suspend (EngineKind) -> String,
        default: EngineKind = EngineKind.CLAUDE,
        nightlyOff: () -> Boolean = { false },
    ) = MemoryReview(
        scope = backgroundScope,
        store = store,
        sessions = sessions,
        runner = { engine, instructions, prompt ->
            calls.engines += engine
            calls.prompts += instructions + "\n" + prompt
            reply(engine)
        },
        nightlyOff = nightlyOff,
        defaultEngine = { default },
        clock = { testScheduler.currentTime },
        zone = { ZoneId.of("UTC") },
    )

    private fun TestScope.memoryStore() = UserMemoryStore(File(temp.root, "memory")) { testScheduler.currentTime }

    @Test
    fun `RunMemoryReviewNow runs one turn on the default engine, busy is true meanwhile, and a second one is BUSY`() = runTest {
        val sessions = MemorySessions()
        sessions.chat("c1", "I am a vegetarian", at = 1_000)
        val store = memoryStore()
        val calls = Calls()
        val answer = CompletableDeferred<String>()
        val review = review(store, sessions, calls, reply = { answer.await() })

        assertEquals(MemoryReview.Start.STARTED, review.runNow())
        runCurrent()
        assertTrue(review.busy.value)
        assertEquals(MemoryReview.Start.BUSY, review.runNow())
        assertEquals(listOf(EngineKind.CLAUDE), calls.engines)
        assertTrue(calls.prompts.single().contains("I am a vegetarian"))
        assertTrue(calls.prompts.single().startsWith(UserMemoryConsolidator.CONSOLIDATION_INSTRUCTIONS))

        answer.complete("## About\n- Vegetarian")
        runCurrent()
        assertFalse(review.busy.value)
        assertEquals("## About\n- Vegetarian", store.read())
        assertEquals(true, store.config().lastRunOk)
        assertEquals(listOf(EngineKind.CLAUDE), calls.engines)
    }

    @Test
    fun `a failing default engine falls back to the other one, and two failures are recorded`() = runTest {
        val sessions = MemorySessions()
        sessions.chat("c1", "My name is Dana", at = 1_000)
        val store = memoryStore()
        val calls = Calls()
        val review = review(store, sessions, calls, reply = { engine ->
            if (engine == EngineKind.CLAUDE) error("Claude is signed out at C:\\Users\\someone") else "NO_CHANGES"
        })
        review.runNow()
        runCurrent()
        assertEquals(listOf(EngineKind.CLAUDE, EngineKind.CODEX), calls.engines)
        assertEquals(true, store.config().lastRunOk)

        val failing = Calls()
        sessions.chat("c2", "I live in Haifa", at = 5_000)
        val broken = review(store, sessions, failing, reply = { error("no engine at C:\\secret") })
        broken.runNow()
        runCurrent()
        assertEquals(listOf(EngineKind.CLAUDE, EngineKind.CODEX), failing.engines)
        assertEquals(false, store.config().lastRunOk)
        assertFalse("no path in the summary", store.config().lastRunSummary!!.contains("C:"))
    }

    @Test
    fun `with nothing new the review records up to date and asks no engine`() = runTest {
        val store = memoryStore()
        val calls = Calls()
        val review = review(store, MemorySessions(), calls, reply = { "unused" })
        review.runNow()
        runCurrent()
        assertEquals(emptyList<EngineKind>(), calls.engines)
        assertEquals(true, store.config().lastRunOk)
    }

    @Test
    fun `the nightly timer runs the review at the hour, and nightly off disarms it`() = runTest {
        val sessions = MemorySessions()
        sessions.chat("c1", "I prefer short answers", at = 1_000)
        val store = memoryStore()
        store.setNightlyHour(3)
        val calls = Calls()
        var off = false
        val review = review(store, sessions, calls, reply = { "NO_CHANGES" }, nightlyOff = { off })
        review.arm()
        val threeAm = 3 * 3_600_000L
        assertEquals(threeAm, review.nextRunAt.value)
        testScheduler.advanceTimeBy(threeAm - 1)
        runCurrent()
        assertEquals(emptyList<EngineKind>(), calls.engines)
        testScheduler.advanceTimeBy(2)
        runCurrent()
        assertEquals(listOf(EngineKind.CLAUDE), calls.engines)
        // The next one is tomorrow at the same hour.
        assertEquals(threeAm + 24 * 3_600_000L, review.nextRunAt.value)

        off = true
        review.arm()
        assertNull(review.nextRunAt.value)
    }
}

/** A small store for the review: chats with user messages, nothing else. */
private class MemorySessions : SessionStore {
    private val list = MutableStateFlow<List<ChatSession>>(emptyList())
    private val messages = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())
    override val sessions: StateFlow<List<ChatSession>> = list

    fun chat(id: String, text: String, at: Long) {
        list.value = list.value + ChatSession(id, "Chat $id", createdAt = at, updatedAt = at)
        messages.value = messages.value + (id to listOf(ChatMessage("$id-m", id, "user", text, createdAt = at)))
    }

    override suspend fun createSession(engine: EngineKind): ChatSession = error("unused")
    override suspend fun getSession(id: String): ChatSession? = list.value.firstOrNull { it.id == id }
    override fun messages(sessionId: String): Flow<List<ChatMessage>> = messages.map { it[sessionId].orEmpty() }
    override suspend fun append(message: ChatMessage) = error("unused")
    override suspend fun updateMessage(id: String, text: String, state: String) = error("unused")
    override suspend fun setThread(sessionId: String, threadId: String) = error("unused")
    override suspend fun rename(sessionId: String, title: String) = error("unused")
    override suspend fun deleteSession(sessionId: String) = error("unused")
    override fun workspace(sessionId: String): File = error("unused")
}
