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
import dev.androidagent.node.AddCodexAccount
import dev.androidagent.node.Compact
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RefreshModels
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.SignIn
import dev.androidagent.node.SignOut
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.SwitchCodexAccount
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.WithdrawConsent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Nothing is fetched and no engine is started or asked before the user accepts the terms: not at
 * start-up, and not by an intent. The engines here count every call that would start or ask them.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ConsentGuardTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: EngineTestNode? = null

    @After
    fun close() {
        opened?.close()
    }

    private fun EngineTestNode.touched(): List<String> =
        account.loadedHistory + claude.loadedHistory + prepares.map { "prepare $it" }

    @Test
    fun `before consent no engine is started, asked or prepared - at start-up or by an intent`() = runTest {
        val n = EngineTestNode(this, temp.root, pair = true, vault = true, consent = false, beforeOpen = { node ->
            node.account.loads = { "codex" }
            node.claude.loads = { "claude" }
        })
        opened = n
        n.signInAs("acc-a")
        n.quiet()
        assertEquals("Start-up asked no engine", emptyList<String>(), n.touched())
        assertTrue(n.engine(Engine.CODEX).signIn !is SignIn.SignedIn)

        val chatId = n.chatOn(EngineKind.CODEX, "chat")
        val guarded = listOf(
            PrepareEngine("p1", Engine.CODEX), PrepareEngine("p2", Engine.CLAUDE),
            StartSignIn("s1", Engine.CODEX), StartSignIn("s2", Engine.CLAUDE), CompleteSignIn("s3", Engine.CLAUDE, "code"),
            SignOut("o1", Engine.CLAUDE), RefreshAccount("r1", Engine.CLAUDE), RefreshUsage("r2", Engine.CLAUDE), RefreshModels("r3"),
            AddCodexAccount("a1"), SwitchCodexAccount("a2", "any"),
            Compact("c1", chatId), SendQueuedNow("q1", chatId, "item"), ResumeQueue("q2", chatId),
            ContinueAtReset("l1", chatId), ContinueAfterLimit("l2", chatId),
            SwitchAfterLimit("l3", chatId, SwitchTarget(Engine.CLAUDE, null)),
        )
        for (intent in guarded) {
            val result = n.node.perform(intent)
            assertEquals("$intent", IntentResult.Refused(intent.id, RefusalCode.NOT_ALLOWED, "Accept the terms first."), result)
        }
        n.quiet()
        assertEquals("No intent asked an engine", emptyList<String>(), n.touched())

        // Accepted: the engines are read now.
        n.accepted(AcceptConsent("yes", 1))
        n.quiet()
        assertTrue(n.touched().containsAll(listOf("codex", "claude")))
        assertTrue(n.engine(Engine.CODEX).signIn is SignIn.SignedIn)

        // Withdrawn: refused again.
        n.accepted(WithdrawConsent("no"))
        n.refused(RefreshAccount("r4", Engine.CODEX), RefusalCode.NOT_ALLOWED)
    }
}
