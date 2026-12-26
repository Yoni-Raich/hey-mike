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
import dev.androidagent.node.AcknowledgeRequest
import dev.androidagent.node.AddCodexAccount
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.CancelSignIn
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.CheckStop
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.Compact
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.ComposerState
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.ContinueInNewChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.EditAndRun
import dev.androidagent.node.EditQueued
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.ForceStop
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MovePin
import dev.androidagent.node.NodeState
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.PinChat
import dev.androidagent.node.PostStatusNote
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RefreshModels
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.RenameChat
import dev.androidagent.node.RenameNode
import dev.androidagent.node.RestoreMemoryBackup
import dev.androidagent.node.RepeatHelper
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.RunMemoryReviewNow
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SaveLimitPlan
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.SetDefaultEngine
import dev.androidagent.node.SetDefaultPermission
import dev.androidagent.node.SetEngineDefault
import dev.androidagent.node.SetLongContext
import dev.androidagent.node.SetMemoryAutoLearn
import dev.androidagent.node.SetMemoryEnabled
import dev.androidagent.node.SetMemoryNightlyHour
import dev.androidagent.node.SetPermission
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.SignIn
import dev.androidagent.node.SignOut
import dev.androidagent.node.StageChatFile
import dev.androidagent.node.StageFiles
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.SwitchCodexAccount
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.UnstageFile
import dev.androidagent.node.WithdrawConsent
import dev.androidagent.node.WriteMemoryProfile
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.reflect.KClass

class NodeInvariantsTest {
    private val file = FileRef(chatId = "chat-idle", root = FileRoot.CHAT, path = "notes/list.txt", name = "list.txt", sizeBytes = 10)

    /** One intent of every kind, each aimed at a chat of [SampleNodes.busy] where it applies. */
    private val everyKind: List<Intent> = listOf(
        CreateChat("i", folder = SampleChats.garden.path), CloseBlankChat("i", "chat-idle"),
        SetChatFolder("i", "chat-folder-missing", SampleChats.recipes.path), RenameChat("i", "chat-idle", "Books"),
        DeleteChat("i", "chat-idle"), PinChat("i", "chat-idle", true), MovePin("i", "chat-working", null),
        MarkSeen("i", "chat-failed"), MarkUnread("i", "chat-idle"), SaveDraft("i", "chat-idle", "draft"),
        Submit("i", "chat-idle", "hello"), EditAndRun("i", "chat-idle", userMessage("chat-idle"), "hello again"),
        ContinueInNewChat("i", "chat-idle", userMessage("chat-idle")), StageFiles("i", "chat-idle", listOf("C:/nowhere/plan.txt")),
        StageChatFile("i", "chat-idle", file), UnstageFile("i", "chat-idle", file), SetPlanMode("i", "chat-idle", true),
        Compact("i", "chat-idle"), PostStatusNote("i", "chat-idle"), StopChat("i", "chat-working"),
        CheckStop("i", "chat-stop-unconfirmed"), ForceStop("i", "chat-stop-unconfirmed"), StopAll("i"),
        RepeatHelper("i", "chat-helpers", "helper-a"),
        CancelQueued("i", "chat-queue-held", "chat-queue-held-q1"), EditQueued("i", "chat-queue-held", "chat-queue-held-q2", "Shorter"),
        SendQueuedNow("i", "chat-working", "chat-working-q1"), ResumeQueue("i", "chat-queue-held"),
        AnswerApproval("i", "chat-approval", "approval-sample", ApprovalChoice.ALLOW_FOR_CHAT),
        AnswerQuestion("i", "chat-question", "question-sample", "מאי"), AnswerPanel("i", "chat-panel", "panel-sample", "dark"),
        PickModel("i", "chat-working", Engine.CLAUDE, "claude-standard"), PickEffort("i", "chat-idle", "high"),
        SetPermission("i", "chat-idle", PermissionLevel.FULL),
        SaveLimitPlan("i", "chat-limit", LimitPlanView(continueAtReset = true, switchTo = listOf(SwitchTarget(Engine.CLAUDE)))),
        ContinueAtReset("i", "chat-limit"), CancelLimitWait("i", "chat-waiting-reset"), ContinueAfterLimit("i", "chat-limit"),
        SwitchAfterLimit("i", "chat-limit", SwitchTarget(Engine.CLAUDE)), DismissLimit("i", "chat-waiting-reset"),
        SetDefaultEngine("i", Engine.CLAUDE), SetEngineDefault("i", Engine.CODEX, "codex-standard", "high"), SetLongContext("i", true),
        SetDefaultPermission("i", PermissionLevel.FULL), RenameNode("i", "Studio"), PrepareEngine("i", Engine.ANTIGRAVITY),
        StartSignIn("i", Engine.ANTIGRAVITY), CompleteSignIn("i", Engine.ANTIGRAVITY, "code"), CancelSignIn("i", Engine.CLAUDE),
        SignOut("i", Engine.CLAUDE), AddCodexAccount("i"), SwitchCodexAccount("i", SampleNodes.WORK_ACCOUNT_ID),
        RemoveCodexAccount("i", SampleNodes.WORK_ACCOUNT_ID), RefreshAccount("i", Engine.CODEX), RefreshUsage("i", Engine.CODEX),
        RefreshModels("i"), SetMemoryEnabled("i", true), SetMemoryAutoLearn("i", true), SetMemoryNightlyHour("i", 3),
        WriteMemoryProfile("i", "Likes short answers."), ClearMemory("i"), RestoreMemoryBackup("i", "backup-1"),
        RunMemoryReviewNow("i"), AcceptConsent("i", 2), WithdrawConsent("i"), CheckForUpdate("i"), DownloadUpdate("i"),
        InstallUpdate("i"), AcknowledgeRequest("i", "request-1"),
    )

