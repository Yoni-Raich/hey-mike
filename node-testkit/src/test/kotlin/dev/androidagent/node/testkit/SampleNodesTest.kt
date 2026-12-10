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

import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CheckStop
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.ContractJson
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.RunStage
import dev.androidagent.node.SignIn
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.Submit
import dev.androidagent.node.UpdatePhase
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleNodesTest {
    private val hebrew = Regex("[\\u0590-\\u05FF]")
    private val latin = Regex("[A-Za-z]")

    private suspend fun ScriptedNode.chats(): List<ChatState> = state.value.chats.map { c(it.id) }

    private fun samples(): List<ScriptedNode> =
        listOf(SampleNodes.empty(), SampleNodes.firstRun(), SampleNodes.starting(), SampleNodes.failed(), SampleNodes.busy())

    @Test
    fun everySampleHasNoViolations() {
        for (node in samples()) node.assertConsistent()
    }

    @Test
    fun busyHoldsEveryStatus() {
        val statuses = SampleNodes.busy().state.value.chats.map { it.status }.toSet()
        assertEquals(ChatStatus.entries.toSet() - ChatStatus.UNKNOWN, statuses)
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
        assertTrue(chats.any { hebrew.containsMatchIn(it.title) && latin.containsMatchIn(it.title) })
        assertTrue(
            node.chats().flatMap { it.messages }.any {
                it.role == MessageRole.ASSISTANT && hebrew.containsMatchIn(it.text) && "```" in it.text && Regex("[a-z]+/[A-Za-z]+\\.kt").containsMatchIn(it.text)
            },
        )
    }

    @Test
    fun busyHasEveryChatStateTheDesignDraws() = runTest {
        val chats = SampleNodes.busy().chats()
        fun has(what: String, test: (ChatState) -> Boolean) = assertTrue(what, chats.any(test))
        has("a starting run") { it.run.stage == RunStage.STARTING && it.summary!!.status == ChatStatus.STARTING }
        has("a stopping run") { it.run.stage == RunStage.STOPPING && it.summary!!.status == ChatStatus.STOPPING }
        has("an unconfirmed stop") { it.run.stopConfirmed == false && it.summary!!.status == ChatStatus.STOP_UNCONFIRMED }
        has("a held queue of two") { it.queueHeld && it.queued.size == 2 }
        has("a missing folder") { it.summary!!.folder?.missing == true && it.composer.blocked == ComposerBlock.FOLDER_MISSING }
        has("an engine that is not ready") { it.composer.blocked == ComposerBlock.NO_ENGINE_READY }
        has("a pending pick during a run") { it.selection.pending != null && it.run.active }
        has("plan mode") { it.planMode }
        has("full permission") { it.permission == PermissionLevel.FULL }
        has("two helpers") { chat ->
            chat.helpers.size == 2 && chat.helpers.map { it.status }.toSet() == setOf(HelperStatus.RUNNING, HelperStatus.WAITING_FOR_USER)
        }
        has("a helper chat") { it.summary!!.parentChatId != null }
        has("tokens near the context window") { chat -> chat.usage?.let { it.context!! > it.contextWindow!! * 9 / 10 } == true }
        has("skills and /compact") { chat -> chat.skills.isNotEmpty() && chat.commands.any { it.name == "compact" } }
        has("a steered message") { chat -> chat.messages.any { it.steered } }
        has("an expired panel") { chat -> chat.messages.any { it.state == MessageState.EXPIRED } }
        has("a chat being read") { it.loading }
        val kinds = chats.mapNotNull { it.run.approval }.map { it.kind }.toSet()
        assertEquals(ApprovalKind.entries.toSet() - ApprovalKind.UNKNOWN, kinds)
        val approvals = chats.mapNotNull { it.run.approval }
        assertTrue(approvals.any { it.command != null && it.workingFolder != null })
        assertTrue(approvals.any { it.files.isNotEmpty() })
        assertTrue(approvals.any { it.reason != null })
    }

    @Test
    fun busyHasTheNodeWideStates() {
        val state = SampleNodes.busy().state.value
        assertEquals(UpdatePhase.AVAILABLE, state.update.phase)
        assertTrue(state.engines.any { it.signIn is SignIn.Failed })
        assertTrue(state.engines.any { engine -> engine.usage.isNotEmpty() && engine.usage.all { it.resetsAt != null } })
        assertEquals(2, state.codexAccounts.accounts.size)
        assertTrue(state.codexAccounts.resetCredits.values.any { it.credits.isNotEmpty() })
        assertEquals(NodePhase.STARTING, SampleNodes.starting().state.value.phase)
        val failed = SampleNodes.failed().state.value
        assertEquals(NodePhase.FAILED, failed.phase)
        assertNotNull(failed.problem)
    }

    @Test
    fun everySampleSurvivesARoundTrip() = runTest {
        for (node in samples()) {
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
        val violations = node.watchViolations()
        val stuck = node.chats().filter { it.summary!!.needsYou && !it.summary!!.fromHelper }
        assertTrue(stuck.isNotEmpty())
        for (chat in stuck) {
            val id = chat.chatId
            val way: Intent = when (chat.summary!!.status) {
                ChatStatus.NEEDS_APPROVAL -> AnswerApproval("way-$id", id, chat.run.approval!!.id, ApprovalChoice.ALLOW)
                ChatStatus.NEEDS_ANSWER -> AnswerQuestion("way-$id", id, chat.run.question!!.id, chat.run.question!!.options.firstOrNull())
                ChatStatus.NEEDS_PANEL -> AnswerPanel("way-$id", id, chat.run.panel!!.id, chat.run.panel!!.buttons.first().id)
                ChatStatus.LIMIT_REACHED -> DismissLimit("way-$id", id)
                ChatStatus.STOP_UNCONFIRMED -> CheckStop("way-$id", id)
                ChatStatus.QUEUE_HELD -> ResumeQueue("way-$id", id)
                ChatStatus.FAILED -> MarkSeen("way-$id", id)
                ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.STOPPING, ChatStatus.WAITING_FOR_RESET,
                ChatStatus.DONE, ChatStatus.STOPPED, ChatStatus.IDLE, ChatStatus.UNKNOWN,
                -> error("No way out is known for $id (${chat.summary!!.status})")
            }
            assertTrue(id, node.perform(way) is IntentResult.Accepted)
            assertFalse(id, node.c(id).summary!!.needsYou)
        }
        assertEquals(emptyList<String>(), violations)
    }

    @Test
    fun firstRunHasNoConsentAndNoEngineReady() {
        val state = SampleNodes.firstRun().state.value
        assertFalse(state.consent.accepted)
        assertTrue(state.engines.isNotEmpty())
        assertTrue(state.engines.none { it.ready })
        assertTrue(state.chats.isEmpty())
    }

    @Test
    fun liveAnswersATurnByItself() = runTest {
        val node = SampleNodes.live(this)
        val violations = node.watchViolations()
        assertTrue(node.perform(Submit("i1", "chat-idle", "What should I read next?")) is IntentResult.Accepted)
        assertEquals(ChatStatus.STARTING, node.c("chat-idle").summary!!.status)
        advanceUntilIdle()
        val chat = node.c("chat-idle")
        assertEquals(ChatStatus.DONE, chat.summary!!.status)
        assertEquals(MessageRole.ASSISTANT, chat.messages.last().role)
        assertEquals(MessageState.COMPLETE, chat.messages.last().state)
        assertTrue(chat.messages.any { it.role == MessageRole.TOOL })
        assertEquals(emptyList<String>(), violations)
    }
}
