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
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitBook
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.LimitStop
import dev.androidagent.core.LimitTarget
import dev.androidagent.core.UsageLimitRecovery
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.Engine
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.LimitStage
import dev.androidagent.node.MessageRole
import dev.androidagent.node.NodePhase
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.SaveLimitPlan
import dev.androidagent.node.SetPermission
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Usage-limit recovery on the node: `UsageLimitRecovery` with [NodeLimitHost], its book in the
 * node's folder, its timer in the node's scope beside `platform.wake`. Times are virtual; a reset
 * is reached with `advance`, as `quiet` stops short of timers more than five minutes away.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NodeLimitHostTest : RunNodeTest() {
    private val hour = 3_600_000L

    /** [chatId] on [kind], whose turn stops at a usage limit that resets [after] from now. Answers the reset, epoch ms in whole seconds. */
    private suspend fun LocalNodeHarness.limited(kind: EngineKind, chatId: String, after: Long = hour, settle: Boolean = true): Long {
        if (store.sessions.value.none { it.id == chatId }) newChat(kind, chatId)
        val resetsAt = (now() + after) / 1_000 * 1_000
        script(chatId, ScriptedRun.build { thinking(10); limitReached(resetsAt) })
        accepted(Submit(id(), chatId, "Keep going", Delivery.SEND))
        if (settle) quiet() else advance(1_000)
        return resetsAt
    }

    /** The continue turns the engines were given in [chatId]'s threads. */
    private fun LocalNodeHarness.continues(chatId: String): Int {
        val session = store.sessions.value.firstOrNull { it.id == chatId } ?: return 0
        val threads = (listOfNotNull(session.engineThreadId) + session.parked.values.map { it.threadId }).toSet()
        return (codex.turns + claude.turns).count { it.threadId in threads && UsageLimitRecovery.CONTINUE_PROMPT in it.prompt }
    }

    private val LocalNodeHarness.limits get() = node.core.pickLimitIntents

    /** Two saved Codex accounts, the first live; answers their ids. Before the node starts. */
    private fun LocalNodeHarness.twoAccounts(): Pair<String, String> {
        val vault = accounts!!
        codexHome.mkdirs()
        val auth = File(codexHome, "auth.json")
        auth.writeText("a1")
        val first = vault.captureActive("one@example.test")!!.id
        auth.writeText("a2")
        val second = vault.captureActive("two@example.test")!!.id
        vault.activate(first)
        return first to second
    }

    @Test
    fun `a turn that ends with a limit gives a limit stop with resetsAt in milliseconds`() = runTest {
        val h = harness()
        val resetsAt = h.limited(EngineKind.CODEX, "chat")
        val chat = h.chat("chat")
        val stop = chat.limit!!.stop!!
        assertEquals(resetsAt, stop.resetsAt)
        assertEquals(LimitStage.STOPPED, stop.stage)
        assertEquals(SwitchTarget(Engine.CODEX), stop.target)
        assertEquals(ChatStatus.LIMIT_REACHED, chat.summary!!.status)
        assertEquals(resetsAt, chat.summary!!.resumesAt)
        assertEquals(resetsAt, h.limits.stops.value.getValue("chat").resetsAt)
        // Kept in the book, in the node's own folder.
        assertEquals(resetsAt, LimitBook(File(h.dataRoot, "limit-recovery.json")).read().stops.getValue("chat").resetsAt)
    }

    @Test
    fun `ContinueAtReset arms a timer and platform wake - at that time one continue turn is queued`() = runTest {
        val h = harness()
        val resetsAt = h.limited(EngineKind.CODEX, "chat")
        h.accepted(ContinueAtReset(id(), "chat"))
        val waiting = h.chat("chat")
        val at = waiting.limit!!.stop!!.continueAt!!
        assertEquals(ChatStatus.WAITING_FOR_RESET, waiting.summary!!.status)
        assertEquals(resetsAt + UsageLimitRecovery.RESET_GRACE_MS, at)
        assertEquals(NodeLimitHost.WAKE_ID to at, h.wakes.last())
        assertEquals(at, h.limits.host.armedAt)

        h.advance(at - h.now() - 1)
        assertEquals(0, h.continues("chat"))
        h.advance(1)
        h.quiet()
        assertEquals(1, h.continues("chat"))
        // The continue turn ran to its end: the chat is no longer stopped, and nothing is armed.
        assertNull(h.chat("chat").limit?.stop)
        assertNull(h.limits.host.armedAt)
        h.advance(hour)
        h.quiet()
        assertEquals(1, h.continues("chat"))
        // It reads as Mike's, not the user's words.
        assertTrue(h.chat("chat").messages.none { it.role == MessageRole.USER && UsageLimitRecovery.CONTINUE_PROMPT in it.text })
    }

    @Test
    fun `after a restart a due wait continues, a future one is armed again`() = runTest {
        val h = harness()
        // Two targets (core keeps one reset per account or engine): Codex frees in an hour, Claude in three.
        h.limited(EngineKind.CODEX, "soon")
        h.limited(EngineKind.CLAUDE, "later", after = 3 * hour)
        h.accepted(ContinueAtReset(id(), "soon"))
        h.accepted(ContinueAtReset(id(), "later"))
        val soon = h.chat("soon").limit!!.stop!!.continueAt!!
        val later = h.chat("later").limit!!.stop!!.continueAt!!

        // Mike is closed when the first wait is due.
        h.restartAfter(soon - h.now() + 1_000)
        h.quiet()
        assertEquals(1, h.continues("soon"))
        assertEquals(0, h.continues("later"))
        assertEquals(LimitStage.WAITING, h.chat("later").limit!!.stop!!.stage)
        assertEquals(later, h.limits.host.armedAt)
        assertEquals(NodeLimitHost.WAKE_ID to later, h.wakes.last())

        h.advance(later - h.now())
        h.quiet()
        assertEquals(1, h.continues("later"))
        assertEquals(1, h.continues("soon"))
    }

    @Test
    fun `CancelLimitWait disarms both`() = runTest {
        val h = harness()
        h.limited(EngineKind.CODEX, "chat")
        h.accepted(ContinueAtReset(id(), "chat"))
        val at = h.chat("chat").limit!!.stop!!.continueAt!!
        h.accepted(CancelLimitWait(id(), "chat"))
        assertEquals(NodeLimitHost.WAKE_ID to null, h.wakes.last())
        assertNull(h.limits.host.armedAt)
        assertEquals(ChatStatus.LIMIT_REACHED, h.chat("chat").summary!!.status)
        h.advance(at - h.now() + hour)
        h.quiet()
        assertEquals(0, h.continues("chat"))
        assertEquals(LimitStage.STOPPED, h.chat("chat").limit!!.stop!!.stage)
    }

    @Test
    fun `switchTo an account calls the account switch and, when it fails, the recovery tries no turn`() = runTest {
        val h = harness(vault = true)
        val (_, second) = h.twoAccounts()
        h.quiet()
        val calls = mutableListOf<String>()
        h.node.core.switchCodexAccount = { accountId -> calls += accountId; false }
        h.limited(EngineKind.CODEX, "chat")
        assertTrue(h.chat("chat").limit!!.options.any { it.target == SwitchTarget(Engine.CODEX, second) })

        h.accepted(SwitchAfterLimit(id(), "chat", SwitchTarget(Engine.CODEX, second)))
        h.quiet()
        assertEquals(listOf(second), calls)
        assertEquals(0, h.continues("chat"))
        val chat = h.chat("chat")
        assertEquals(LimitStage.STOPPED, chat.limit!!.stop!!.stage)
        assertTrue(chat.messages.any { it.role == MessageRole.NOTE && it.text.startsWith("Could not move to") })
        assertTrue(chat.queued.isEmpty())
    }

    @Test
    fun `switchTo an account moves the live account and continues there once`() = runTest {
        val h = harness(vault = true)
        val (first, second) = h.twoAccounts()
        h.quiet()
        h.limited(EngineKind.CODEX, "chat")
        h.accepted(SwitchAfterLimit(id(), "chat", SwitchTarget(Engine.CODEX, second)))
        h.quiet()
        assertEquals(second, h.accounts!!.state().activeId)
        assertEquals(1, h.continues("chat"))
        assertTrue(first != second)
    }

    @Test
    fun `SwitchAfterLimit to the other engine moves the chat and continues there once`() = runTest {
        val h = harness()
        h.limited(EngineKind.CODEX, "chat")
        h.accepted(SwitchAfterLimit(id(), "chat", SwitchTarget(Engine.CLAUDE)))
        h.quiet()
        val chat = h.chat("chat")
        assertEquals(Engine.CLAUDE, chat.selection.engine)
        assertNull(chat.selection.pending)
        assertEquals(1, h.claude.turns.count { UsageLimitRecovery.CONTINUE_PROMPT in it.prompt })
        assertTrue(h.codex.turns.none { UsageLimitRecovery.CONTINUE_PROMPT in it.prompt })
        assertNull(chat.limit?.stop)
        h.advance(hour)
        h.quiet()
        assertEquals(1, h.continues("chat"))
    }

    @Test
    fun `a chat deleted while it waits is forgotten`() = runTest {
        val h = harness()
        h.limited(EngineKind.CODEX, "chat")
        h.accepted(SaveLimitPlan(id(), "chat", LimitPlanView(continueAtReset = true)))
        h.accepted(ContinueAtReset(id(), "chat"))
        val at = h.limits.stops.value.getValue("chat").continueAt!!
        h.accepted(DeleteChat(id(), "chat"))
        h.quiet()
        assertNull(h.limits.stops.value["chat"])
        assertNull(h.limits.recovery.plans.value["chat"])
        assertNull(h.limits.host.armedAt)
        val book = LimitBook(File(h.dataRoot, "limit-recovery.json")).read()
        assertFalse("chat" in book.stops || "chat" in book.plans)
        h.advance(at - h.now() + hour)
        h.quiet()
        assertTrue(h.codex.turns.none { UsageLimitRecovery.CONTINUE_PROMPT in it.prompt })
    }

    // ---- The account switch waits for the running Codex chats ----

    /** A Codex chat "limited" with the plan "move to [second]", stopped while "busy" runs a minute-long turn on Codex. */
    private suspend fun LocalNodeHarness.limitedWhileBusy(second: String) {
        newChat(EngineKind.CODEX, "limited")
        accepted(SaveLimitPlan(id(), "limited", LimitPlanView(switchTo = listOf(SwitchTarget(Engine.CODEX, second)))))
        running(EngineKind.CODEX, "busy")
        limited(EngineKind.CODEX, "limited", settle = false)
    }

    @Test
    fun `the switch happens when the running Codex chat ends`() = runTest {
        val h = harness(vault = true)
        val (first, second) = h.twoAccounts()
        h.quiet()
        h.limitedWhileBusy(second)
        // Refused for now (a Codex chat runs): nothing switched, nothing continued, the recovery waits.
        assertEquals(first, h.accounts!!.state().activeId)
        assertEquals(0, h.continues("limited"))
        assertEquals(LimitStage.CONTINUING, h.chat("limited").limit!!.stop!!.stage)

        h.advance(60_000)
        h.quiet()
        assertEquals(second, h.accounts!!.state().activeId)
        assertEquals(1, h.continues("limited"))
        assertNull(h.chat("limited").limit?.stop)
    }

    @Test
    fun `the switch that waited for a running Codex chat does not happen twice`() = runTest {
        val h = harness(vault = true)
        val (_, second) = h.twoAccounts()
        h.quiet()
        val real = h.node.core.switchCodexAccount
        val done = mutableListOf<String>()
        h.node.core.switchCodexAccount = { accountId -> real(accountId).also { if (it) done += accountId } }
        h.limitedWhileBusy(second)
        h.advance(60_000)
        h.quiet()
        // More runs end and the queue moves: the recovery is spent.
        h.script("busy", slow())
        h.accepted(Submit(id(), "busy", "Again", Delivery.SEND))
        h.advance(30_000)
        h.queue("busy", "And again")
        h.advance(hour)
        h.quiet()
        assertEquals(listOf(second), done)
        assertEquals(1, h.continues("limited"))
    }

    @Test
    fun `StopAll while the switch waits for a running Codex chat drops the recovery`() = runTest {
        val h = harness(vault = true)
        val (first, second) = h.twoAccounts()
        h.quiet()
        h.limitedWhileBusy(second)
        h.accepted(StopAll(id()))
        assertNull(h.chat("limited").limit?.stop)
        h.advance(hour)
        h.quiet()
        assertEquals(first, h.accounts!!.state().activeId)
        assertEquals(0, h.continues("limited"))
    }

    @Test
    fun `two chats that hit the limit at the same moment move once and each continue once`() = runTest {
        val h = harness(vault = true)
        val (_, second) = h.twoAccounts()
        h.quiet()
        val real = h.node.core.switchCodexAccount
        val done = mutableListOf<String>()
        h.node.core.switchCodexAccount = { accountId -> real(accountId).also { if (it) done += accountId } }
        val plan = LimitPlanView(switchTo = listOf(SwitchTarget(Engine.CODEX, second)))
        for (chatId in listOf("x", "y")) {
            h.newChat(EngineKind.CODEX, chatId)
            h.accepted(SaveLimitPlan(id(), chatId, plan))
        }
        val resetsAt = (h.now() + hour) / 1_000 * 1_000
        for (chatId in listOf("x", "y")) {
            h.script(chatId, ScriptedRun.build { thinking(10); limitReached(resetsAt) })
            h.accepted(Submit(id(), chatId, "Keep going", Delivery.SEND))
        }
        h.quiet()
        assertEquals(listOf(second), done)
        assertEquals(1, h.continues("x"))
        assertEquals(1, h.continues("y"))
        assertNull(h.limits.stops.value["x"])
        assertNull(h.limits.stops.value["y"])
        // The account that was used up is the one known to be out, not the one they moved to.
        assertNull(h.limits.recovery.freeAt(LimitTarget(EngineKind.CODEX, second)))
    }

    // ---- What a continuation may do ----

    @Test
    fun `stopping a parent forgets its helper's limit stop and nothing continues at the reset`() = runTest {
        val h = harness()
        h.running(EngineKind.CODEX, "parent", ScriptedRun.build { thinking(4 * hour); reply("Parent done") })
        val child = h.platform.sessions.createChildSession("parent", EngineKind.CODEX, "Helper").id
        h.limited(EngineKind.CODEX, child, settle = false)
        h.accepted(ContinueAtReset(id(), child))
        assertEquals(LimitStage.WAITING, h.chat(child).limit!!.stop!!.stage)

        h.accepted(StopChat(id(), "parent"))
        assertNull(h.chat(child).limit?.stop)
        assertNull(h.limits.stops.value[child])
        h.advance(2 * hour)
        h.quiet()
        assertEquals(0, h.continues(child))
    }

    @Test
    fun `a continue turn runs with the permission the chat has at that moment`() = runTest {
        val h = harness()
        h.newChat(EngineKind.CODEX, "chat")
        h.accepted(SetPermission(id(), "chat", PermissionLevel.FULL))
        h.limited(EngineKind.CODEX, "chat")
        assertTrue(h.codex.opened.last { it.chat?.sessionId == "chat" }.chat!!.fullAccess)
        h.accepted(ContinueAtReset(id(), "chat"))
        h.accepted(SetPermission(id(), "chat", PermissionLevel.ASK))
        h.advance(h.limits.stops.value.getValue("chat").continueAt!! - h.now())
        h.quiet()
        assertEquals(1, h.continues("chat"))
        assertFalse(h.codex.opened.last { it.chat?.sessionId == "chat" }.chat!!.fullAccess)
    }

    @Test
    fun `a restart after the wake and before the continue turn starts queues no second one`() = runTest {
        var gate: CompletableDeferred<Unit>? = null
        val h = harness(wrap = { GatedEngine(it) { gate } })
        h.limited(EngineKind.CODEX, "chat")
        h.accepted(ContinueAtReset(id(), "chat"))
        val at = h.limits.stops.value.getValue("chat").continueAt!!
        gate = CompletableDeferred()
        h.advance(at - h.now())
        h.advance(1_000)
        // Woken: the continue turn was taken from the queue and is opening its thread.
        assertEquals(LimitPhase.CONTINUING, h.limits.stops.value.getValue("chat").phase)

        h.restart()
        h.quiet()
        // A continuation cut off by a restart is the user's to look at again, never sent again.
        val chat = h.chat("chat")
        assertEquals(LimitStage.STOPPED, chat.limit!!.stop!!.stage)
        assertTrue(chat.queued.isEmpty())
        gate!!.complete(Unit)
        h.advance(4 * hour)
        h.quiet()
        assertEquals(0, h.continues("chat"))
        assertTrue(h.chat("chat").queued.isEmpty())
    }

    // ---- The book ----

    private fun waitingBook(dataRoot: File, at: Long) {
        dataRoot.mkdirs()
        val stop = LimitStop("chat", LimitTarget(EngineKind.CODEX), resetsAt = at - 60_000, stoppedAt = 0, phase = LimitPhase.WAITING, continueAt = at)
        LimitBook(File(dataRoot, "limit-recovery.json")).write(LimitBook.Saved(stops = mapOf("chat" to stop)))
    }

    /** A chat with a message, so the start-up keeps it, made before the node starts. */
    private suspend fun LocalNodeHarness.savedChat() {
        platform.sessions.createSession(EngineKind.CODEX, "chat")
        platform.sessions.append(ChatMessage(id(), "chat", "user", "Keep going", 0))
    }

    @Test
    fun `a half-written book beside the saved one loses no wait, and the wait continues`() = runTest {
        val dataRoot = File(root, "צומת data")
        waitingBook(dataRoot, at = hour)
        // A write that died half way leaves its temporary file; the book itself is whole.
        File(dataRoot, ".limit-recovery.json.123.tmp").writeText("""{"stops":{"chat":{"sessionId":"ch""")
        val h = harness()
        h.savedChat()
        h.quiet()
        assertEquals(NodePhase.READY, h.node.state.value.phase)
        assertEquals(LimitPhase.WAITING, h.limits.stops.value.getValue("chat").phase)
        assertEquals(hour, h.limits.host.armedAt)
        h.advance(hour - h.now())
        h.quiet()
        assertEquals(1, h.continues("chat"))
    }

    @Test
    fun `a book that cannot be read does not stop the start`() = runTest {
        val dataRoot = File(root, "צומת data").apply { mkdirs() }
        File(dataRoot, "limit-recovery.json").writeText("""{"stops":{"chat":{"sessionId":"ch""")
        val h = harness()
        h.savedChat()
        h.quiet()
        assertEquals(NodePhase.READY, h.node.state.value.phase)
        assertTrue(h.limits.stops.value.isEmpty())
        assertNotNull(h.chat("chat").summary)
    }
}