    private fun userMessage(chatId: String): String =
        SampleNodes.busy().current(chatId).messages.first { it.role == MessageRole.USER }.id

    private fun leaves(type: KClass<*>): Set<KClass<*>> =
        if (type.isSealed) type.sealedSubclasses.flatMap { leaves(it) }.toSet() else setOf(type)

    @Test
    fun theListCoversEveryIntentKind() {
        assertEquals(leaves(Intent::class), everyKind.map { it::class }.toSet())
    }

    @Test
    fun everyDefaultHandledIntentKeepsBusyConsistent() = runTest {
        for (intent in everyKind) {
            val node = SampleNodes.busy()
            val violations = node.watchViolations()
            // Only an ended helper is asked for again.
            if (intent is RepeatHelper) node.setChat(intent.chatId) { chat ->
                chat.copy(helpers = chat.helpers.map {
                    if (it.id == intent.helperId) it.copy(status = dev.androidagent.node.HelperStatus.COMPLETED, active = false, repeatable = true) else it
                })
            }
            assertTrue(intent.toString(), node.perform(intent) is IntentResult.Accepted)
            for (chat in node.state.value.chats) node.settle(chat.id)
            assertEquals(intent.toString(), emptyList<String>(), violations)
            assertEquals(intent.toString(), emptyList<String>(), node.violations())
        }
    }

    @Test
    fun aStopOfEveryLiveSampleChatKeepsItConsistent() = runTest {
        for (confirms in listOf(true, false)) {
            val node = SampleNodes.busy()
            node.stopConfirms = confirms
            val violations = node.watchViolations()
            for (chat in node.state.value.chats) {
                node.perform(StopChat("stop-${chat.id}", chat.id))
                node.settle(chat.id)
            }
            assertEquals(emptyList<String>(), violations)
        }
    }

    // ---- The function itself finds what is wrong ----

    private fun summary(id: String, status: ChatStatus = ChatStatus.IDLE) =
        ChatSummary(id = id, title = id, homeNodeId = "n", engine = Engine.CODEX, createdAt = 0, lastActivityAt = 0, status = status)

    private fun violationsOf(chat: ChatState, node: (NodeState) -> NodeState = { it }): List<String> =
        nodeViolations(node(NodeState(chats = listOf(chat.summary!!), queue = chat.queued,
            helpers = chat.helpers.map { it.copy(parentChatId = chat.chatId) })), listOf(chat))

    private fun assertFinds(what: String, found: List<String>) {
        assertTrue("expected a violation about $what, found $found", found.any { what in it })
    }

    @Test
    fun aGoodChatHasNoViolations() {
        assertEquals(emptyList<String>(), violationsOf(ChatState(chatId = "c", summary = summary("c"))))
    }

