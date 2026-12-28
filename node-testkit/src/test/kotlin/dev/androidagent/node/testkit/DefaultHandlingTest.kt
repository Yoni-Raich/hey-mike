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
import dev.androidagent.node.AccountView
import dev.androidagent.node.Engine
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.RunResult
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.AcknowledgeRequest
import dev.androidagent.node.AddCodexAccount
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.CancelSignIn
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.Consent
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.ContinueInNewChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.EditAndRun
import dev.androidagent.node.EngineDefault
import dev.androidagent.node.FileRoot
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MovePin
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PostStatusNote
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RefreshModels
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.RenameNode
import dev.androidagent.node.RestoreMemoryBackup
import dev.androidagent.node.RunMemoryReviewNow
import dev.androidagent.node.SaveLimitPlan
import dev.androidagent.node.SetDefaultEngine
import dev.androidagent.node.SetDefaultPermission
import dev.androidagent.node.SetEngineDefault
import dev.androidagent.node.SetLongContext
import dev.androidagent.node.SetMemoryAutoLearn
import dev.androidagent.node.SetMemoryEnabled
import dev.androidagent.node.SetMemoryNightlyHour
import dev.androidagent.node.SignIn
import dev.androidagent.node.SignOut
import dev.androidagent.node.StageFiles
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.StopAll
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.SwitchCodexAccount
import dev.androidagent.node.WithdrawConsent
import dev.androidagent.node.WriteMemoryProfile
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Duration.Companion.seconds

class DefaultHandlingTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun stopAllStopsEveryLiveRunAndHoldsEveryQueue() = runTest(timeout = 10.seconds) {
        val node = ScriptedNode(clock = { testScheduler.currentTime })
        val violations = node.watchViolations()
        node.setChat("a") { it }
        node.setLive("b") { it.copy(queued = listOf(QueuedItem("qb", "b", "later"))) }
        node.setChat("quiet") { it.copy(queued = listOf(QueuedItem("qq", "quiet", "held too"))) }
        node.setChat("empty") { it }
        val empty = node.c("empty")
        val play = launch { node.play("a", ScriptedRun.build { thinking(1000); reply("Never") }) }
        advanceTimeBy(10)
        assertTrue(node.perform(StopAll("i1")) is IntentResult.Accepted)
        play.join()
        node.settle("b")
        val a = node.c("a")
        assertEquals(ChatStatus.STOPPED, a.summary!!.status)
        assertEquals(RunResult.STOPPED, a.run.result)
        assertTrue(a.messages.none { it.text == "Never" })
        val b = node.c("b")
        assertTrue(b.queued.single().held)
        assertEquals(ChatStatus.QUEUE_HELD, b.summary!!.status)
        // An idle chat with queued items has its queue held too (the contract's StopAll).
        val quiet = node.c("quiet")
        assertEquals(ChatStatus.QUEUE_HELD, quiet.summary!!.status)
        assertTrue(quiet.queueHeld)
        assertEquals(QueueHoldReason.STOPPED, quiet.queueHoldReason)
        assertTrue(quiet.queued.single().held)
        assertEquals(empty, node.c("empty"))
        assertEquals(emptyList<String>(), violations)
    }

    @Test
    fun closeBlankChatRemovesOnlyABlankChat() = runTest {
        val node = ScriptedNode()
        val blank = (node.perform(CreateChat("i1")) as IntentResult.Accepted).value!!
        val used = (node.perform(CreateChat("i2")) as IntentResult.Accepted).value!!
        node.perform(Submit("i3", used, "hello"))
        assertTrue(node.perform(CloseBlankChat("i4", blank)) is IntentResult.Accepted)
        assertTrue(node.perform(CloseBlankChat("i5", used)) is IntentResult.Accepted)
        assertTrue(node.c(blank).gone)
        assertFalse(node.c(used).gone)
        assertEquals(listOf(used), node.state.value.chats.map { it.id })
    }

    @Test
    fun anEditCutsTheChatAndANewChatLeavesItWhole() = runTest {
        val node = ScriptedNode()
        val chatId = (node.perform(CreateChat("i1")) as IntentResult.Accepted).value!!
        node.perform(Submit("i2", chatId, "one"))
        node.perform(Submit("i3", chatId, "two"))
        val whole = node.c(chatId)
        val second = whole.messages.last { it.role == MessageRole.USER }
        assertEquals("two", second.text)

        val newId = (node.perform(ContinueInNewChat("i4", chatId, second.id)) as IntentResult.Accepted).value!!
        assertEquals("two", node.c(newId).draft.text)
        assertEquals(listOf("one"), node.c(newId).messages.filter { it.role == MessageRole.USER }.map { it.text })
        assertEquals(whole, node.c(chatId))
        assertTrue(node.perform(CloseBlankChat("i5", newId)) is IntentResult.Accepted)
        assertFalse(node.c(newId).gone)

        assertTrue(node.perform(EditAndRun("i6", chatId, whole.messages.first { it.role == MessageRole.USER }.id, "three")) is IntentResult.Accepted)
        assertEquals(listOf("three"), node.c(chatId).messages.filter { it.role == MessageRole.USER }.map { it.text })
        assertEquals(RefusalCode.NOT_FOUND, node.perform(EditAndRun("i7", chatId, second.id, "four")).code())
        assertEquals(RefusalCode.NOT_FOUND, node.perform(ContinueInNewChat("i8", chatId, second.id)).code())
        val busy = SampleNodes.busy()
        val live = busy.state.value.chats.first { busy.c(it.id).run.live && busy.c(it.id).messages.any { m -> m.role == MessageRole.USER } }.id
        val message = busy.c(live).messages.first { it.role == MessageRole.USER }
        assertEquals(RefusalCode.BUSY, busy.perform(EditAndRun("i9", live, message.id, "x")).code())
    }

    @Test
    fun movePinReordersThePinnedChats() = runTest {
        val node = ScriptedNode()
        listOf("a", "b", "c").forEachIndexed { i, id ->
            node.setChat(id) { it.copy(summary = it.summary!!.copy(pinned = true, pinOrder = i + 1L)) }
        }
        node.setChat("loose") { it }
        fun pinned() = node.state.value.chats.filter { it.pinned }.sortedBy { it.pinOrder }.map { it.id }

        assertTrue(node.perform(MovePin("i1", "c", "a")) is IntentResult.Accepted)
        assertEquals(listOf("c", "a", "b"), pinned())
        assertTrue(node.perform(MovePin("i2", "c", null)) is IntentResult.Accepted)
        assertEquals(listOf("a", "b", "c"), pinned())
        assertTrue(node.perform(MovePin("i3", "a", "c")) is IntentResult.Accepted)
        assertEquals(listOf("b", "a", "c"), pinned())
        assertEquals(RefusalCode.INVALID, node.perform(MovePin("i4", "loose", "a")).code())
        assertEquals(RefusalCode.INVALID, node.perform(MovePin("i5", "a", "nope")).code())
        assertEquals(listOf("b", "a", "c"), pinned())
    }

    @Test
    fun answeringACardWithoutAScriptEndsTheRun() = runTest {
        val node = SampleNodes.busy()
        val approval = node.c("chat-approval").run.approval!!
        node.perform(AnswerApproval("i1", "chat-approval", approval.id, ApprovalChoice.ALLOW))
        val question = node.c("chat-question").run.question!!
        node.perform(AnswerQuestion("i2", "chat-question", question.id, "מאי"))
        val panel = node.c("chat-panel").run.panel!!
        node.perform(AnswerPanel("i3", "chat-panel", panel.id, panel.buttons.first().id))
        for (chatId in listOf("chat-approval", "chat-question", "chat-panel")) {
            val chat = node.c(chatId)
            assertEquals(chatId, ChatStatus.DONE, chat.summary!!.status)
            assertFalse(chatId, chat.summary!!.unread)
            assertFalse(chatId, chat.run.active)
            assertFalse(chatId, chat.composer.canStop)
            assertNull(chatId, chat.run.approval)
            assertNull(chatId, chat.run.question)
            assertNull(chatId, chat.run.panel)
        }
        assertEquals(RefusalCode.NOT_FOUND, node.perform(AnswerPanel("i4", "chat-panel", panel.id, null)).code())

        val denied = SampleNodes.busy()
        denied.perform(AnswerApproval("i5", "chat-approval", approval.id, ApprovalChoice.DENY))
        val chat = denied.c("chat-approval")
        assertEquals(ChatStatus.STOPPED, chat.summary!!.status)
        assertFalse(chat.run.active)
        assertNull(chat.run.approval)
    }

    @Test
    fun theLimitIntentsMoveTheLimitCard() = runTest {
        val node = SampleNodes.busy()
        val plan = LimitPlanView(continueAtReset = true)
        node.perform(SaveLimitPlan("i1", "chat-limit", plan))
        assertEquals(plan, node.c("chat-limit").limit!!.plan)
        node.perform(ContinueAtReset("i2", "chat-limit"))
        assertEquals(ChatStatus.WAITING_FOR_RESET, node.c("chat-limit").summary!!.status)
        node.perform(CancelLimitWait("i3", "chat-limit"))
        assertEquals(ChatStatus.LIMIT_REACHED, node.c("chat-limit").summary!!.status)

        val ways = listOf(
            DismissLimit("i4", "chat-limit"),
            ContinueAfterLimit("i5", "chat-limit"),
            SwitchAfterLimit("i6", "chat-limit", SwitchTarget(Engine.CLAUDE)),
        )
        for (way in ways) {
            val fresh = SampleNodes.busy()
            assertTrue(fresh.perform(way) is IntentResult.Accepted)
            val chat = fresh.c("chat-limit")
            assertNull(way.toString(), chat.limit)
            assertNull(way.toString(), chat.summary!!.resumesAt)
            assertEquals(way.toString(), ChatStatus.IDLE, chat.summary!!.status)
        }
    }

    @Test
    fun consentCanBeAcceptedAndWithdrawn() = runTest {
        val node = ScriptedNode(clock = { 42L })
        node.perform(AcceptConsent("i1", textVersion = 3))
        assertEquals(Consent(accepted = true, acceptedAt = 42L, textVersion = 3), node.state.value.consent)
        node.perform(WithdrawConsent("i2"))
        assertFalse(node.state.value.consent.accepted)
    }

    @Test
    fun theSettingsIntentsChangeTheSettings() = runTest {
        val node = ScriptedNode()
        node.perform(SetDefaultEngine("i1", Engine.CLAUDE))
        node.perform(SetEngineDefault("i2", Engine.CODEX, "codex-large", "high"))
        node.perform(SetLongContext("i3", true))
        node.perform(SetDefaultPermission("i4", PermissionLevel.FULL))
        node.perform(RenameNode("i5", "Studio"))
        val settings = node.state.value.settings
        assertEquals(Engine.CLAUDE, settings.defaultEngine)
        assertEquals(EngineDefault("codex-large", "high"), settings.engineDefaults[Engine.CODEX])
        assertTrue(settings.longContext)
        assertEquals(PermissionLevel.FULL, settings.defaultPermission)
        assertEquals("Studio", settings.nodeName)
    }

    @Test
    fun theMemoryIntentsChangeTheMemory() = runTest {
        val node = ScriptedNode()
        node.perform(SetMemoryEnabled("i1", true))
        node.perform(SetMemoryAutoLearn("i2", true))
        node.perform(SetMemoryNightlyHour("i3", 3))
        node.perform(WriteMemoryProfile("i4", "Likes short answers."))
        val memory = node.state.value.memory
        assertTrue(memory.enabled)
        assertTrue(memory.autoLearn)
        assertEquals(3, memory.nightlyHour)
        assertTrue(memory.hasProfile)
        assertEquals("Likes short answers.", (node.ask(Query.MemoryProfile) as QueryResult.MemoryProfile).text)
        node.perform(WriteMemoryProfile("i5", "  "))
        assertFalse(node.state.value.memory.hasProfile)
        node.perform(WriteMemoryProfile("i6", "Again."))
        node.perform(ClearMemory("i7"))
        assertFalse(node.state.value.memory.hasProfile)
        assertEquals("", (node.ask(Query.MemoryProfile) as QueryResult.MemoryProfile).text)
    }

    @Test
    fun theEngineIntentsWalkThroughSignIn() = runTest {
        val node = SampleNodes.firstRun()
        fun engine(kind: Engine) = node.state.value.engines.single { it.kind == kind }
        node.perform(PrepareEngine("i1", Engine.CODEX))
        assertEquals(RuntimeStage.READY, engine(Engine.CODEX).runtime.stage)
        node.perform(StartSignIn("i2", Engine.CLAUDE))
        assertEquals(
            SignIn.InProgress(loginUrl = "https://example.invalid/sign-in", userCode = "TEST-CODE", needsPastedCode = true),
            engine(Engine.CLAUDE).signIn,
        )
        node.perform(StartSignIn("i3", Engine.CODEX))
        assertFalse((engine(Engine.CODEX).signIn as SignIn.InProgress).needsPastedCode)
        node.perform(CompleteSignIn("i4", Engine.CLAUDE, "secret"))
        assertEquals(SignIn.SignedIn("personal"), engine(Engine.CLAUDE).signIn)
        node.perform(CancelSignIn("i5", Engine.CODEX))
        assertEquals(SignIn.SignedOut, engine(Engine.CODEX).signIn)
        node.perform(SignOut("i6", Engine.CLAUDE))
        assertEquals(SignIn.SignedOut, engine(Engine.CLAUDE).signIn)
        assertEquals(RefusalCode.NOT_FOUND, node.perform(PrepareEngine("i7", Engine.ANTIGRAVITY)).code())
        assertEquals(RefusalCode.NOT_FOUND, node.perform(StartSignIn("i8", Engine.ANTIGRAVITY)).code())
    }

    @Test
    fun theCodexAccountIntentsChangeTheAccounts() = runTest {
        val node = SampleNodes.empty()
        node.setState { it.copy(codexAccounts = it.codexAccounts.copy(accounts = it.codexAccounts.accounts + AccountView("work", "work", 0))) }
        assertEquals(RefusalCode.NOT_FOUND, node.perform(SwitchCodexAccount("i1", "nope")).code())
        node.perform(SwitchCodexAccount("i2", "work"))
        assertEquals("work", node.state.value.codexAccounts.activeId)
        node.perform(RemoveCodexAccount("i3", "account-personal"))
        assertEquals(listOf("work"), node.state.value.codexAccounts.accounts.map { it.id })
    }

    @Test
    fun stageFilesStagesLocalFilesOfThisMachine() = runTest {
        val node = ScriptedNode()
        node.setChat("c") { it }
        val present = temp.newFile("plan.txt").apply { writeText("hello") }
        val missing = java.io.File(temp.root, "gone.pdf")
        assertTrue(node.perform(StageFiles("i1", "c", listOf(present.absolutePath, missing.absolutePath))) is IntentResult.Accepted)
        val staged = node.c("c").staged
        assertEquals(listOf("attachments/plan.txt", "attachments/gone.pdf"), staged.map { it.path })
        assertEquals(listOf("plan.txt", "gone.pdf"), staged.map { it.name })
        assertEquals(listOf(5L, 0L), staged.map { it.sizeBytes })
        assertTrue(staged.all { it.root == FileRoot.CHAT && it.chatId == "c" })
        assertEquals(present, node.localFile(staged[0]))
        assertEquals(missing, node.localFile(staged[1]))
    }

    @Test
    fun postStatusNoteAppendsANote() = runTest {
        val node = ScriptedNode()
        node.setChat("c") { it }
        node.perform(PostStatusNote("i1", "c"))
        assertEquals(MessageRole.NOTE, node.c("c").messages.single().role)
    }

    @Test
    fun theOtherIntentsAreAcceptedAndChangeNothing() = runTest {
        val node = SampleNodes.busy()
        val state = node.state.value
        val chats = state.chats.map { node.c(it.id) }
        val intents = listOf(
            AddCodexAccount("i2"), RefreshAccount("i3", Engine.CODEX),
            RefreshUsage("i4", Engine.CODEX), RefreshModels("i5"), RestoreMemoryBackup("i6", "b1"),
            RunMemoryReviewNow("i7"), CheckForUpdate("i8"), DownloadUpdate("i9"), InstallUpdate("i10"),
            AcknowledgeRequest("i11", "r1"),
        )
        for (intent in intents) assertTrue(intent.toString(), node.perform(intent) is IntentResult.Accepted)
        assertEquals(state, node.state.value)
        assertEquals(chats, state.chats.map { node.c(it.id) })
    }
}
