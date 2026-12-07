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

import dev.androidagent.core.RunOutcome
import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.ContractJson
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MessageRole
import dev.androidagent.node.NodeState
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.StopChat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleNodesTest {
    private val hebrew = Regex("[\\u0590-\\u05FF]")

    private suspend fun ScriptedNode.chats(): List<ChatState> = state.value.chats.map { chat(it.id).first() }

    @Test
    fun busyHoldsOneChatOfEveryStatus() {
        assertEquals(ChatStatus.entries.toSet(), SampleNodes.busy().state.value.chats.map { it.status }.toSet())
    }

    @Test
    fun busyHasFoldersAPinAndHebrew() = runTest {
        val node = SampleNodes.busy()
        val chats = node.state.value.chats
        assertTrue(chats.count { it.folder != null } >= 2)
        assertTrue(chats.any { it.pinned })
        val hebrewChats = node.chats().filter { chat ->
            hebrew.containsMatchIn(chat.summary!!.title) && chat.messages.isNotEmpty() && chat.messages.all { hebrew.containsMatchIn(it.text) }
        }
        assertTrue(hebrewChats.size >= 2)
        assertTrue(
            node.chats().flatMap { it.messages }.any {
                it.role == MessageRole.ASSISTANT && hebrew.containsMatchIn(it.text) && "```" in it.text && Regex("[a-z]+/[A-Za-z]+\\.kt").containsMatchIn(it.text)
            },
        )
    }

    @Test
    fun everyBusyChatAgreesWithItsSummary() = runTest {
        val node = SampleNodes.busy()
        val state = node.state.value
        for (chat in node.chats()) {
            val summary = chat.summary!!
            val what = "${summary.id} (${summary.status})"
            assertEquals(what, state.chats.single { it.id == chat.chatId }, summary)
            assertEquals(what, chat.queued.size, summary.queuedCount)
            assertTrue(what, state.queue.containsAll(chat.queued))
            when (summary.status) {
                ChatStatus.NEEDS_APPROVAL -> assertNotNull(what, chat.run.approval)
                ChatStatus.NEEDS_ANSWER -> assertNotNull(what, chat.run.question)
                ChatStatus.NEEDS_PANEL -> assertNotNull(what, chat.run.panel)
                ChatStatus.LIMIT_REACHED, ChatStatus.WAITING_FOR_RESET -> {
                    assertNotNull(what, chat.limit)
                    assertNotNull(what, summary.resumesAt)
                }
                ChatStatus.QUEUE_HELD -> {
                    assertTrue(what, chat.queueHeld)
                    assertTrue(what, chat.queued.isNotEmpty() && chat.queued.all { it.held })
                }
                ChatStatus.FAILED -> assertNotNull(what, chat.run.failure)
                ChatStatus.STOP_UNCONFIRMED -> assertEquals(what, false, chat.run.stopConfirmed)
                ChatStatus.DONE -> assertEquals(what, RunOutcome.COMPLETED, chat.run.outcome)
                ChatStatus.STOPPED -> assertEquals(what, RunOutcome.STOPPED, chat.run.outcome)
                ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.STOPPING, ChatStatus.IDLE -> Unit
            }
            val live = summary.status in setOf(
                ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.STOPPING,
                ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL,
            )
            assertEquals(what, live, chat.run.active)
            assertEquals(what, live, chat.composer.canStop)
            if (live) assertEquals(what, summary.statusSince, chat.run.startedAt)
            if (summary.status !in setOf(ChatStatus.NEEDS_APPROVAL)) assertEquals(what, null, chat.run.approval)
            if (summary.status !in setOf(ChatStatus.NEEDS_ANSWER)) assertEquals(what, null, chat.run.question)
            if (summary.status !in setOf(ChatStatus.NEEDS_PANEL)) assertEquals(what, null, chat.run.panel)
        }
    }

    @Test
    fun everySampleSurvivesARoundTrip() = runTest {
        for (node in listOf(SampleNodes.empty(), SampleNodes.firstRun(), SampleNodes.busy())) {
            val state = node.state.value
            assertEquals(state, ContractJson.decodeFromString(NodeState.serializer(), ContractJson.encodeToString(NodeState.serializer(), state)))
            for (chat in node.chats()) {
                assertEquals(chat, ContractJson.decodeFromString(ChatState.serializer(), ContractJson.encodeToString(ChatState.serializer(), chat)))
            }
        }
    }

    @Test
    fun emptyIsReadyAndSignedInWithNoChats() {
        val state = SampleNodes.empty().state.value
        assertTrue(state.chats.isEmpty())
        assertTrue(state.consent.accepted)
        assertTrue(state.engines.isNotEmpty() && state.engines.all { it.ready })
    }

    @Test
    fun firstRunCanBeClickedThrough() = runTest {
        val node = SampleNodes.firstRun()
        node.perform(AcceptConsent("i1", textVersion = 1))
        for (engine in node.state.value.engines.map { it.kind }) {
            node.perform(PrepareEngine("prepare-$engine", engine))
            node.perform(StartSignIn("start-$engine", engine))
            node.perform(CompleteSignIn("complete-$engine", engine, "code"))
        }
        val state = node.state.value
        assertTrue(state.consent.accepted)
        assertTrue(state.engines.isNotEmpty() && state.engines.all { it.ready })
    }

    @Test
    fun everyStuckSampleHasAWayOut() = runTest {
        val node = SampleNodes.busy()
        val stuck = node.chats().filter { it.summary!!.needsYou }
        assertTrue(stuck.isNotEmpty())
        for (chat in stuck) {
            val id = chat.chatId
            val way: Intent = when (chat.summary!!.status) {
                ChatStatus.NEEDS_APPROVAL -> AnswerApproval("way-$id", id, chat.run.approval!!.requestId, ApprovalChoice.ALLOW)
                ChatStatus.NEEDS_ANSWER -> AnswerQuestion("way-$id", id, chat.run.question!!.id, chat.run.question!!.options.firstOrNull())
                ChatStatus.NEEDS_PANEL -> AnswerPanel("way-$id", id, chat.run.panel!!.id, chat.run.panel!!.buttons.first().id)
                ChatStatus.LIMIT_REACHED -> DismissLimit("way-$id", id)
                ChatStatus.STOP_UNCONFIRMED -> StopChat("way-$id", id)
                ChatStatus.QUEUE_HELD -> ResumeQueue("way-$id", id)
                ChatStatus.FAILED -> MarkSeen("way-$id", id)
                else -> error("No way out is known for $id (${chat.summary!!.status})")
            }
            assertTrue(id, node.perform(way) is IntentResult.Accepted)
            assertFalse(id, node.chat(id).first().summary!!.needsYou)
        }
    }

    @Test
    fun firstRunHasNoConsentAndNoEngineReady() {
        val state = SampleNodes.firstRun().state.value
        assertFalse(state.consent.accepted)
        assertTrue(state.engines.isNotEmpty())
        assertTrue(state.engines.none { it.ready })
        assertTrue(state.chats.isEmpty())
    }
}
