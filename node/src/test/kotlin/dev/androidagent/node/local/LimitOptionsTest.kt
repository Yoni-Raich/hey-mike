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
import dev.androidagent.core.LimitTarget
import dev.androidagent.node.AccountView
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.LimitOptionView
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.SwitchTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ways a chat can go on after a usage limit, by the rules of the phone's `projectLimits`. */
class LimitOptionsTest {
    private fun engine(kind: Engine, ready: Boolean = true, label: String = "${kind.name.lowercase()}@example.test") = EngineState(
        kind = kind,
        runtime = RuntimeView(stage = RuntimeStage.READY),
        signIn = if (ready) SignIn.SignedIn(label) else SignIn.SignedOut,
    )

    private val two = CodexAccounts(listOf(AccountView("a1", "one@example.test", 1), AccountView("a2", "two@example.test", 2)), activeId = "a1")

    @Test
    fun `the current target is marked current`() {
        val onCodex = LimitOptions.of(EngineKind.CODEX, listOf(engine(Engine.CODEX), engine(Engine.CLAUDE)), two) { null }
        assertEquals(
            listOf(
                LimitOptionView(SwitchTarget(Engine.CODEX, "a1"), account = "one@example.test", current = true),
                LimitOptionView(SwitchTarget(Engine.CODEX, "a2"), account = "two@example.test"),
                LimitOptionView(SwitchTarget(Engine.CLAUDE), account = "claude@example.test"),
            ),
            onCodex,
        )
        val onClaude = LimitOptions.of(EngineKind.CLAUDE, listOf(engine(Engine.CODEX), engine(Engine.CLAUDE)), two) { null }
        assertEquals(listOf(false, false, true), onClaude.map { it.current })
        // Without saved accounts, Codex is the live sign-in, with no account id.
        val noVault = LimitOptions.of(EngineKind.CODEX, listOf(engine(Engine.CODEX), engine(Engine.CLAUDE)), CodexAccounts()) { null }
        assertEquals(LimitOptionView(SwitchTarget(Engine.CODEX), account = "codex@example.test", current = true), noVault.first())
    }

    @Test
    fun `an account that is itself limited shows freeAt`() {
        val freeAt = 1_800_000_000_000L
        val options = LimitOptions.of(EngineKind.CODEX, listOf(engine(Engine.CODEX), engine(Engine.CLAUDE)), two) { target ->
            freeAt.takeIf { target == LimitTarget(EngineKind.CODEX, "a2") }
        }
        assertEquals(listOf(null, freeAt, null), options.map { it.freeAt })
    }

    @Test
    fun `an engine that is not ready is not offered`() {
        val claudeOut = LimitOptions.of(EngineKind.CODEX, listOf(engine(Engine.CODEX), engine(Engine.CLAUDE, ready = false)), two) { null }
        assertTrue(claudeOut.none { it.target.engine == Engine.CLAUDE })
        val codexOut = LimitOptions.of(EngineKind.CLAUDE, listOf(engine(Engine.CODEX, ready = false), engine(Engine.CLAUDE)), two) { null }
        assertEquals(listOf(SwitchTarget(Engine.CLAUDE)), codexOut.map { it.target })
        // An engine the platform does not have is not offered either.
        val noClaude = LimitOptions.of(EngineKind.CODEX, listOf(engine(Engine.CODEX)), two) { null }
        assertTrue(noClaude.none { it.target.engine == Engine.CLAUDE })
    }

    @Test
    fun `with one account and one engine the only option is waiting`() {
        val one = CodexAccounts(listOf(AccountView("a1", "one@example.test", 1)), activeId = "a1")
        val options = LimitOptions.of(EngineKind.CODEX, listOf(engine(Engine.CODEX), engine(Engine.CLAUDE, ready = false)), one) { 5L }
        // The chat's own target is listed, marked current: nothing to switch to, only to wait for it.
        assertEquals(listOf(LimitOptionView(SwitchTarget(Engine.CODEX, "a1"), account = "one@example.test", freeAt = 5L, current = true)), options)
        assertTrue(options.none { !it.current })
    }
}
