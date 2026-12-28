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

import dev.androidagent.node.NodePhase
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What [NodeConformance.nodeTest] promises every suite test: READY first, the end check inside the test's scope, and the body's own failure reported. */
class NodeTestWrapperTest {
    /** A suite with no tests of its own, whose harness counts its calls. */
    private class Probe(private val phase: NodePhase = NodePhase.READY) : NodeConformance() {
        val calls = mutableListOf<String>()

        override fun harness(scope: TestScope): NodeHarness {
            val inner = ScriptedNodeHarness(scope)
            inner.node.setState { it.copy(phase = phase) }
            return object : NodeHarness by inner {
                override suspend fun quiet() {
                    calls += "quiet"
                    inner.quiet()
                }

                override fun close() {
                    calls += "close"
                    inner.close()
                }
            }
        }

        fun run(body: suspend TestScope.(NodeHarness) -> Unit) = nodeTest(body)
    }

    /** A chat whose queue is held with no reason: a state no node may show. */
    private fun NodeHarness.breakTheState() {
        (node as ScriptedNode).setChat("broken") { it.copy(queueHeld = true) }
    }

    @Test
    fun theHarnessGoesQuietFirstAndAgainAtTheEndAndOnlyTheAfterClosesIt() {
        val probe = Probe()
        probe.run { probe.calls += "body" }
        assertEquals(listOf("quiet", "body", "quiet"), probe.calls)
        probe.closeHarness()
        assertEquals(listOf("quiet", "body", "quiet", "close"), probe.calls)
    }

    @Test
    fun theEndCheckFindsAStateNoNodeMayShow() {
        val probe = Probe()
        val failure = runCatching { probe.run { h -> h.breakTheState() } }.exceptionOrNull()
        assertTrue("$failure", failure is AssertionError && "queueHeld" in failure.message.orEmpty())
        probe.closeHarness()
    }

    @Test
    fun aFailingBodyReportsItsOwnFailureWithTheEndCheckSuppressed() {
        val probe = Probe()
        val failure = runCatching {
            probe.run { h ->
                h.breakTheState()
                throw IllegalStateException("The body failed")
            }
        }.exceptionOrNull()
        assertTrue("$failure", failure is IllegalStateException && failure.message == "The body failed")
        val suppressed = failure!!.suppressed.toList()
        assertEquals(1, suppressed.size)
        assertTrue("queueHeld" in suppressed.single().message.orEmpty())
        assertEquals(listOf("quiet", "quiet"), probe.calls)
        probe.closeHarness()
    }

    @Test
    fun aNodeThatIsNotReadyFailsBeforeTheBody() {
        val probe = Probe(NodePhase.STARTING)
        var ran = false
        val failure = runCatching { probe.run { ran = true } }.exceptionOrNull()
        assertTrue("$failure", failure is AssertionError && "READY" in failure.message.orEmpty())
        assertFalse(ran)
        probe.closeHarness()
    }
}