    @Test
    fun aSectionThatDisagreesWithTheStatusIsFound() {
        val chat = ChatState(chatId = "c", summary = summary("c", ChatStatus.NEEDS_ANSWER).copy(needsYou = false))
        assertFinds("needsYou", violationsOf(chat))
    }

    @Test
    fun aWorkingChatWithoutALiveRunIsFound() {
        val chat = ChatState(chatId = "c", summary = summary("c", ChatStatus.WORKING).copy(inProgress = true))
        assertFinds("without a live run", violationsOf(chat))
    }

    @Test
    fun aStartingRunThatOffersSteerIsFound() {
        val run = RunView(stage = RunStage.STARTING, startedAt = 0)
        val composer = ComposerState(canStop = true, delivery = Delivery.STEER, choices = setOf(Delivery.STEER, Delivery.QUEUE))
        val chat = ChatState(chatId = "c", summary = summary("c", ChatStatus.STARTING).copy(inProgress = true, statusSince = 0), run = run, composer = composer)
        assertFinds("for a starting run", violationsOf(chat))
    }

    @Test
    fun anUnknownValueIsFound() {
        val chat = ChatState(chatId = "c", summary = summary("c"), run = RunView(stage = RunStage.UNKNOWN))
        assertFinds(".run.stage", violationsOf(chat))
        val signIn = violationsOf(ChatState(chatId = "c", summary = summary("c"))) {
            it.copy(engines = listOf(EngineState(kind = Engine.CODEX, signIn = SignIn.Unrecognized)))
        }
        assertFinds(".engines[0].signIn", signIn)
        val key = violationsOf(ChatState(chatId = "c", summary = summary("c"))) {
            it.copy(settings = it.settings.copy(engineDefaults = mapOf(Engine.UNKNOWN to dev.androidagent.node.EngineDefault())))
        }
        assertFinds("a key", key)
    }

    @Test
    fun aListThatMissesAChatIsFound() {
        val chat = ChatState(chatId = "c", summary = summary("c"))
        assertFinds("does not list", nodeViolations(NodeState(), listOf(chat)))
    }

    @Test
    fun twoMessagesWithOneIdAreFound() {
        val message = ChatMessageView(id = "m", role = "user", text = "hi", createdAt = 0)
        assertFinds("two messages", violationsOf(ChatState(chatId = "c", summary = summary("c"), messages = listOf(message, message))))
    }

    @Test
    fun aHeldQueueWithoutItsStatusIsFound() {
        val item = dev.androidagent.node.QueuedItem("q", "c", "later", held = true)
        val chat = ChatState(
            chatId = "c", summary = summary("c", ChatStatus.DONE).copy(queuedCount = 1), queued = listOf(item),
            queueHeld = true, queueHoldReason = dev.androidagent.node.QueueHoldReason.STOPPED,
        )
        assertFinds("held queue", violationsOf(chat))
    }

    @Test
    fun anItemWhoseHeldDiffersFromItsChatIsFound() {
        val item = dev.androidagent.node.QueuedItem("q", "c", "later", held = true)
        assertFinds("its item q has held true", violationsOf(ChatState(chatId = "c", summary = summary("c").copy(queuedCount = 1), queued = listOf(item))))
    }

    @Test
    fun theBlocksOfAFolderAndACompactAreChecked() {
        val missing = summary("c").copy(folder = dev.androidagent.node.ChatFolder("/x", "x", missing = true))
        assertFinds("is not blocked", violationsOf(ChatState(chatId = "c", summary = missing)))
        // A missing folder may show another block, such as LOADING.
        val loading = ComposerState(blocked = ComposerBlock.LOADING, canSubmit = false)
        assertEquals(emptyList<String>(), violationsOf(ChatState(chatId = "c", summary = missing, composer = loading)))
        val folderBlock = ComposerState(blocked = ComposerBlock.FOLDER_MISSING, canSubmit = false)
        assertFinds("folder is not missing", violationsOf(ChatState(chatId = "c", summary = summary("c"), composer = folderBlock)))
        val compactBlock = ComposerState(blocked = ComposerBlock.COMPACTING, canSubmit = false)
        assertFinds("no compact under way", violationsOf(ChatState(chatId = "c", summary = summary("c"), composer = compactBlock)))
        assertFinds("compacting but its composer", violationsOf(ChatState(chatId = "c", summary = summary("c"), compactingSince = 5)))
    }

