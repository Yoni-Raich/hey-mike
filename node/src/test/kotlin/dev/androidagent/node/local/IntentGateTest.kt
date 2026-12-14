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

import dev.androidagent.node.CreateChat
import dev.androidagent.node.Engine
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RecentFolder
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameChat
import dev.androidagent.node.SetPermission
import dev.androidagent.node.CheckStop
import dev.androidagent.node.ForceStop
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.workScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IntentGateTest {
    private var now = 0L
    private val handled = mutableListOf<String>()

    private fun TestScope.gate(handle: suspend (Intent, Origin) -> IntentResult = { intent, _ -> accept(intent) }): IntentGate =
        IntentGate(workScope(), { now }, handle) { listOf(RecentFolder("C:\\projects\\known", "known", 1)) }

    private suspend fun accept(intent: Intent): IntentResult {
        handled += intent.id
        yield()
        return IntentResult.Accepted(intent.id)
    }

    private fun rename(id: String) = RenameChat(id, "chat", "Title $id")

    @Test
    fun `100 intents sent one after another take effect in that order`() = runTest {
        val gate = gate()
        // Each caller hands its intent over at once, in call order; the handler yields between them.
        val answers = (1..100).map { n -> async(start = CoroutineStart.UNDISPATCHED) { gate.perform(rename("i$n"), Origin.Local) } }
        answers.forEach { it.await() }
        assertEquals((1..100).map { "i$it" }, handled)
    }

    @Test
    fun `a caller cancelled while it waits - the intent still ran once, and outcome(id) has its result`() = runTest {
        val release = CompletableDeferred<Unit>()
        var runs = 0
        val gate = gate { intent, _ ->
            runs++
            release.await()
            IntentResult.Accepted(intent.id, "done")
        }
        val caller = launch { gate.perform(rename("slow"), Origin.Local) }
        advanceUntilIdle()
        caller.cancel()
        advanceUntilIdle()
        assertNull("No result while the handler still runs", gate.outcome("slow"))
        release.complete(Unit)
        gate.idle()
        assertEquals(1, runs)
        assertEquals(IntentResult.Accepted("slow", "done"), gate.outcome("slow"))
    }

    @Test
    fun `the same id twice runs once and both answers are equal`() = runTest {
        var runs = 0
        val gate = gate { intent, _ ->
            runs++
            yield()
            IntentResult.Accepted(intent.id, "value-$runs")
        }
        val first = async { gate.perform(rename("same"), Origin.Local) }
        val second = async { gate.perform(rename("same"), Origin.Local) }
        assertEquals(first.await(), second.await())
        assertEquals(IntentResult.Accepted("same", "value-1"), first.await())
        assertEquals(1, runs)
        // Asked again later, it still does nothing.
        assertEquals(IntentResult.Accepted("same", "value-1"), gate.perform(rename("same"), Origin.Local))
        assertEquals(1, runs)
    }

    @Test
    fun `1,001 young results are all kept`() = runTest {
        val gate = gate()
        repeat(1_001) { gate.perform(rename("i$it"), Origin.Local) }
        repeat(1_001) { assertNotNull("i$it", gate.outcome("i$it")) }
    }

    @Test
    fun `of 1,500 results where the first 500 are older than ten minutes, those 500 are gone and 1,000 stay`() = runTest {
        val gate = gate()
        repeat(500) { gate.perform(rename("old$it"), Origin.Local) }
        now += IntentGate.KEEP_MILLIS + 1
        repeat(1_000) { gate.perform(rename("new$it"), Origin.Local) }
        repeat(500) { assertNull("old$it", gate.outcome("old$it")) }
        repeat(1_000) { assertNotNull("new$it", gate.outcome("new$it")) }
    }

    @Test
    fun `never more than 20,000`() = runTest {
        val gate = gate()
        // All young: only the cap can drop one.
        repeat(20_001) { gate.perform(rename("i$it"), Origin.Local) }
        assertNull(gate.outcome("i0"))
        assertNotNull(gate.outcome("i1"))
        assertNotNull(gate.outcome("i20000"))
        assertEquals(20_000, (0..20_000).count { gate.outcome("i$it") != null })
    }

    @Test
    fun `a LOCAL_ONLY intent from a remote origin is refused LOCAL_ONLY and its handler never ran`() = runTest {
        val gate = gate()
        val result = gate.perform(SetPermission("p", "chat", PermissionLevel.FULL), Origin.Remote("phone"))
        assertEquals(RefusalCode.LOCAL_ONLY, (result as IntentResult.Refused).code)
        assertEquals("p", result.intentId)
        assertTrue(handled.isEmpty())
        // The same intent from this machine reaches the handler.
        assertTrue(gate.perform(SetPermission("p2", "chat", PermissionLevel.FULL), Origin.Local) is IntentResult.Accepted)
        assertEquals(listOf("p2"), handled)
    }

    @Test
    fun `an intent with an UNKNOWN engine is INVALID`() = runTest {
        val gate = gate()
        val result = gate.perform(CreateChat("c", engine = Engine.UNKNOWN), Origin.Local)
        assertEquals(RefusalCode.INVALID, (result as IntentResult.Refused).code)
        assertTrue(handled.isEmpty())
    }

    @Test
    fun `a folder a remote UI names that is not a recent folder is NOT_ALLOWED, a recent one goes on`() = runTest {
        val gate = gate()
        val refused = gate.perform(CreateChat("c1", folder = "C:\\projects\\other"), Origin.Remote("phone"))
        assertEquals(RefusalCode.NOT_ALLOWED, (refused as IntentResult.Refused).code)
        assertTrue(gate.perform(CreateChat("c2", folder = "C:\\projects\\known"), Origin.Remote("phone")) is IntentResult.Accepted)
        assertTrue(gate.perform(CreateChat("c3", folder = "C:\\projects\\other"), Origin.Local) is IntentResult.Accepted)
        assertEquals(listOf("c2", "c3"), handled)
    }

    @Test
    fun `a handler that throws answers FAILED and the next intent runs`() = runTest {
        val gate = gate { intent, _ ->
            if (intent.id == "boom") throw IllegalStateException("C:\\Users\\someone\\secret path broke")
            accept(intent)
        }
        val failed = gate.perform(rename("boom"), Origin.Local) as IntentResult.Refused
        assertEquals(RefusalCode.FAILED, failed.code)
        assertEquals(IntentGate.FAILED, failed.message)
        assertTrue(gate.perform(rename("next"), Origin.Local) is IntentResult.Accepted)
        assertEquals(listOf("next"), handled)
    }

    /**
     * The JVM cannot make an intent outside the contract (`Intent` is sealed and its class file
     * names its subclasses), so a node meets one only when the contract on its class path is newer
     * than the node: then the node's exhaustive `when` throws `NoWhenBranchMatchedException`.
     */
    @Test
    fun `an unrecognised intent answers Unrecognized`() = runTest {
        val gate = gate { intent, _ ->
            if (intent.id == "new-kind") throw NoWhenBranchMatchedException()
            accept(intent)
        }
        assertEquals(IntentResult.Unrecognized("new-kind"), gate.perform(rename("new-kind"), Origin.Local))
        assertTrue(gate.perform(rename("next"), Origin.Local) is IntentResult.Accepted)
    }

    @Test
    fun `after close every waiting and later intent answers FAILED, and the running one when it is abandoned`() = runTest {
        val release = CompletableDeferred<Unit>()
        val gate = gate { intent, _ ->
            release.await()
            IntentResult.Accepted(intent.id)
        }
        val running = async { gate.perform(rename("a"), Origin.Local) }
        val waiting = async { gate.perform(rename("b"), Origin.Local) }
        advanceUntilIdle()
        gate.close()
        assertEquals(IntentResult.Refused("b", RefusalCode.FAILED, IntentGate.CLOSED), waiting.await())
        assertEquals(IntentResult.Refused("c", RefusalCode.FAILED, IntentGate.CLOSED), gate.perform(rename("c"), Origin.Local))
        assertFalse("The running one is not answered yet: it may still take effect", running.isCompleted)
        gate.abandonRunning()
        assertEquals(IntentResult.Refused("a", RefusalCode.FAILED, IntentGate.CLOSED_MIDWAY), running.await())
        assertEquals(running.await(), gate.outcome("a"))
        gate.idle()
    }

    /** I1 of the review: a stop does not wait behind a slow intent. It used to wait for "slow" to end. */
    @Test
    fun `a stop is handled while a slow intent holds the main lane`() = runTest {
        val release = CompletableDeferred<Unit>()
        val seen = mutableListOf<String>()
        val gate = gate { intent, _ ->
            seen += intent.id
            if (intent.id == "slow") release.await()
            IntentResult.Accepted(intent.id)
        }
        val slow = async { gate.perform(rename("slow"), Origin.Local) }
        advanceUntilIdle()
        for (stop in listOf(StopChat("stop", "chat"), StopAll("all"), CheckStop("check", "chat"), ForceStop("force", "chat"))) {
            assertEquals(IntentResult.Accepted(stop.id), gate.perform(stop, Origin.Local))
        }
        assertFalse(slow.isCompleted)
        release.complete(Unit)
        assertEquals(IntentResult.Accepted("slow"), slow.await())
        advanceUntilIdle()
        gate.idle()
        assertEquals(listOf("slow", "stop", "all", "check", "force"), seen.take(5))
    }

    /**
     * A stop that overtook an intent that may start a run in its chat runs again after it: the
     * run it would have stopped had it waited is stopped. Not for an intent about another chat.
     */
    @Test
    fun `a stop that overtook an intent of its chat runs once more after it`() = runTest {
        val release = CompletableDeferred<Unit>()
        val stops = mutableListOf<Pair<String, String>>()
        val gate = gate { intent, _ ->
            when (intent) {
                is StopChat -> stops += intent.chatId to intent.id
                is StopAll -> stops += "all" to intent.id
                is Submit -> release.await()
                else -> Unit
            }
            IntentResult.Accepted(intent.id)
        }
        val submit = async { gate.perform(Submit("send", "a", "Hello"), Origin.Local) }
        advanceUntilIdle()
        gate.perform(StopChat("stop-a", "a"), Origin.Local)
        gate.perform(StopChat("stop-b", "b"), Origin.Local)
        gate.perform(StopAll("all"), Origin.Local)
        assertEquals(listOf("a" to "stop-a", "b" to "stop-b", "all" to "all"), stops.toList())
        release.complete(Unit)
        submit.await()
        advanceUntilIdle()
        gate.idle()
        assertEquals(
            "After the submit: the stop of its chat and stop all, not the other chat's",
            listOf("a" to "stop-a", "all" to "all"),
            stops.drop(3),
        )
        assertEquals("The second run remembers nothing of its own", IntentResult.Accepted("stop-a"), gate.outcome("stop-a"))
        // A stop with no intent running beside it runs once.
        gate.perform(StopChat("stop-again", "a"), Origin.Local)
        advanceUntilIdle()
        assertEquals(1, stops.count { it.second == "stop-again" })
    }

    /** I3 of the review: the intent that runs when the gate closes keeps its real answer. */
    @Test
    fun `the intent that runs at close keeps its real answer`() = runTest {
        val release = CompletableDeferred<Unit>()
        val gate = gate { intent, _ ->
            release.await()
            IntentResult.Accepted(intent.id)
        }
        val running = async { gate.perform(rename("a"), Origin.Local) }
        advanceUntilIdle()
        gate.close()
        release.complete(Unit)
        assertEquals(IntentResult.Accepted("a"), running.await())
        gate.abandonRunning()
        assertEquals(IntentResult.Accepted("a"), gate.outcome("a"))
    }
}
