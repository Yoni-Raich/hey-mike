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

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.ChatContext
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.enginecodex.ExternalChatgptTokens
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.conformance.workScope
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections

@OptIn(ExperimentalCoroutinesApi::class)
class CodexPairTest {
    @get:Rule val temp = TemporaryFolder()

    private class Pair(scope: TestScope) {
        val work = scope.workScope()
        val log: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val account = TestEngine(FakeAgentEngine(EngineKind.CODEX, work), "account", log)
        val chat = TestEngine(FakeAgentEngine(EngineKind.CODEX, work), "chat", log)
        @Volatile var live = "acc-1"
        val signIns: MutableList<kotlin.Pair<Boolean, String?>> = Collections.synchronizedList(mutableListOf())
        var lastRefresh: (suspend (String?) -> ExternalChatgptTokens)? = null
        val supplied: MutableList<ExternalChatgptTokens> = Collections.synchronizedList(mutableListOf())
        val pair = CodexPair(
            account,
            chat,
            signIn = { refresh, previous ->
                signIns += refresh to previous
                ExternalChatgptTokens("token-$live", live)
            },
            supply = { tokens, refresh ->
                log += "chat.supply"
                supplied += tokens
                lastRefresh = refresh
            },
        )
    }

    @Test
    fun `phone access is checked every time and never signs out the local vault`() = runTest {
        val p = Pair(this)
        p.account.fake.signedIn = false
        var approved = true
        val tokens = ExternalChatgptTokens("sample", "test")
        p.pair.usePhone("one") { check(approved); tokens }
        p.pair.connect()
        assertTrue(p.pair.account().signedIn)
        assertEquals(listOf(tokens), p.supplied)
        assertTrue(p.signIns.isEmpty())
        p.pair.releasePhone("old")
        assertTrue(p.pair.usingPhone)
        approved = false
        assertTrue(runCatching { p.pair.connect() }.isFailure)
        p.pair.logout()
        assertEquals(0, p.account.logouts)
        assertTrue(!p.pair.account().signedIn)
    }

    @Test
    fun `a recording is asked of and given to the chat engine`() = runTest {
        val p = Pair(this)
        val note = File(folder(), "note.m4a")
        assertTrue(p.pair.hears(EngineKind.CODEX, folder(), null, "m", note))
        assertEquals("heard", p.pair.startTurn("t", "note", emptyList(), null, null, dev.androidagent.core.DeviceCapabilities(), null, note))
        assertEquals(listOf(note), p.chat.recordings)
        assertTrue(p.account.recordings.isEmpty())
    }

    @Test
    fun `phone access cannot replace a local sign in`() = runTest {
        val p = Pair(this)
        p.account.fake.signedIn = true
        assertTrue(runCatching { p.pair.usePhone("one") { error("unused") } }.isFailure)
        assertTrue(!p.pair.usingPhone)
    }

    private fun folder(): File = File(temp.root, "תיקייה של צ'אט").also { it.mkdirs() }

    @Test
    fun `login, logout and completeLogin reach the account engine and never the chat engine`() = runTest {
        val p = Pair(this)
        p.account.fake.signedIn = false
        // A full sign-in.
        p.pair.login()
        p.pair.completeLogin("pasted")
        assertTrue(p.pair.account().signedIn)
        // A turn.
        p.pair.connect()
        val thread = p.pair.openSession(ChatContext("c1", EngineKind.CODEX, false), folder(), null, null, emptyList())
        p.pair.startTurn(thread, "Hello")
        testScheduler.advanceUntilIdle()
        // A switch, then a sign-out.
        p.live = "acc-2"
        p.pair.accountChanged()
        p.pair.connect()
        p.pair.logout()

        assertEquals(1, p.account.logins)
        assertEquals(1, p.account.completes)
        assertEquals(1, p.account.logouts)
        assertEquals(0, p.chat.logins)
        assertEquals(0, p.chat.completes)
        assertEquals(0, p.chat.logouts)
        assertEquals(0, p.chat.fake.logins)
        assertEquals(0, p.chat.fake.logouts)
        assertEquals(listOf("Hello"), p.chat.fake.turns.map { it.prompt })
        assertTrue(p.account.fake.turns.isEmpty())
    }

    @Test
    fun `connect while signed in supplies the token, then connects the chat engine, in that order`() = runTest {
        val p = Pair(this)
        p.pair.connect()
        assertEquals(listOf("account.connect", "chat.supply", "chat.connect"), p.log.toList())
        assertEquals(listOf(ExternalChatgptTokens("token-acc-1", "acc-1")), p.supplied.toList())
        assertEquals(listOf(false to null), p.signIns.toList())
    }