    @Test
    fun aForcedDeliveryMustMatchTheRun() {
        val running = RunView(stage = RunStage.THINKING, startedAt = 0)
        val working = summary("c", ChatStatus.WORKING).copy(inProgress = true, statusSince = 0)
        val starting = ComposerState(canStop = true, delivery = Delivery.QUEUE, choices = setOf(Delivery.QUEUE), forced = DeliveryForce.RUN_STARTING)
        assertFinds("says the run is starting", violationsOf(ChatState(chatId = "c", summary = working, run = running, composer = starting)))
        val two = starting.copy(forced = DeliveryForce.ENGINE_CANNOT_STEER, choices = setOf(Delivery.QUEUE, Delivery.SEND))
        assertFinds("with 2 choices", violationsOf(ChatState(chatId = "c", summary = working, run = running, composer = two)))
        // A live run with one choice need not say why any more.
        val quiet = starting.copy(forced = null)
        assertEquals(emptyList<String>(), violationsOf(ChatState(chatId = "c", summary = working, run = running, composer = quiet)))
    }

    @Test
    fun stopUnconfirmedNeedsAStopThatWasNotConfirmed() {
        val unconfirmed = summary("c", ChatStatus.STOP_UNCONFIRMED).copy(needsYou = true)
        val stopping = RunView(stage = RunStage.STOPPING, startedAt = 0)
        assertFinds("STOP_UNCONFIRMED but its run", violationsOf(ChatState(chatId = "c", summary = unconfirmed, run = stopping)))
        val ok = ChatState(chatId = "c", summary = unconfirmed, run = stopping.copy(stopConfirmed = false), composer = ComposerState().stopping())
        assertEquals(emptyList<String>(), violationsOf(ok))
    }

    @Test
    fun aLoadingChatIsNotComparedWithContentItDoesNotHaveYet() {
        val summary = summary("c").copy(helperCount = 2, queuedCount = 1)
        val loading = ChatState(chatId = "c", summary = summary, loading = true)
        assertEquals(emptyList<String>(), violationsOf(loading))
        val loaded = violationsOf(loading.copy(loading = false))
        assertFinds("counts 2 helpers", loaded)
        assertFinds("counts 1 queued items", loaded)
        // A rule about the summary alone still holds while it loads.
        assertFinds("needsYou", violationsOf(loading.copy(summary = summary.copy(status = ChatStatus.NEEDS_ANSWER))))
    }

    @Test
    fun theHelpersOfAChatAreChecked() {
        val helper = dev.androidagent.node.HelperView(id = "h", chatId = null, title = "h", task = "t", status = dev.androidagent.node.HelperStatus.RUNNING)
        val needs = summary("c", ChatStatus.NEEDS_ANSWER).copy(needsYou = true, fromHelper = true, helperCount = 1)
        assertFinds("no helper waits", violationsOf(ChatState(chatId = "c", summary = needs, helpers = listOf(helper))))
        val waiting = helper.copy(status = dev.androidagent.node.HelperStatus.WAITING_FOR_USER)
        assertEquals(emptyList<String>(), violationsOf(ChatState(chatId = "c", summary = needs, helpers = listOf(waiting))))
        assertFinds("counts 2 helpers", violationsOf(ChatState(chatId = "c", summary = needs.copy(helperCount = 2), helpers = listOf(waiting))))
        val alone = NodeState(chats = listOf(needs))
        assertFinds("NodeState.helpers", nodeViolations(alone, listOf(ChatState(chatId = "c", summary = needs, helpers = listOf(waiting)))))
        assertFinds("reads repeatable", violationsOf(ChatState(chatId = "c", summary = needs, helpers = listOf(waiting.copy(active = true, repeatable = true)))))
        // The chat's own approval still shows before a helper's question.
        val approval = dev.androidagent.node.ApprovalCard(id = "a", title = "a", summary = "a", choices = setOf(ApprovalChoice.ALLOW))
        val own = ChatState(chatId = "c", summary = needs, helpers = listOf(waiting), run = RunView(approval = approval))
        assertFinds("approval waiting", violationsOf(own))
    }
}
