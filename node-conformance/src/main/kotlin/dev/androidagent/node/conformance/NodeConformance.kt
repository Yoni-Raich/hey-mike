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

package dev.androidagent.node.conformance

import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.Engine
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.ModelView
import dev.androidagent.node.NodePhase
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.node.testkit.nodeViolations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.util.UUID

/**
 * What every conformance suite shares: one [NodeHarness] per test, and the helpers the tests are
 * written with. A suite is written from the specs, never from one node's code; a node passes it
 * by extending the suite and giving [harness].
 *
 * Every test runs through [nodeTest]: the harness is made and goes quiet, the node must be
 * READY, the body runs, and then, inside the test's scope while the node's work can still run,
 * the node goes quiet again and its states must be consistent, also when the body failed. The
 * `@After` only closes the harness.
 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class NodeConformance {
    @get:Rule val temp = TemporaryFolder()

    /** A new node for one test, on [scope]'s virtual time. */
    protected abstract fun harness(scope: TestScope): NodeHarness

    private var opened: NodeHarness? = null
    private val chatsOfTheTest = LinkedHashSet<String>()

    /**
     * One test: open the harness, wait until it is quiet and check the node is READY, run
     * [body], then check [quietAndConsistent] in the same scope. When the body fails, its failure
     * is the one reported, and a failed end check is added to it as suppressed.
     */
    protected fun nodeTest(body: suspend TestScope.(NodeHarness) -> Unit): TestResult = runTest {
        check(opened == null) { "A test opens one harness" }
        val h = harness(this).also { opened = it }
        h.quiet()
        assertEquals("The node is READY before the test", NodePhase.READY, h.node.state.value.phase)
        var failure: Throwable? = null
        try {
            body(h)
        } catch (t: Throwable) {
            failure = t
            throw t
        } finally {
            try {
                h.quietAndConsistent()
            } catch (t: Throwable) {
                if (failure != null) failure.addSuppressed(t) else throw t
            }
        }
    }

    /** Close the harness of the test, after its scope has ended. */
    @After
    fun closeHarness() {
        val h = opened ?: return
        opened = null
        h.close()
    }

    // ---- Helpers ----

    protected fun id(): String = UUID.randomUUID().toString()

    /** Make a chat and answer its id. */
    protected suspend fun NodeHarness.newChat(engine: Engine? = null): String {
        val chatId = accepted(CreateChat(id(), engine = engine)).value
        assertTrue("CreateChat answers the new chat's id", !chatId.isNullOrBlank())
        chatsOfTheTest += chatId!!
        return chatId
    }

    protected suspend fun NodeHarness.chat(chatId: String): ChatState = node.chat(chatId).first()

    /** The chat as `NodeState.chats` lists it. */
    protected fun NodeHarness.listed(chatId: String) = node.state.value.chats.firstOrNull { it.id == chatId }

    protected suspend fun NodeHarness.accepted(intent: Intent): IntentResult.Accepted =
        when (val result = node.perform(intent)) {
            is IntentResult.Accepted -> result
            else -> throw AssertionError("$intent was not accepted: $result")
        }

    protected suspend fun NodeHarness.refusal(intent: Intent): RefusalCode =
        when (val result = node.perform(intent)) {
            is IntentResult.Refused -> result.code
            else -> throw AssertionError("$intent was not refused: $result")
        }

    /** Send [text] to an idle chat as a turn that plays [run], and let it start. */
    protected suspend fun NodeHarness.start(chatId: String, run: ScriptedRun = slow(), text: String = "Go") {
        script(chatId, run)
        accepted(Submit(id(), chatId, text, Delivery.SEND))
        advance(1_000)
    }

    /** Queue [text] in a chat that runs, and answer the queued item. */
    protected suspend fun NodeHarness.queue(chatId: String, text: String): QueuedItem {
        accepted(Submit(id(), chatId, text, Delivery.QUEUE))
        return chat(chatId).queued.last { it.text == text }
    }

    /** A chat that ran, was stopped and holds [texts] in its queue. */
    protected suspend fun NodeHarness.heldChat(vararg texts: String): String {
        val chatId = newChat()
        start(chatId)
        for (text in texts) queue(chatId, text)
        accepted(StopChat(id(), chatId))
        quiet()
        return chatId
    }

    /** The models of [engine], as the node lists them. */
    protected fun NodeHarness.modelsOf(engine: Engine): List<ModelView> =
        node.state.value.engines.firstOrNull { it.kind == engine }?.models.orEmpty()

    /** Every chat of the node, and every chat this test made, deleted ones included. */
    protected suspend fun NodeHarness.everyChat(): List<ChatState> =
        (node.state.value.chats.map { it.id } + chatsOfTheTest).distinct().map { chat(it) }

    /** The end of every test: nothing in flight, and the node's states consistent. */
    private suspend fun NodeHarness.quietAndConsistent() {
        quiet()
        assertEquals(emptyList<String>(), nodeViolations(node.state.value, everyChat()))
    }

    /** Every value the chat takes from now on, in order. A value set and replaced before anyone could read it may be missing. */
    protected fun TestScope.record(h: NodeHarness, chatId: String): List<ChatState> {
        val seen = mutableListOf<ChatState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { h.node.chat(chatId).collect { seen += it } }
        return seen
    }

    /** The statuses of [states], each run of one status once. */
    protected fun statuses(states: List<ChatState>): List<ChatStatus> =
        states.mapNotNull { it.summary?.status }.fold(mutableListOf()) { out, status -> out.also { if (it.lastOrNull() != status) it += status } }

    /** [expected] appears in [actual] in this order, maybe with other values between. */
    protected fun <T> assertInOrder(expected: List<T>, actual: List<T>) {
        var at = 0
        for (value in actual) if (at < expected.size && value == expected[at]) at++
        assertTrue("Expected $expected in this order within $actual", at == expected.size)
    }

    protected fun ChatState.userTexts(): List<String> = messages.filter { it.role == MessageRole.USER }.map { it.text }

    protected fun ChatState.user(text: String): ChatMessageView? = messages.lastOrNull { it.role == MessageRole.USER && it.text == text }

    protected fun ChatState.replied(text: String): Boolean = messages.any { it.role == MessageRole.ASSISTANT && it.text == text }

    protected fun ChatState.status(): ChatStatus = summary!!.status

    /** A turn that thinks for a minute of virtual time, then replies "Finished". */
    protected fun slow(): ScriptedRun = ScriptedRun.build { thinking(60_000); reply("Finished") }
}