    @Test
    fun `connect while signed out does not touch the chat engine, and openSession fails with the sentence`() = runTest {
        val p = Pair(this)
        p.account.fake.signedIn = false
        p.pair.connect()
        try {
            p.pair.openSession(ChatContext("c1", EngineKind.CODEX, false), folder(), null, null, emptyList())
            fail("A signed-out Mike opens no Codex chat")
        } catch (e: IllegalStateException) {
            assertEquals("Sign in to ChatGPT in Mike first.", e.message)
        }
        try {
            p.pair.modelCatalog()
            fail("Nor reads the chat server's catalog")
        } catch (e: IllegalStateException) {
            assertEquals(CodexPair.SIGN_IN_FIRST, e.message)
        }
        assertTrue("The chat engine was never called: ${p.chat.calls}", p.chat.calls.isEmpty())
        assertTrue(p.chat.fake.opened.isEmpty())
        assertTrue(p.supplied.isEmpty())
        assertTrue(p.signIns.isEmpty())
    }

    @Test
    fun `the refresh the chat engine is given asks signIn(true, previousAccountId)`() = runTest {
        val p = Pair(this)
        p.pair.connect()
        val refreshed = p.lastRefresh!!.invoke("acc-1")
        assertEquals("acc-1", refreshed.accountId)
        assertEquals(listOf(false to null, true to "acc-1"), p.signIns.toList())
    }

    @Test
    fun `after accountChanged the next connect supplies the new account's token`() = runTest {
        val p = Pair(this)
        p.pair.connect()
        p.live = "acc-2"
        p.pair.accountChanged()
        assertEquals(1, p.chat.closes)
        assertEquals(0, p.account.closes)
        p.pair.connect()
        assertEquals(listOf("acc-1", "acc-2"), p.supplied.map { it.accountId })
        assertEquals(listOf("chat.supply", "chat.connect", "chat.close", "chat.supply", "chat.connect"), p.log.filter { it.startsWith("chat.") })
    }

    @Test
    fun `a turn's events come from the chat engine - an AccountChanged of the chat engine is dropped, one of the account engine arrives`() = runTest {
        val p = Pair(this)
        val seen = mutableListOf<EngineEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { p.pair.events.collect { seen += it } }
        p.pair.connect()
        p.chat.fake.script(null, ScriptedRun.build { reply("Hi") })
        val thread = p.pair.openSession(ChatContext("c1", EngineKind.CODEX, false), folder(), null, null, emptyList())
        p.pair.startTurn(thread, "Hello")
        testScheduler.advanceUntilIdle()
        p.chat.fake.emit(EngineEvent.AccountChanged(AccountStatus(true, "someone-else")))
        p.account.fake.emit(EngineEvent.Failure("The sign-in server stopped."))
        p.account.fake.signedIn = false

        assertTrue(seen.any { it is EngineEvent.TurnStarted && it.threadId == thread })
        assertTrue(seen.any { it is EngineEvent.TurnFinished && it.threadId == thread })
        assertEquals(listOf(false), seen.filterIsInstance<EngineEvent.AccountChanged>().map { it.status.signedIn })
        assertFalse("A failure of the account engine ends no chat", seen.any { it is EngineEvent.Failure })
    }

    @Test
    fun `usage is asked of the account engine`() = runTest {
        val p = Pair(this)
        p.pair.refreshUsage()
        assertEquals(1, p.account.usageReads)
        assertEquals(0, p.chat.usageReads)
        assertTrue(p.pair.account().signedIn)
        assertTrue(p.chat.calls.isEmpty())
    }

    /**
     * C1 of the review. The switch used to be `close()`, then the vault's swap, then
     * `accountChanged()`, with [CodexPair.account] taking no lock: a read that ran between the
     * close and the swap (another thread; here a yield) started the account engine on the old
     * account, and nothing closed it again. That test failed with "still holds acc-1".
     */
    @Test
    fun `a read that comes during a swap waits for it, and the account engine ends on the new account`() = runTest {
        val p = Pair(this)
        p.account.loads = { p.live }
        p.pair.connect()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        p.account.closeGate = gate
        val swap = launch { p.pair.swapAccount { p.live = "acc-2" } }
        testScheduler.advanceUntilIdle()
        launch { p.pair.account() }
        launch { p.pair.refreshUsage() }
        testScheduler.advanceUntilIdle()
        assertEquals("Nothing reached the account engine during the swap", listOf("acc-1"), p.account.loadedHistory.toList())
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        swap.join()
        assertEquals(listOf("acc-1", "acc-2"), p.account.loadedHistory.toList())
        assertEquals("acc-2", p.account.loaded)
        assertEquals(1, p.account.usageReads)
    }

