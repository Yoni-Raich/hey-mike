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

package dev.androidagent.desktopapp.shell

import dev.androidagent.node.Engine
import dev.androidagent.node.Consent
import dev.androidagent.node.EngineState
import dev.androidagent.node.Intent
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import org.junit.Assert.assertEquals
import org.junit.Test

class StartupTasksTest {
    private val performed = mutableListOf<Intent>()
    private var ids = 0
    private val tasks = StartupTasks(perform = { performed += it }, newId = { "id-${++ids}" })

    private fun state(phase: NodePhase, codex: RuntimeStage?, claude: RuntimeStage?, consent: Boolean = true) = NodeState(
        phase = phase,
        consent = Consent(accepted = consent),
        engines = listOfNotNull(
            codex?.let { EngineState(Engine.CODEX, RuntimeView(stage = it)) },
            claude?.let { EngineState(Engine.CLAUDE, RuntimeView(stage = it)) },
        ),
    )

    @Test
    fun `at READY a MISSING Codex is prepared, a READY one is not`() {
        tasks.onState(state(NodePhase.READY, RuntimeStage.MISSING, RuntimeStage.READY))
        assertEquals(listOf<Intent>(PrepareEngine("id-1", Engine.CODEX)), performed)
    }

    @Test
    fun `an ERROR runtime is never prepared by itself`() {
        tasks.onState(state(NodePhase.READY, RuntimeStage.ERROR, RuntimeStage.ERROR))
        assertEquals(emptyList<Intent>(), performed)
    }

    @Test
    fun `it happens once even when READY repeats`() {
        val missing = state(NodePhase.READY, RuntimeStage.MISSING, RuntimeStage.MISSING)
        tasks.onState(missing)
        tasks.onState(missing)
        tasks.onState(missing.copy(chats = emptyList()))
        assertEquals(listOf<Intent>(PrepareEngine("id-1", Engine.CODEX), PrepareEngine("id-2", Engine.CLAUDE)), performed)
    }

    @Test
    fun `nothing before READY`() {
        tasks.onState(state(NodePhase.STARTING, RuntimeStage.MISSING, RuntimeStage.MISSING))
        tasks.onState(state(NodePhase.FAILED, RuntimeStage.MISSING, RuntimeStage.MISSING))
        assertEquals(emptyList<Intent>(), performed)
        tasks.onState(state(NodePhase.READY, RuntimeStage.PREPARING, RuntimeStage.MISSING))
        assertEquals(listOf<Intent>(PrepareEngine("id-1", Engine.CLAUDE)), performed)
    }

    @Test
    fun `READY without consent does nothing, and the first READY with consent prepares once`() {
        val first = state(NodePhase.READY, RuntimeStage.MISSING, RuntimeStage.MISSING, consent = false)
        tasks.onState(first)
        tasks.onState(first)
        assertEquals(emptyList<Intent>(), performed)
        val accepted = first.copy(consent = Consent(accepted = true))
        tasks.onState(accepted)
        tasks.onState(accepted)
        assertEquals(listOf<Intent>(PrepareEngine("id-1", Engine.CODEX), PrepareEngine("id-2", Engine.CLAUDE)), performed)
    }

    @Test
    fun `a consent given later in the same run triggers the prepare then`() {
        tasks.onState(state(NodePhase.READY, RuntimeStage.MISSING, RuntimeStage.READY, consent = false))
        assertEquals(emptyList<Intent>(), performed)
        tasks.onState(state(NodePhase.READY, RuntimeStage.MISSING, RuntimeStage.READY, consent = true))
        assertEquals(listOf<Intent>(PrepareEngine("id-1", Engine.CODEX)), performed)
    }
}
