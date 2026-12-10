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

import dev.androidagent.core.CodexAccountVault
import dev.androidagent.core.EngineKind
import dev.androidagent.node.AddCodexAccount
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.SignIn
import dev.androidagent.node.SignOut
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.SwitchCodexAccount
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Codex accounts over a [CodexAccountVault] in a temporary folder, with made-up `auth.json`
 * files whose text is the account's id. Codex is a [CodexPair]: [EngineTestNode.account] is
 * Mike's own sign-in, [EngineTestNode.codex] the chat server.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CodexAccountIntentsTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: EngineTestNode? = null

    private suspend fun TestScope.node(vault: Boolean = true): EngineTestNode {
        val n = EngineTestNode(this, temp.root, pair = true, vault = vault)
        opened = n
        if (vault) n.signInAs("acc-a")
        n.quiet()
        return n
    }

    @After
    fun close() {
        opened?.close()
    }

    private fun EngineTestNode.live(): String = File(codexHome, CodexAccountVault.AUTH_FILE).readText()

    /** Save acc-a, then sign in as acc-b and save it too; answers the two ids. */
    private suspend fun EngineTestNode.twoAccounts(): Pair<String, String> {
        val a = accepted(AddCodexAccount("add-a")).value!!
        signInAs("acc-b")
        val b = accepted(AddCodexAccount("add-b")).value!!
        quiet()
        return a to b
    }

    @Test
    fun `add, switch, remove change CodexAccounts as expected`() = runTest {
        val n = node()
        val a = n.accepted(AddCodexAccount("add-a")).value!!
        n.quiet()
        var accounts = n.node.state.value.codexAccounts
        assertEquals(listOf("acc-a@example.test"), accounts.accounts.map { it.label })
        assertEquals(a, accounts.activeId)

        n.signInAs("acc-b")
        val b = n.accepted(AddCodexAccount("add-b")).value!!
        n.quiet()
        accounts = n.node.state.value.codexAccounts
        assertEquals(listOf("acc-a@example.test", "acc-b@example.test"), accounts.accounts.map { it.label })
        assertEquals(b, accounts.activeId)
        assertFalse(accounts.switching)

        n.accepted(SwitchCodexAccount("sw", a))
        n.quiet()
        accounts = n.node.state.value.codexAccounts
        assertEquals(a, accounts.activeId)
        assertFalse(accounts.switching)
        assertEquals("acc-a", n.live())
        assertFalse(n.engine(Engine.CODEX).busy)
        assertTrue(n.engine(Engine.CODEX).signIn is SignIn.SignedIn)

        n.accepted(RemoveCodexAccount("rm", b))
        n.quiet()
        accounts = n.node.state.value.codexAccounts
        assertEquals(listOf(a), accounts.accounts.map { it.id })
        assertEquals(a, accounts.activeId)
        n.refused(RemoveCodexAccount("rm-again", b), RefusalCode.NOT_FOUND)
        n.refused(SwitchCodexAccount("sw-gone", b), RefusalCode.NOT_FOUND)
        // Mike's own home only: nothing was written outside the test's folder.
        assertTrue(n.accounts!!.state().accounts.isNotEmpty())
    }

    @Test
    fun `switch while a Codex chat runs is BUSY`() = runTest {
        val n = node()
        val (a, _) = n.twoAccounts()
        val chatId = n.chatOn(EngineKind.CODEX, "codex-chat")
        n.startRun(chatId, EngineKind.CODEX)
        n.refused(SwitchCodexAccount("sw", a), RefusalCode.BUSY)
        assertEquals("acc-b", n.live())
        n.quiet()
        n.accepted(SwitchCodexAccount("sw2", a))
        n.quiet()
        assertEquals("acc-a", n.live())
    }

    @Test
    fun `removing the active account is CONFLICT`() = runTest {
        val n = node()
        val (_, b) = n.twoAccounts()
        n.refused(RemoveCodexAccount("rm", b), RefusalCode.CONFLICT)
        assertEquals(2, n.node.state.value.codexAccounts.accounts.size)
        assertEquals(b, n.node.state.value.codexAccounts.activeId)
    }

    @Test
    fun `during a switch switching is true and Codex is busy`() = runTest {
        val n = node()
        val (a, _) = n.twoAccounts()
        val gate = CompletableDeferred<Unit>()
        n.account.closeGate = gate
        n.accepted(SwitchCodexAccount("sw", a))
        n.quiet()
        assertTrue(n.node.state.value.codexAccounts.switching)
        assertTrue(n.engine(Engine.CODEX).busy)
        assertFalse("No Codex chat may start under the swap", n.engine(Engine.CODEX).ready)
        assertTrue("The queue is paused", n.node.core.queue.paused.value)
        n.refused(SignOut("out", Engine.CODEX), RefusalCode.BUSY)
        n.refused(StartSignIn("in", Engine.CODEX), RefusalCode.BUSY)
        n.refused(SwitchCodexAccount("sw2", a), RefusalCode.BUSY)
        n.refused(AddCodexAccount("add"), RefusalCode.BUSY)
        assertEquals("The vault waits for Codex to close", "acc-b", n.live())

        gate.complete(Unit)
        n.quiet()
        assertFalse(n.node.state.value.codexAccounts.switching)
        assertFalse(n.engine(Engine.CODEX).busy)
        assertTrue(n.engine(Engine.CODEX).ready)
        assertFalse(n.node.core.queue.paused.value)
        assertEquals("acc-a", n.live())
    }

    @Test
    fun `after a switch the chat engine was given the new token before the next turn`() = runTest {
        val n = node()
        val (a, _) = n.twoAccounts()
        val chatId = n.chatOn(EngineKind.CODEX, "codex-chat")
        n.startRun(chatId, EngineKind.CODEX)
        n.quiet()
        assertEquals("acc-b", n.supplied.last().accountId)

        n.accepted(SwitchCodexAccount("sw", a))
        n.quiet()
        n.log.clear()
        n.startRun(chatId, EngineKind.CODEX)
        n.quiet()
        val log = n.log.toList()
        val supply = log.indexOf("chat.supply:acc-a")
        val open = log.indexOf("chat.openSession")
        assertTrue("$log", supply >= 0 && open > supply)
        assertFalse("$log", log.contains("chat.supply:acc-b"))
        assertEquals(2, n.codex.fake.turns.size)
        // The chat server was never signed in or out.
        assertEquals(0, n.codex.logins + n.codex.logouts + n.codex.completes)
        assertEquals(0, n.codex.fake.logins + n.codex.fake.logouts)
    }

    /**
     * C1: during a switch a turn sent now is refused with a reason, and a run that reaches Codex
     * anyway (a helper waking its parent goes to the runs directly, past the paused queue) waits
     * for the swap and runs on the new account. Afterwards the account engine holds the new one.
     */
    @Test
    fun `during a switch a turn sent now is BUSY and a helper's wake runs on the new account`() = runTest {
        val n = node()
        val (a, _) = n.twoAccounts()
        n.account.loads = { n.live() }
        val chatId = n.chatOn(EngineKind.CODEX, "codex-chat")
        val parent = n.chatOn(EngineKind.CODEX, "parent-chat")
        // A waiting turn on a chat that is held: its run was stopped.
        n.startRun(chatId, EngineKind.CODEX)
        n.node.core.queue.enqueue(dev.androidagent.core.QueuedTurn("waiting", chatId, "Then this"))
        n.accepted(dev.androidagent.node.StopChat("stop", chatId))
        n.quiet()
        assertTrue(n.node.core.queue.turns.value.any { it.id == "waiting" })

        val gate = CompletableDeferred<Unit>()
        n.account.closeGate = gate
        n.accepted(SwitchCodexAccount("sw", a))
        n.quiet()
        assertTrue(n.node.state.value.codexAccounts.switching)
        val sentNow = n.node.perform(dev.androidagent.node.SendQueuedNow("now", chatId, "waiting"))
        assertEquals(RefusalCode.BUSY, (sentNow as IntentResult.Refused).code)
        assertEquals("Codex is switching accounts. Send it again when that is done.", sentNow.message)
        val before = n.supplied.size
        n.codex.fake.script(n.sync.sessions.value.single { it.id == parent }.engineThreadId, dev.androidagent.node.testkit.ScriptedRun.build { reply("Seen") })
        val woke = async { n.node.core.runs.deliverAgentContext(n.sync.getSession(parent)!!, "A helper is done.") { true } }
        n.quiet()
        assertEquals("No token was given under the swap", before, n.supplied.size)

        gate.complete(Unit)
        n.quiet()
        assertTrue(woke.await())
        n.quiet()
        assertFalse(n.node.state.value.codexAccounts.switching)
        assertEquals("acc-a", n.live())
        assertEquals("The account engine ends on the new account", "acc-a", n.account.loaded)
        assertEquals(setOf("acc-a"), n.supplied.drop(before).map { it.accountId }.toSet())
        assertTrue(n.codex.fake.turns.any { it.prompt.contains("A helper is done.") })
    }

    @Test
    fun `with no vault the three intents are UNSUPPORTED`() = runTest {
        val n = node(vault = false)
        n.refused(AddCodexAccount("add"), RefusalCode.UNSUPPORTED)
        n.refused(SwitchCodexAccount("sw", "any"), RefusalCode.UNSUPPORTED)
        n.refused(RemoveCodexAccount("rm", "any"), RefusalCode.UNSUPPORTED)
        assertEquals(dev.androidagent.node.CodexAccounts(), n.node.state.value.codexAccounts)
        assertTrue(n.node.core.switchCodexAccount("any").not())
    }
}
