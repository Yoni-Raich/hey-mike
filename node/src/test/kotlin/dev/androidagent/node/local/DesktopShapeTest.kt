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

import dev.androidagent.core.EngineKind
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
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.CheckStop
import dev.androidagent.node.ClearMemory
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.Compact
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.ContinueInNewChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.EditAndRun
import dev.androidagent.node.EditQueued
import dev.androidagent.node.Engine
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.ForceStop
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MovePin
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
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.RunMemoryReviewNow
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
import dev.androidagent.node.RepeatHelper
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.SwitchCodexAccount
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.UnstageFile
import dev.androidagent.node.WithdrawConsent
import dev.androidagent.node.WriteMemoryProfile
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.node.testkit.nodeViolations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The node on a platform shaped like the desktop's (plan 2E): Codex is a [CodexPair] of Mike's
 * own sign-in engine and the chat server, Claude is its own engine, and Codex accounts are kept
 * by a `CodexAccountVault` in temporary folders. Fake engines only; no real engine runs.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DesktopShapeTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: EngineTestNode? = null

    @After
    fun close() {
        opened?.close()
    }

    private suspend fun TestScope.desktop(signedIn: Boolean = true): EngineTestNode {
        val n = EngineTestNode(this, File(temp.root, "מחשב שולחני").apply { mkdirs() }, pair = true, vault = true)
        opened = n
        if (signedIn) n.signInAs("acc-a") else n.account.fake.signedIn = false
        n.quiet()
        return n
    }

    private fun project(name: String = "הפרויקט שלי"): File = File(temp.root, "פרויקטים/$name").apply { mkdirs() }

    private suspend fun EngineTestNode.chat(chatId: String): ChatState = node.chat(chatId).first()

    /** Every chat of the node, and [also]. */
    private suspend fun EngineTestNode.chats(vararg also: String): List<ChatState> =
        (node.state.value.chats.map { it.id } + also).distinct().map { chat(it) }

    /** The node is quiet and its states are consistent. */
    private suspend fun EngineTestNode.consistent(step: String, vararg chats: String) {
        quiet()
        assertEquals("After: $step", emptyList<String>(), nodeViolations(node.state.value, chats(*chats)))
    }

    private fun id() = java.util.UUID.randomUUID().toString()

    @Test
    fun `sign in, create a chat in a project folder, send, approve, get a reply, switch the model to Claude, send again`() = runTest {
        val n = desktop(signedIn = false)
        n.consistent("start")
        assertTrue(n.engine(Engine.CODEX).signIn !is SignIn.SignedIn)

        // Sign in to ChatGPT in Mike: the account engine signs in, never the chat server.
        n.signInAs("acc-a")
        n.account.fake.signedIn = false
        n.accepted(StartSignIn(id(), Engine.CODEX))
        n.consistent("sign in")
        assertTrue(n.engine(Engine.CODEX).signIn is SignIn.SignedIn)
        n.accepted(AcceptConsent(id(), 1))
        n.consistent("consent")

        val folder = project()
        val chatId = n.accepted(CreateChat(id(), Engine.CODEX, folder.path)).value!!
        n.consistent("create", chatId)
        assertEquals(folder.canonicalPath, n.chat(chatId).summary!!.folder!!.path)

        n.codex.fake.script(null, ScriptedRun.build { approval("Run the tests", "gradle test"); reply("All green") })
        n.accepted(Submit(id(), chatId, "Run the tests"))
        n.consistent("send", chatId)
        val waiting = n.chat(chatId)
        assertEquals(ChatStatus.NEEDS_APPROVAL, waiting.summary!!.status)
        val card = waiting.run.approval!!

        n.accepted(AnswerApproval(id(), chatId, card.id, ApprovalChoice.ALLOW))
        n.consistent("approve", chatId)
        val replied = n.chat(chatId)
        assertTrue(replied.messages.any { it.text == "All green" })
        assertEquals(listOf(true), n.codex.fake.approvalAnswers.map { it.second })

        n.accepted(PickModel(id(), chatId, Engine.CLAUDE, "claude-large"))
        n.consistent("pick Claude", chatId)
        assertEquals(Engine.CLAUDE, n.chat(chatId).summary!!.engine)

        n.claude.fake.script(null, ScriptedRun.build { reply("Claude here") })
        n.accepted(Submit(id(), chatId, "And now you"))
        n.consistent("send again", chatId)
        assertTrue(n.chat(chatId).messages.any { it.text == "Claude here" })

        // The Codex chat server never saw a login or a logout; Mike's own engine signed in once.
        assertEquals(0, n.codex.logins + n.codex.logouts + n.codex.completes)
        assertEquals(0, n.codex.fake.logins + n.codex.fake.logouts)
        assertEquals(1, n.account.logins)
        assertTrue("The chat server was given Mike's token", n.supplied.isNotEmpty())
        // The Codex turn ran on Codex in the folder; the Claude turn opened on Claude, in the same folder.
        val codexOpen = n.codex.fake.opened.single { it.chat?.sessionId == chatId }
        assertEquals(folder.canonicalFile, codexOpen.workspace.canonicalFile)
        val claudeOpen = n.claude.fake.opened.single { it.chat?.sessionId == chatId }
        assertEquals(EngineKind.CLAUDE, claudeOpen.chat!!.kind)
        assertEquals(folder.canonicalFile, claudeOpen.workspace.canonicalFile)
        assertEquals(1, n.claude.fake.turns.size)
        // Nothing of Mike's in the project folder.
        assertEquals(emptyList<File>(), folder.walkTopDown().filter { it != folder }.toList())
    }

    @Test
    fun `an ASK chat and a FULL chat in the same folder open with their own levels on both engines`() = runTest {
        val n = desktop()
        n.accepted(AcceptConsent(id(), 1))
        val folder = project("משותף")
        val chats = mutableMapOf<String, Pair<Engine, Boolean>>()
        for (engine in listOf(Engine.CODEX, Engine.CLAUDE)) {
            for (full in listOf(false, true)) {
                val chatId = n.accepted(CreateChat(id(), engine, folder.path)).value!!
                if (full) n.accepted(SetPermission(id(), chatId, PermissionLevel.FULL))
                chats[chatId] = engine to full
            }
        }
        n.consistent("four chats", *chats.keys.toTypedArray())
        for ((chatId, value) in chats) {
            val (engine, full) = value
            assertEquals(if (full) PermissionLevel.FULL else PermissionLevel.ASK, n.chat(chatId).permission)
            val fake = if (engine == Engine.CLAUDE) n.claude.fake else n.codex.fake
            fake.script(null, ScriptedRun.build { reply("ok $chatId") })
            n.accepted(Submit(id(), chatId, "Hello"))
            n.consistent("send $chatId", *chats.keys.toTypedArray())
        }
        for ((chatId, value) in chats) {
            val (engine, full) = value
            val fake = if (engine == Engine.CLAUDE) n.claude.fake else n.codex.fake
            val open = fake.opened.single { it.chat?.sessionId == chatId }
            assertEquals("$engine full=$full", full, open.chat!!.fullAccess)
            assertEquals(folder.canonicalFile, open.workspace.canonicalFile)
            assertTrue(n.chat(chatId).messages.any { it.text == "ok $chatId" })
        }
    }

    @Test
    fun `every intent of the contract answers something other than Not built yet`() = runTest {
        val n = desktop()
        n.accepted(AcceptConsent(id(), 1))
        val folder = project()
        val chatId = n.accepted(CreateChat(id(), Engine.CODEX, folder.path)).value!!
        val other = n.accepted(CreateChat(id(), Engine.CLAUDE)).value!!
        n.quiet()
        val file = FileRef(chatId, FileRoot.PROJECT, "notes.txt", "notes.txt", 0)
        val intents: List<Intent> = listOf(
            CreateChat(id()),
            CloseBlankChat(id(), other),
            SetChatFolder(id(), chatId, folder.path),
            RenameChat(id(), chatId, "A name"),
            PinChat(id(), chatId, true),
            MovePin(id(), chatId, null),
            MarkSeen(id(), chatId),
            MarkUnread(id(), chatId),
            SaveDraft(id(), chatId, "Draft"),
            Submit(id(), chatId, "Hello", Delivery.SEND),
            EditAndRun(id(), chatId, "no-message", "Hello"),
            ContinueInNewChat(id(), chatId, "no-message"),
            StageFiles(id(), chatId, listOf(File(folder, "missing.txt").path)),
            StageChatFile(id(), chatId, file),
            UnstageFile(id(), chatId, file),
            SetPlanMode(id(), chatId, true),
            Compact(id(), chatId),
            PostStatusNote(id(), chatId),
            StopChat(id(), chatId),
            CheckStop(id(), chatId),
            ForceStop(id(), chatId),
            StopAll(id()),
            RepeatHelper(id(), chatId, "no-such-helper"),
            CancelQueued(id(), chatId, "no-item"),
            EditQueued(id(), chatId, "no-item", "text"),
            SendQueuedNow(id(), chatId, "no-item"),
            ResumeQueue(id(), chatId),
            AnswerApproval(id(), chatId, "no-card", ApprovalChoice.ALLOW),
            AnswerQuestion(id(), chatId, "no-question", "yes"),
            AnswerPanel(id(), chatId, "no-panel", null),
            PickModel(id(), chatId, Engine.CODEX, "codex-small"),
            PickEffort(id(), chatId, "low"),
            SetPermission(id(), chatId, PermissionLevel.ASK),
            SaveLimitPlan(id(), chatId, LimitPlanView()),
            ContinueAtReset(id(), chatId),
            CancelLimitWait(id(), chatId),
            ContinueAfterLimit(id(), chatId),
            SwitchAfterLimit(id(), chatId, SwitchTarget(Engine.CLAUDE)),
            DismissLimit(id(), chatId),
            SetDefaultEngine(id(), Engine.CODEX),
            SetEngineDefault(id(), Engine.CODEX, "codex-large", "medium"),
            SetLongContext(id(), false),
            SetDefaultPermission(id(), PermissionLevel.ASK),
            RenameNode(id(), "My computer"),
            PrepareEngine(id(), Engine.CLAUDE),
            StartSignIn(id(), Engine.CLAUDE),
            CompleteSignIn(id(), Engine.CLAUDE, "code"),
            CancelSignIn(id(), Engine.CLAUDE),
            SignOut(id(), Engine.CLAUDE),
            AddCodexAccount(id()),
            SwitchCodexAccount(id(), "no-account"),
            RemoveCodexAccount(id(), "no-account"),
            RefreshAccount(id(), Engine.CODEX),
            RefreshUsage(id(), Engine.CODEX),
            RefreshModels(id()),
            SetMemoryEnabled(id(), true),
            SetMemoryAutoLearn(id(), false),
            SetMemoryNightlyHour(id(), null),
            WriteMemoryProfile(id(), "I like short answers."),
            ClearMemory(id()),
            RestoreMemoryBackup(id(), "no-backup"),
            RunMemoryReviewNow(id()),
            AcceptConsent(id(), 1),
            CheckForUpdate(id()),
            DownloadUpdate(id()),
            InstallUpdate(id()),
            AcknowledgeRequest(id(), "no-request"),
            DeleteChat(id(), chatId),
            WithdrawConsent(id()),
        )
        // The list names each intent of the contract once: the serializer knows them all.
        val sealed = Intent.serializer().descriptor.getElementDescriptor(1)
        val known = (0 until sealed.elementsCount).map { sealed.getElementName(it) }.toSet()
        assertEquals(69, known.size)
        assertEquals(known, intents.map { it::class.simpleName!! }.toSet())
        assertEquals(69, intents.size)

        for (intent in intents) {
            val result = n.node.perform(intent)
            if (result is IntentResult.Refused) assertNotEquals("$intent", "Not built yet.", result.message)
            assertNotNull(result)
            n.quiet()
        }
        n.consistent("every intent", chatId, other)
    }
}
