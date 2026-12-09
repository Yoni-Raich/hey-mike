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

package dev.androidagent.desktopapp.shell

import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameChat
import dev.androidagent.node.StopAll
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException

class NodeHolderTest {
    private val info = NodeInfo("", NodeKind.DESKTOP, "0.17.0", CONTRACT_VERSION)
    private val intents = listOf(StopAll("i-1"), AcceptConsent("i-2", 1), PrepareEngine("i-3", Engine.CODEX), RenameChat("i-4", "c-1", "x"))

    @Test
    fun `the starting node is STARTING with no chats and refuses every intent NOT_READY`() = runTest {
        val holder = NodeHolder(info)
        val node = holder.current.value
        assertTrue(node is StartingNode)
        assertSame(info, node.info)
        assertEquals(NodePhase.STARTING, node.state.value.phase)
        assertEquals(emptyList<Any>(), node.state.value.chats)
        for (intent in intents) {
            assertEquals(IntentResult.Refused(intent.id, RefusalCode.NOT_READY, "Mike is starting."), node.perform(intent))
        }
        assertEquals(QueryResult.Failed(RefusalCode.NOT_READY, "Mike is starting."), node.ask(Query.MemoryProfile))
        assertTrue(node.chat("c-1").first().gone)
        assertEquals(emptyList<Any>(), node.requests.toList())
    }

    @Test
    fun `ready swaps to the real node`() {
        val holder = NodeHolder(info)
        val real = SampleNodes.busy()
        holder.ready(real)
        assertSame(real, holder.current.value)
    }

    @Test
    fun `failed gives FAILED with the problem and refuses with it`() = runTest {
        val holder = NodeHolder(info)
        holder.failed("Mike could not read or write its folder.")
        val node = holder.current.value
        assertTrue(node is FailedNode)
        assertEquals(NodePhase.FAILED, node.state.value.phase)
        assertEquals("Mike could not read or write its folder.", node.state.value.problem)
        for (intent in intents) {
            assertEquals(IntentResult.Refused(intent.id, RefusalCode.FAILED, "Mike could not read or write its folder."), node.perform(intent))
        }
        assertEquals(QueryResult.Failed(RefusalCode.FAILED, "Mike could not read or write its folder."), node.ask(Query.MemoryProfile))
    }

    @Test
    fun `problemOf gives each sentence and never a path under the profile or a stack`() {
        val home = System.getProperty("user.home")
        val root = File(File(home, "AppData Local"), "HeyMike")
        val cases = listOf(
            IllegalStateException("The database in ${File(root, "node")} is in use by another store.") to
                "Mike's data is in use by another Mike.",
            GeneralSecurityException("The saved secret could not be opened") to "Windows could not open Mike's saved keys.",
            IOException("Could not write ${File(root, "node")}") to "Mike could not read or write its folder.",
            IllegalArgumentException("bad ${root.path}") to "Mike could not start (IllegalArgumentException).",
            RuntimeException("wrapped ${root.path}", GeneralSecurityException("inner")) to "Windows could not open Mike's saved keys.",
        )
        for ((error, sentence) in cases) {
            val problem = problemOf(error, root)
            assertEquals(sentence, problem)
            assertFalse(problem.contains(home))
            assertFalse(problem.contains("\n") || problem.contains("\tat ") || problem.contains("Exception:"))
        }
    }
}
