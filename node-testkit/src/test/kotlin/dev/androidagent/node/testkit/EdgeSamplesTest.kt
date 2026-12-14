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

package dev.androidagent.node.testkit

import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.Engine
import dev.androidagent.node.LimitStage
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.RunResult
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.SignIn
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Modifier

class EdgeSamplesTest {
    private val hebrew = Regex("[\\u0590-\\u05FF]")
    private val latin = Regex("[A-Za-z]")

    @Test
    fun `every new node passes nodeViolations`() {
        for (node in listOf(SampleNodes.edgeCases(), SampleNodes.signedOut(), SampleNodes.runtimeError())) node.assertConsistent()
    }

    @Test
    fun `every chat of busy is still in edgeCases, unchanged`() = runTest {
        val busy = SampleNodes.busy()
        val edge = SampleNodes.edgeCases()
        val busyIds = busy.state.value.chats.map { it.id }
        assertEquals(24, busyIds.size)
        for (id in busyIds) assertEquals(id, busy.c(id), edge.c(id))
        val edgeIds = edge.state.value.chats.map { it.id }.toSet()
        assertTrue(edgeIds.containsAll(busyIds))
        assertTrue((edgeIds - busyIds.toSet()).all { it.startsWith("edge-") })
        // The node-wide state is busy()'s.
        assertEquals(busy.state.value.copy(chats = emptyList(), queue = emptyList()), edge.state.value.copy(chats = emptyList(), queue = emptyList()))
    }

    @Test
    fun `each edge chat holds the one thing it is for`() = runTest {
        val node = SampleNodes.edgeCases()
        suspend fun chat(id: String): ChatState = node.c(id).also { assertNotNull(id, it.summary) }

        val longTitle = chat(SampleIds.EDGE_LONG_TITLE).summary!!.title
        assertEquals(140, longTitle.length)

        val mixed = chat(SampleIds.EDGE_MIXED_TITLE).summary!!.title
        assertTrue(hebrew.containsMatchIn(mixed) && latin.containsMatchIn(mixed))

        assertTrue(chat(SampleIds.EDGE_TITLE_PENDING).summary!!.titlePending)

        chat(SampleIds.EDGE_BLANK).let {
            assertTrue(it.summary!!.blank)
            assertNotNull(it.summary!!.folder)
            assertTrue(it.messages.isEmpty())
            assertTrue(it.composer.canChangeFolder)
        }

        val roles = chat(SampleIds.EDGE_ROLES).messages.map { it.role }.toSet()
        assertTrue(roles.containsAll(listOf(MessageRole.SYSTEM, MessageRole.REMOTE_ACTIVITY, MessageRole.SUBAGENT)))
        assertTrue(roles.any { it !in knownRoles })

        val states = chat(SampleIds.EDGE_MESSAGE_STATES).messages.map { it.state }.toSet()
        assertTrue(states.containsAll(listOf(MessageState.ERROR, MessageState.FAILED, MessageState.EXPIRED_AFTER_TAPS)))
        assertTrue(states.any { it !in knownStates })

        chat(SampleIds.EDGE_LONG_APPROVAL).let {
            assertEquals(ChatStatus.NEEDS_APPROVAL, it.summary!!.status)
            assertEquals(30, it.run.approval!!.command!!.lines().size)
        }

        // An approval of kind UNKNOWN is not among the samples: nodeViolations refuses any UNKNOWN value.
        assertTrue(node.chats().none { it.run.approval?.kind == ApprovalKind.UNKNOWN })

        chat(SampleIds.EDGE_APPROVAL_ANSWERS).let {
            assertNotNull(it.run.approval)
            assertTrue(it.composer.answersRequest)
        }

        chat(SampleIds.EDGE_CANNOT_STEER).let {
            assertEquals(ChatStatus.WORKING, it.summary!!.status)
            assertEquals(DeliveryForce.ENGINE_CANNOT_STEER, it.composer.forced)
            assertEquals(setOf(Delivery.QUEUE), it.composer.choices)
            assertTrue(it.composer.canStop)
        }

        chat(SampleIds.EDGE_HOME_UNREACHABLE).let {
            assertEquals(ComposerBlock.HOME_NOT_REACHABLE, it.composer.blocked)
            assertFalse(it.composer.canSubmit)
        }

        chat(SampleIds.EDGE_LIMIT_SWITCHING).limit!!.stop!!.let {
            assertEquals(LimitStage.SWITCHING, it.stage)
            assertNull(it.continueAt)
        }
        chat(SampleIds.EDGE_LIMIT_CONTINUING).limit!!.stop!!.let {
            assertEquals(LimitStage.CONTINUING, it.stage)
            assertEquals(SampleNodes.NOW, it.continueAt)
        }

        chat(SampleIds.EDGE_QUEUE_RESTARTED).let {
            assertEquals(ChatStatus.QUEUE_HELD, it.summary!!.status)
            assertEquals(QueueHoldReason.RESTARTED, it.queueHoldReason)
            assertTrue(it.queued.isNotEmpty() && it.queued.all { item -> item.held })
        }

        chat(SampleIds.EDGE_QUEUE_THREE).let {
            assertTrue(it.run.active)
            assertEquals(3, it.queued.size)
            assertTrue(it.queued.any { item -> item.model != null && item.effort != null })
            assertTrue(it.queued.any { item -> item.attachments.isNotEmpty() })
        }

        assertEquals(RunResult.UNCERTAIN, chat(SampleIds.EDGE_UNCERTAIN).run.result)

        // A chat of status UNKNOWN is not among the samples, for the same reason as the approval above.
        assertTrue(node.state.value.chats.none { it.status == ChatStatus.UNKNOWN })

        assertEquals(60, chat(SampleIds.EDGE_SIXTY_MESSAGES).messages.size)

        assertEquals(SampleNodes.NOW - SampleNodes.DAY, chat(SampleIds.EDGE_YESTERDAY).summary!!.lastActivityAt)
        assertEquals(SampleNodes.NOW - 4 * SampleNodes.DAY, chat(SampleIds.EDGE_FOUR_DAYS).summary!!.lastActivityAt)
        assertEquals(SampleNodes.NOW - 40 * SampleNodes.DAY, chat(SampleIds.EDGE_FORTY_DAYS).summary!!.lastActivityAt)

        val image = chat(SampleIds.EDGE_IMAGE).messages.single { it.role == MessageRole.USER }.attachments.single()
        assertEquals("image/png", image.mimeType)
        assertNotNull(image.sha256)
    }

