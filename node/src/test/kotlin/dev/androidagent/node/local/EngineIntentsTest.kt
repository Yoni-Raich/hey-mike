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

import dev.androidagent.core.AgentModel
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.ReasoningEffortOption
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.UsageLimit
import dev.androidagent.node.AddCodexAccount
import dev.androidagent.node.CancelSignIn
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.EffortOption
import dev.androidagent.node.Engine
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RefreshModels
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.RenameNode
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.SetDefaultEngine
import dev.androidagent.node.SetDefaultPermission
import dev.androidagent.node.SignIn
import dev.androidagent.node.SignOut
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchCodexAccount
import dev.androidagent.node.UiRequest
import dev.androidagent.node.UsageLimitView
import dev.androidagent.node.forRemote
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class EngineIntentsTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: EngineTestNode? = null

    private fun TestScope.node(pair: Boolean = false, vault: Boolean = false): EngineTestNode {
        val n = EngineTestNode(this, temp.root, pair = pair, vault = vault)
        opened = n
        return n
    }

    @After
    fun close() {
        opened?.close()
    }

    @Test
    fun `PrepareEngine runs the platform's prepare once, a second one meanwhile is BUSY, and the runtime view follows the platform's flow`() = runTest {
        val n = node()
        n.claudeRuntime.value = RuntimeStatus(RuntimePhase.MISSING, "Claude Code is not installed")
        n.quiet()
        assertEquals(RuntimeStage.MISSING, n.engine(Engine.CLAUDE).runtime.stage)
        assertFalse(n.engine(Engine.CLAUDE).ready)

        val gate = CompletableDeferred<Unit>()
        n.prepareGate = gate
        n.accepted(PrepareEngine("p1", Engine.CLAUDE))
        n.quiet()
        n.refused(PrepareEngine("p2", Engine.CLAUDE), RefusalCode.BUSY)
        n.refused(StartSignIn("s1", Engine.CLAUDE), RefusalCode.BUSY)
        n.claudeRuntime.value = RuntimeStatus(RuntimePhase.PREPARING, "Downloading", progress = 0.5f)
        n.quiet()
        assertEquals(RuntimeStage.PREPARING, n.engine(Engine.CLAUDE).runtime.stage)
        assertEquals(0.5f, n.engine(Engine.CLAUDE).runtime.progress)

        n.claudeRuntime.value = RuntimeStatus(RuntimePhase.READY, "Ready", version = "2.1.0")
        gate.complete(Unit)
        n.quiet()
        val ready = n.engine(Engine.CLAUDE)
        assertEquals(RuntimeStage.READY, ready.runtime.stage)
        assertEquals("2.1.0", ready.runtime.version)
        assertEquals(SignIn.SignedIn("claude-test-account"), ready.signIn)
        assertEquals(listOf("claude-large", "claude-small"), ready.models.map { it.id })
        assertEquals(listOf(EngineKind.CLAUDE), n.prepares.toList())
        // Done: a new prepare may run.
        n.prepareGate = null
        n.accepted(PrepareEngine("p3", Engine.CLAUDE))
        n.quiet()
        assertEquals(2, n.prepares.size)
    }

    @Test
    fun `an engine first found by PrepareEngine has its sign-in and models read, though its runtime is READY before prepare returns`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val n = EngineTestNode(this, temp.root, beforeOpen = { node ->
            node.claudeRuntime.value = RuntimeStatus(RuntimePhase.MISSING, "Claude Code has not been looked for yet")
            node.prepareGate = gate
        })
        opened = n
        n.quiet()
        assertEquals(SignIn.Unknown, n.engine(Engine.CLAUDE).signIn)

        n.accepted(PrepareEngine("p1", Engine.CLAUDE))
        n.quiet()
        // The desktop's Claude host reports READY inside prepare: the read that follows is skipped, the engine is being prepared.
        n.claudeRuntime.value = RuntimeStatus(RuntimePhase.READY, "Ready", version = "2.1.0")
        n.quiet()
        gate.complete(Unit)
        n.quiet()
        val ready = n.engine(Engine.CLAUDE)
        assertEquals(SignIn.SignedIn("claude-test-account"), ready.signIn)
        assertEquals(listOf("claude-large", "claude-small"), ready.models.map { it.id })
        assertTrue(ready.ready)
    }

    @Test
    fun `StartSignIn shows the URL and code locally - CompleteSignIn passes the code - CancelSignIn returns to signed out`() = runTest {
        val n = node()
        n.claude.fake.signedIn = false
        n.claude.showsCode = true
        n.claude.loginCode = null
        val requests = mutableListOf<UiRequest>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { n.node.requests.collect { requests += it } }
        n.quiet()
        assertEquals(SignIn.SignedOut, n.engine(Engine.CLAUDE).signIn)

        n.accepted(StartSignIn("s1", Engine.CLAUDE))
        n.quiet()
        val waiting = n.engine(Engine.CLAUDE)
        assertEquals(SignIn.InProgress("https://example.test/device", null, needsPastedCode = true), waiting.signIn)
        assertTrue(waiting.busy)
        n.refused(StartSignIn("s2", Engine.CLAUDE), RefusalCode.BUSY)
        // A UI on another machine never sees the link or the code.
        val remote = n.node.state.value.forRemote().engines.single { it.kind == Engine.CLAUDE }.signIn as SignIn.InProgress
        assertEquals(null, remote.loginUrl)
        assertEquals(null, remote.userCode)

        n.accepted(CompleteSignIn("c1", Engine.CLAUDE, "pasted-secret-code"))
        n.quiet()
        assertEquals(listOf("pasted-secret-code"), n.claude.codes.toList())
        assertEquals(SignIn.SignedIn("claude-test-account"), n.engine(Engine.CLAUDE).signIn)
        assertFalse(n.engine(Engine.CLAUDE).busy)
        assertFalse("The code is in no state", n.node.state.value.toString().contains("pasted-secret-code"))
        assertFalse("The code is in no request", requests.toString().contains("pasted-secret-code"))
        n.refused(CompleteSignIn("c2", Engine.CLAUDE, "again"), RefusalCode.CONFLICT)

        // A Codex sign-in with a device code, given up.
        n.codex.fake.signedIn = false
        n.codex.showsCode = true
        n.quiet()
        n.accepted(StartSignIn("s3", Engine.CODEX))
        n.quiet()
        assertEquals(SignIn.InProgress("https://example.test/device", "WXYZ-1234", needsPastedCode = false), n.engine(Engine.CODEX).signIn)
        n.accepted(CancelSignIn("x1", Engine.CODEX))
        n.quiet()
        assertEquals(SignIn.SignedOut, n.engine(Engine.CODEX).signIn)
        assertFalse(n.engine(Engine.CODEX).busy)
        // The node waits no more: a new sign-in may start.
        n.accepted(StartSignIn("s4", Engine.CODEX))
        n.quiet()
        // And one that finishes in the browser ends the wait when the engine says it is signed in.
        n.codex.fake.signedIn = true
        n.quiet()
        assertEquals(SignIn.SignedIn("codex-test-account"), n.engine(Engine.CODEX).signIn)
        assertFalse(n.engine(Engine.CODEX).busy)
    }

    @Test
    fun `a refused code shows a short sentence, never the engine's own text`() = runTest {
        val n = node()
        n.claude.fake.signedIn = false
        n.claude.showsCode = true
        n.claude.loginCode = null
        n.claude.failsCode = true
        val requests = mutableListOf<UiRequest>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { n.node.requests.collect { requests += it } }
        n.quiet()
        n.accepted(StartSignIn("s1", Engine.CLAUDE))
        n.quiet()
        n.accepted(CompleteSignIn("c1", Engine.CLAUDE, "pasted-secret-code"))
        n.quiet()
        assertEquals(SignIn.Failed(EngineIntents.CODE_FAILED), n.engine(Engine.CLAUDE).signIn)
        val everything = n.node.state.value.toString() + requests.toString()
        for (secret in listOf("pasted-secret-code", ".claude", "C:\\Users")) assertFalse(secret, everything.contains(secret))
    }

    @Test
    fun `each of the LOCAL_ONLY intents from a remote origin is refused`() = runTest {
        val n = node(vault = true)
        n.signInAs("acc-a")
        n.quiet()
        val local: List<Intent> = listOf(
            PrepareEngine("i1", Engine.CODEX),
            StartSignIn("i2", Engine.CLAUDE),
            CompleteSignIn("i3", Engine.CLAUDE, "code"),
            CancelSignIn("i4", Engine.CLAUDE),
            SignOut("i5", Engine.CLAUDE),
            AddCodexAccount("i6"),
            SwitchCodexAccount("i7", "any"),
            RemoveCodexAccount("i8", "any"),
            RefreshAccount("i9", Engine.CODEX),
            SetDefaultPermission("i10", PermissionLevel.FULL),
            RenameNode("i11", "Desk"),
        )
        for (intent in local) {
            val result = n.node.perform(intent, Origin.Remote("ui-far"))
            assertEquals("$intent", RefusalCode.LOCAL_ONLY, (result as IntentResult.Refused).code)
        }
        n.quiet()
        assertTrue(n.prepares.isEmpty())
        assertEquals(0, n.claude.logins + n.claude.logouts + n.claude.completes)
        assertTrue(n.accounts!!.state().accounts.isEmpty())
        assertEquals(PermissionLevel.ASK, n.node.state.value.settings.defaultPermission)
        assertEquals("", n.node.state.value.settings.nodeName)
        // The ones any UI may send still work from there.
        assertTrue(n.node.perform(RefreshModels("i12"), Origin.Remote("ui-far")) is IntentResult.Accepted)
        assertTrue(n.node.perform(SetDefaultEngine("i13", Engine.CLAUDE), Origin.Remote("ui-far")) is IntentResult.Accepted)
    }

    @Test
    fun `SignOut of Codex while a Codex chat runs is BUSY`() = runTest {
        val n = node()
        val chatId = n.chatOn(EngineKind.CODEX, "codex-chat")
        n.startRun(chatId, EngineKind.CODEX)
        n.refused(SignOut("o1", Engine.CODEX), RefusalCode.BUSY)
        assertEquals(0, n.codex.logouts)
        // Claude has no chat running: it may sign out meanwhile.
        n.accepted(SignOut("o2", Engine.CLAUDE))
        n.quiet()
        assertEquals(SignIn.SignedOut, n.engine(Engine.CLAUDE).signIn)
        assertEquals(ChatStatus.DONE, n.node.state.value.chats.single { it.id == chatId }.status)
        n.accepted(SignOut("o3", Engine.CODEX))
        n.quiet()
        assertEquals(1, n.codex.logouts)
        assertEquals(SignIn.SignedOut, n.engine(Engine.CODEX).signIn)
        assertFalse(n.engine(Engine.CODEX).busy)
    }

    @Test
    fun `a chat on a signed-out engine has composer block NO_ENGINE_READY and Submit is NOT_READY`() = runTest {
        val n = node()
        n.claude.fake.signedIn = false
        val chatId = n.chatOn(EngineKind.CLAUDE, "claude-chat")
        val state = n.node.chat(chatId).first()
        assertEquals(ComposerBlock.NO_ENGINE_READY, state.composer.blocked)
        assertFalse(state.composer.canSubmit)
        val result = n.node.perform(Submit("t1", chatId, "Hello"))
        assertEquals("$result", RefusalCode.NOT_READY, (result as? IntentResult.Refused)?.code)
        n.quiet()
        assertTrue(n.claude.fake.turns.isEmpty())
        // Signed in again, the same chat can run.
        n.claude.fake.signedIn = true
        n.quiet()
        assertEquals(null, n.node.chat(chatId).first().composer.blocked)
    }

    @Test
    fun `RefreshModels fills the models, with efforts and the default effort`() = runTest {
        val n = node()
        n.quiet()
        n.claude.fake.models = listOf(
            AgentModel(
                id = "claude-new",
                displayName = "Claude New",
                reasoningEfforts = listOf(ReasoningEffortOption("low", "Quick"), ReasoningEffortOption("high", "Thorough")),
                defaultReasoningEffort = "high",
                description = "The newest",
                engine = EngineKind.CLAUDE,
            ),
        )
        n.accepted(RefreshModels("m1"))
        n.quiet()
        val model = n.engine(Engine.CLAUDE).models.single()
        assertEquals("claude-new", model.id)
        assertEquals(Engine.CLAUDE, model.engine)
        assertEquals(listOf(EffortOption("low", "Quick"), EffortOption("high", "Thorough")), model.efforts)
        assertEquals("high", model.defaultEffort)
        assertEquals("The newest", model.description)
        assertEquals(listOf("codex-large", "codex-small"), n.engine(Engine.CODEX).models.map { it.id })
    }

    @Test
    fun `usage reads are in milliseconds and usageReadAt is the clock's`() = runTest {
        val n = node()
        n.quiet()
        n.advance(5_000)
        n.claude.limits = listOf(UsageLimit("five_hour", 42.0, resetsAt = 1_800_000_000L, windowMinutes = 300))
        n.accepted(RefreshUsage("u1", Engine.CLAUDE))
        n.quiet()
        val claude = n.engine(Engine.CLAUDE)
        assertEquals(listOf(UsageLimitView("five_hour", 42.0, 1_800_000_000_000L, 300)), claude.usage)
        assertEquals(5_000L, claude.usageReadAt)
        assertEquals(1, n.claude.usageReads)
        assertEquals(0, n.codex.usageReads)
        // Kept in the book, so it shows after a restart.
        n.restart()
        n.quiet()
        assertEquals(claude.usage, n.engine(Engine.CLAUDE).usage)
        assertEquals(5_000L, n.engine(Engine.CLAUDE).usageReadAt)
    }

    @Test
    fun `a failure of one engine that names no chat reaches only that engine's chats`() = runTest {
        val n = node()
        val claudeChat = n.chatOn(EngineKind.CLAUDE, "claude-chat")
        val codexChat = n.chatOn(EngineKind.CODEX, "codex-chat")
        n.claude.fake.confirmsInterrupt = false
        n.claude.interruptHangs = true
        n.startRun(claudeChat, EngineKind.CLAUDE)
        n.startRun(codexChat, EngineKind.CODEX)
        n.node.core.runs.stop(claudeChat)
        n.quiet()
        assertEquals(ChatStatus.STOP_UNCONFIRMED, n.node.state.value.chats.single { it.id == claudeChat }.status)

        n.codex.fake.emit(EngineEvent.Failure("The app-server stopped."))
        n.quiet()
        val chats = n.node.state.value.chats
        assertEquals("The Claude stop still waits", ChatStatus.STOP_UNCONFIRMED, chats.single { it.id == claudeChat }.status)
        assertFalse("The Codex run ended", n.node.chat(codexChat).first().run.active)
    }
}
