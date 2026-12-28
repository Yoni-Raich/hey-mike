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

import dev.androidagent.node.AcknowledgeRequest
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Compact
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.SaveLimitPlan
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.SetDefaultPermission
import dev.androidagent.node.SetPermission
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.UiRequest
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtherIntentsTest {
    @Test
    fun deleteChatOfALiveRunIsBusy() = runTest {
        val node = SampleNodes.busy()
        assertEquals(RefusalCode.BUSY, node.perform(DeleteChat("i1", "chat-working")).code())
        assertFalse(node.c("chat-working").gone)
        assertEquals(RefusalCode.BUSY, node.perform(DeleteChat("i2", "chat-stop-unconfirmed")).code())
        assertTrue(node.perform(DeleteChat("i3", "chat-idle")) is IntentResult.Accepted)
        assertTrue(node.c("chat-idle").gone)
    }

    @Test
    fun aModelPickDuringARunWaitsForTheRunsEnd() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime })
        val violations = node.watchViolations()
        val play = launch { node.play("c", ScriptedRun.build { thinking(1_000); reply("Done") }) }
        advanceTimeBy(10)
        node.perform(PickModel("i1", "c", Engine.CLAUDE, "claude-large"))
        node.perform(PickEffort("i2", "c", "high"))
        val during = node.c("c").selection
        assertEquals(Engine.CODEX, during.engine)
        assertNull(during.model)
        assertEquals(Engine.CLAUDE, during.pending!!.engine)
        assertEquals("claude-large", during.pending!!.model)
        assertEquals("high", during.pending!!.effort)
        play.join()
        val after = node.c("c")
        assertEquals(Engine.CLAUDE, after.selection.engine)
        assertEquals("claude-large", after.selection.model)
        assertEquals("high", after.selection.effort)
        assertNull(after.selection.pending)
        assertEquals(Engine.CLAUDE, after.summary!!.engine)
        assertEquals(emptyList<String>(), violations)
    }

    @Test
    fun compactSetsTheMarkUntilItSettles() = runTest {
        val node = ScriptedNode(clock = { 500L })
        node.setChat("c") { it }
        assertTrue(node.perform(Compact("i1", "c")) is IntentResult.Accepted)
        val compacting = node.c("c")
        assertEquals(500L, compacting.compactingSince)
        assertEquals(ComposerBlock.COMPACTING, compacting.composer.blocked)
        assertEquals(RefusalCode.NOT_READY, node.perform(Submit("i2", "c", "hi")).code())
        node.assertConsistent()
        node.settle("c")
        val done = node.c("c")
        assertNull(done.compactingSince)
        assertNull(done.composer.blocked)
        assertTrue(done.composer.canSubmit)
    }

    @Test
    fun compactWithAScopeSettlesAfterTheSettleTime() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, scope = this, settleMillis = 200)
        node.setChat("c") { it }
        node.perform(Compact("i1", "c"))
        advanceTimeBy(199)
        assertNotNull(node.c("c").compactingSince)
        advanceTimeBy(2)
        assertNull(node.c("c").compactingSince)
    }

    @Test
    fun compactDuringALiveRunIsBusy() = runTest {
        val node = ScriptedNode()
        node.setLive("c")
        assertEquals(RefusalCode.BUSY, node.perform(Compact("i1", "c")).code())
        assertNull(node.c("c").compactingSince)
    }

    @Test
    fun setChatFolderFixesAMissingFolder() = runTest {
        val node = SampleNodes.busy()
        val chat = node.c("chat-folder-missing")
        assertFalse(chat.composer.canChangeFolder)
        assertTrue(node.perform(SetChatFolder("i1", "chat-folder-missing", SampleChats.garden.path)) is IntentResult.Accepted)
        val fixed = node.c("chat-folder-missing")
        assertEquals(ChatFolder(SampleChats.garden.path, SampleChats.garden.name), fixed.summary!!.folder)
        assertNull(fixed.composer.blocked)
        assertTrue(fixed.composer.canSubmit)
        assertEquals(RefusalCode.CONFLICT, node.perform(SetChatFolder("i2", "chat-folder-missing", null)).code())
        node.assertConsistent()
    }

    @Test
    fun createChatTakesTheDefaultPermission() = runTest {
        val node = ScriptedNode()
        node.perform(SetDefaultPermission("i1", PermissionLevel.FULL))
        val chatId = (node.perform(CreateChat("i2")) as IntentResult.Accepted).value!!
        assertEquals(PermissionLevel.FULL, node.c(chatId).permission)
    }

    @Test
    fun theLimitIntentsNeedALimitStop() = runTest {
        val node = SampleNodes.busy()
        val ways = listOf(
            ContinueAtReset("i1", "chat-idle"), CancelLimitWait("i2", "chat-idle"), DismissLimit("i3", "chat-idle"),
            ContinueAfterLimit("i4", "chat-idle"), SwitchAfterLimit("i5", "chat-idle", SwitchTarget(Engine.CLAUDE)),
        )
        val before = node.c("chat-idle")
        for (way in ways) assertEquals(way.toString(), RefusalCode.CONFLICT, node.perform(way).code())
        assertEquals(before, node.c("chat-idle"))
    }

    @Test
    fun aTargetThatIsNotAnOptionIsInvalid() = runTest {
        val node = SampleNodes.busy()
        val stranger = SwitchTarget(Engine.ANTIGRAVITY)
        assertEquals(RefusalCode.INVALID, node.perform(SwitchAfterLimit("i1", "chat-limit", stranger)).code())
        assertEquals(RefusalCode.INVALID, node.perform(SaveLimitPlan("i2", "chat-limit", LimitPlanView(switchTo = listOf(stranger)))).code())
        assertEquals(ChatStatus.LIMIT_REACHED, node.c("chat-limit").summary!!.status)
        val option = SwitchTarget(Engine.CODEX, SampleNodes.WORK_ACCOUNT_ID)
        assertTrue(node.perform(SaveLimitPlan("i3", "chat-limit", LimitPlanView(switchTo = listOf(option)))) is IntentResult.Accepted)
        assertTrue(node.perform(SwitchAfterLimit("i4", "chat-limit", option)) is IntentResult.Accepted)
    }

    @Test
    fun seedDraftSetsTheDraftAndRaisesItsVersion() = runTest {
        val node = ScriptedNode()
        node.setChat("c") { it }
        val version = node.c("c").draft.version
        node.request(UiRequest.SeedDraft("r1", "c", "Try this"))
        val draft = node.c("c").draft
        assertEquals("Try this", draft.text)
        assertEquals(version + 1, draft.version)
    }

    @Test
    fun anIntentHoldingAnUnknownValueIsInvalid() = runTest {
        val node = SampleNodes.busy()
        val unknown = listOf(
            Submit("i1", "chat-idle", "hi", delivery = Delivery.UNKNOWN),
            CreateChat("i2", engine = Engine.UNKNOWN),
            SetPermission("i3", "chat-idle", PermissionLevel.UNKNOWN),
            AnswerApproval("i4", "chat-approval", "approval-sample", ApprovalChoice.UNKNOWN),
            SwitchAfterLimit("i5", "chat-limit", SwitchTarget(Engine.UNKNOWN)),
        )
        val state = node.state.value
        for (intent in unknown) assertEquals(intent.toString(), RefusalCode.INVALID, node.perform(intent).code())
        assertEquals(state, node.state.value)
    }

    @Test
    fun aPendingRequestReachesEveryCollectorOnce() = runTest {
        val node = ScriptedNode()
        node.request(UiRequest.OpenSettings("r1", "general"))
        node.request(UiRequest.Notice("r2", "Hello"))
        val first = mutableListOf<UiRequest>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { node.requests.toList(first) }
        node.request(UiRequest.OpenChat("r3", "c"))
        assertEquals(listOf("r1", "r2", "r3"), first.map { it.id })
        val second = node.requests.take(3).toList()
        assertEquals(listOf("r1", "r2", "r3"), second.map { it.id })
        assertEquals(listOf("r1", "r2", "r3"), node.pendingRequests.map { it.id })
    }

    @Test
    fun aRequestSentAgainReplacesThePendingOneAndIsDeliveredAgain() = runTest {
        val node = ScriptedNode()
        node.request(UiRequest.OpenSettings("r1", "general"))
        node.request(UiRequest.Notice("r2", "Hello"))
        val first = mutableListOf<UiRequest>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { node.requests.toList(first) }
        val changed = UiRequest.Notice("r2", "Hello again")
        node.request(changed)
        assertEquals(listOf("r1", "r2", "r2"), first.map { it.id })
        assertEquals(changed, first.last())
        // It keeps its place among the pending, and a new collector gets only the new content.
        assertEquals(listOf(UiRequest.OpenSettings("r1", "general"), changed), node.pendingRequests)
        assertEquals(listOf(UiRequest.OpenSettings("r1", "general"), changed), node.requests.take(2).toList())
    }

    @Test
    fun acknowledgeRequestRemovesAPendingRequest() = runTest {
        val node = ScriptedNode()
        node.request(UiRequest.OpenSettings("r1", "general"))
        node.request(UiRequest.OpenChat("r2", "c"))
        assertTrue(node.perform(AcknowledgeRequest("i1", "r1")) is IntentResult.Accepted)
        assertEquals(listOf("r2"), node.pendingRequests.map { it.id })
        assertTrue(node.perform(AcknowledgeRequest("i2", "unknown")) is IntentResult.Accepted)
        assertEquals(listOf("r2"), node.pendingRequests.map { it.id })
        assertEquals(listOf("r2"), node.requests.take(1).toList().map { it.id })
    }
}