    @Test
    fun `every SampleIds constant names a chat of edgeCases, and every chat has a constant`() {
        val constants = SampleIds::class.java.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && it.type == String::class.java }
            .map { it.get(null) as String }
        assertEquals("no two constants share an id", constants.size, constants.toSet().size)
        val chats = SampleNodes.edgeCases().state.value.chats.map { it.id }.toSet()
        assertEquals(chats, constants.toSet())
        assertEquals(SampleIds.WORKING, "chat-working")
    }

    @Test
    fun `the catalog still starts with the two models it had, and efforts are as written above`() {
        val catalog = SampleNodes.catalog
        assertEquals(listOf("codex-standard", "claude-standard"), catalog.take(2).map { it.id })
        assertEquals(listOf("Codex standard", "Claude standard"), catalog.take(2).map { it.displayName })
        fun efforts(id: String) = catalog.single { it.id == id }.efforts.map { it.value }
        fun engine(id: String) = catalog.single { it.id == id }.engine
        assertEquals(listOf("low", "medium", "high", "xhigh"), efforts("codex-standard"))
        assertEquals(emptyList<String>(), efforts("claude-standard"))
        assertEquals(listOf("low", "medium"), efforts("codex-fast"))
        assertEquals(Engine.CODEX, engine("codex-fast"))
        assertEquals("Codex fast", catalog.single { it.id == "codex-fast" }.displayName)
        assertEquals(listOf("low", "medium", "high", "xhigh"), efforts("claude-deep"))
        assertEquals(Engine.CLAUDE, engine("claude-deep"))
        assertEquals("Claude deep", catalog.single { it.id == "claude-deep" }.displayName)
        assertEquals(4, catalog.size)
        // The engines offer the new models too.
        val engines = SampleNodes.busy().state.value.engines.associateBy { it.kind }
        assertEquals(listOf("codex-standard", "codex-fast"), engines.getValue(Engine.CODEX).models.map { it.id })
        assertEquals(listOf("claude-standard", "claude-deep"), engines.getValue(Engine.CLAUDE).models.map { it.id })
    }

    @Test
    fun `signedOut and runtimeError hold exactly the engine states written above`() {
        val signedOut = SampleNodes.signedOut().state.value.engines.associateBy { it.kind }
        assertEquals(setOf(Engine.CODEX, Engine.CLAUDE), signedOut.keys)
        assertEquals(SignIn.SignedOut, signedOut.getValue(Engine.CODEX).signIn)
        assertEquals(RuntimeStage.READY, signedOut.getValue(Engine.CLAUDE).runtime.stage)
        assertEquals(SignIn.SignedOut, signedOut.getValue(Engine.CLAUDE).signIn)
        assertTrue(signedOut.values.none { it.ready })

        val runtimeError = SampleNodes.runtimeError().state.value.engines.associateBy { it.kind }
        assertEquals(setOf(Engine.CODEX, Engine.CLAUDE), runtimeError.keys)
        val codex = runtimeError.getValue(Engine.CODEX).runtime
        assertEquals(RuntimeStage.ERROR, codex.stage)
        assertTrue(codex.message, "checksum" in codex.message)
        assertTrue(runtimeError.getValue(Engine.CLAUDE).ready)
        for (node in listOf(SampleNodes.signedOut(), SampleNodes.runtimeError())) {
            assertTrue(node.state.value.consent.accepted)
        }
    }

    private suspend fun ScriptedNode.chats(): List<ChatState> = state.value.chats.map { c(it.id) }

    private val knownRoles = setOf(
        MessageRole.USER, MessageRole.ASSISTANT, MessageRole.SYSTEM, MessageRole.TOOL,
        MessageRole.NOTE, MessageRole.REMOTE_ACTIVITY, MessageRole.SUBAGENT,
    )
    private val knownStates = setOf(
        MessageState.COMPLETE, MessageState.STREAMING, MessageState.INTERRUPTED, MessageState.ERROR,
        MessageState.FAILED, MessageState.EXPIRED, MessageState.EXPIRED_AFTER_TAPS,
    )
}