    @Test
    fun `the swap closes both engines, swaps, and opens both again on the new account`() = runTest {
        val p = Pair(this)
        p.account.loads = { p.live }
        p.pair.connect()
        p.log.clear()
        p.pair.swapAccount {
            p.log += "swap"
            p.live = "acc-2"
        }
        assertEquals(listOf("chat.close", "account.close", "swap", "account.connect", "chat.supply", "chat.connect"), p.log.toList())
        assertEquals(listOf("acc-1", "acc-2"), p.supplied.map { it.accountId })
        assertEquals("acc-2", p.account.loaded)
    }

    @Test
    fun `a run that starts during a swap - a turn sent now, a helper waking its parent, a limit's continue - starts on the new account`() = runTest {
        val p = Pair(this)
        p.account.loads = { p.live }
        p.pair.connect()
        val thread = p.pair.openSession(ChatContext("c1", EngineKind.CODEX, false), folder(), null, null, emptyList())
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        p.account.closeGate = gate
        val swap = launch { p.pair.swapAccount { p.live = "acc-2" } }
        testScheduler.advanceUntilIdle()
        val before = p.supplied.size
        // Each of those reaches the pair as the coordinator's connect and account read, then a turn.
        launch {
            p.pair.connect(EngineKind.CODEX)
            p.pair.account(EngineKind.CODEX)
            p.pair.startTurn(thread, "Go on")
        }
        // A title, the catalog, a session opened again for a level change.
        launch { p.pair.renameThread(thread, "Title") }
        launch { p.pair.models() }
        launch { p.pair.openSession(ChatContext("c1", EngineKind.CODEX, true), folder(), thread, null, emptyList()) }
        testScheduler.advanceUntilIdle()
        assertEquals("No token was given during the swap", before, p.supplied.size)
        assertTrue("No turn started during the swap", p.chat.fake.turns.isEmpty())
        assertEquals(listOf("acc-1"), p.account.loadedHistory.toList())

        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        swap.join()
        assertEquals(listOf("Go on"), p.chat.fake.turns.map { it.prompt })
        assertEquals("Every token after the swap is the new account's", setOf("acc-2"), p.supplied.drop(before).map { it.accountId }.toSet())
        assertEquals(listOf("acc-1", "acc-2"), p.account.loadedHistory.toList())
    }

    @Test
    fun `sign-in calls and the chat server's refresh wait for a swap`() = runTest {
        val p = Pair(this)
        p.account.loads = { p.live }
        p.pair.connect()
        val refresh = p.lastRefresh!!
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        p.account.closeGate = gate
        val swap = launch { p.pair.swapAccount { p.live = "acc-2" } }
        testScheduler.advanceUntilIdle()
        val signInsBefore = p.signIns.size
        launch { refresh("acc-1") }
        launch { p.pair.login() }
        launch { p.pair.completeLogin("code") }
        testScheduler.advanceUntilIdle()
        assertEquals(signInsBefore, p.signIns.size)
        assertEquals(0, p.account.logins + p.account.completes)
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        swap.join()
        assertEquals(1, p.account.logins)
        assertEquals(1, p.account.completes)
        assertTrue("The refresh ran after the swap: ${p.signIns}", p.signIns.drop(signInsBefore).contains(true to "acc-1"))
        assertEquals(listOf("acc-1", "acc-2"), p.account.loadedHistory.toList())
        p.pair.logout()
        assertEquals(1, p.account.logouts)
    }

    /** I3 of the review: a connect wedged inside the pair's lock does not keep close from ending the engines. */
    @Test
    fun `close does not wait for ever behind a wedged connect, and closes both`() = runTest {
        val p = Pair(this)
        p.account.connectGate = kotlinx.coroutines.CompletableDeferred()
        val stuck = launch { p.pair.connect() }
        testScheduler.runCurrent()
        val closing = launch { p.pair.close() }
        testScheduler.advanceTimeBy(4_999)
        testScheduler.runCurrent()
        assertFalse("It waits for the lock a while", closing.isCompleted)
        testScheduler.advanceTimeBy(2)
        testScheduler.runCurrent()
        assertTrue("Then it closes without it", closing.isCompleted)
        assertEquals(1, p.account.closes)
        assertEquals(1, p.chat.closes)
        stuck.cancel()
    }

    @Test
    fun `close closes both`() = runTest {
        val p = Pair(this)
        p.pair.connect()
        p.pair.close()
        assertEquals(1, p.account.closes)
        assertEquals(1, p.chat.closes)
    }
}
