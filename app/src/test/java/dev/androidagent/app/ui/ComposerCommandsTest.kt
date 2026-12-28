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

package dev.androidagent.app.ui

import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentModel
import dev.androidagent.core.EngineKind
import dev.androidagent.core.UsageLimit
import dev.androidagent.runtime.ClaudeInstallPhase
import dev.androidagent.runtime.ClaudeInstallState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.androidagent.uilogic.modelGroups

class ComposerCommandsTest {
    @Test fun statusSaysWhatIsSetAndWhatIsLeft() {
        val state = AgentUiState(
            selectedModel = "gpt-5.6-luna",
            selectedReasoningEffort = "low",
            planMode = true,
            usageLimits = listOf(UsageLimit("primary", usedPercent = 28.0, windowMinutes = 60)),
        )
        assertEquals("5.6-luna · low · Plan mode · Hourly 72% left · Phone control off", statusSummary(state, nowSeconds = 0))
        assertEquals("Default model · Phone control off", statusSummary(AgentUiState(), nowSeconds = 0))
    }

    private val claudeCatalog = listOf(
        AgentModel("sonnet", "Sonnet 5.5", description = "Efficient for routine tasks", engine = EngineKind.CLAUDE),
        AgentModel("claude-fable-5-1", "Fable 5.1", description = "May use extra usage · Most capable", engine = EngineKind.CLAUDE),
    )

    @Test fun claudeModelsShowTheirNameAndVersion() {
        val state = AgentUiState(
            activeEngine = EngineKind.CLAUDE,
            modelCatalog = claudeCatalog,
            availableModels = claudeCatalog.map { it.id },
            selectedModel = "sonnet",
        )
        assertEquals("Sonnet 5.5", modelLabel(state, "sonnet"))
        assertEquals("Fable 5.1", modelLabel(state, "claude-fable-5-1"))
        assertTrue(modelNote(state, "claude-fable-5-1").startsWith("May use extra usage"))
        assertEquals("unknown-id", modelLabel(state, "unknown-id"))
        assertEquals("Sonnet 5.5 · Phone control off", statusSummary(state, nowSeconds = 0))
    }

    @Test fun aChatOfferedBothEnginesNamesEachModelByItsOwnEngine() {
        // A Codex chat whose menu also lists Claude: the names do not depend on where the chat runs now.
        val state = AgentUiState(
            activeEngine = EngineKind.CODEX,
            modelCatalog = listOf(AgentModel("gpt-5.6-luna")) + claudeCatalog,
            selectedModel = "gpt-5.6-luna",
        )
        assertEquals("5.6-luna", modelLabel(state, "gpt-5.6-luna"))
        assertEquals("Sonnet 5.5", modelLabel(state, "sonnet"))
        assertTrue(modelNote(state, "claude-fable-5-1").startsWith("May use extra usage"))
        assertEquals(
            listOf(EngineKind.CODEX to listOf("gpt-5.6-luna"), EngineKind.CLAUDE to listOf("sonnet", "claude-fable-5-1")),
            modelGroups(state.modelCatalog).map { (kind, models) -> kind to models.map { it.id } },
        )
    }

    @Test fun theClaudeSetupRowShowsOnlyWhereClaudeCouldRun() {
        val notSetUp = AgentUiState(activeSessionId = "chat", modelCatalog = listOf(AgentModel("gpt-5.6-luna")))
        assertTrue(offersClaudeSetup(notSetUp))
        // Already listed: nothing to set up.
        assertFalse(offersClaudeSetup(notSetUp.copy(modelCatalog = notSetUp.modelCatalog + claudeCatalog)))
        // A phone that cannot run Claude.
        val unsupported = ClaudeUiState(install = ClaudeInstallState(ClaudeInstallPhase.UNSUPPORTED))
        assertFalse(offersClaudeSetup(notSetUp.copy(claude = unsupported)))
    }

    @Test fun codexModelsKeepTheirIds() {
        val state = AgentUiState(
            activeEngine = EngineKind.CODEX,
            modelCatalog = listOf(AgentModel("gpt-5.6-luna", "GPT-5.6 Luna", description = "ignored")),
            selectedModel = "gpt-5.6-luna",
        )
        assertEquals("5.6-luna", modelLabel(state, "gpt-5.6-luna"))
        assertNull(claudeModelName(state, "gpt-5.6-luna"))
        assertEquals("", modelNote(state, "gpt-5.6-luna"))
    }

    @Test fun antigravityModelsShowTheirDisplayNamesAndDefaultLabel() {
        val catalog = listOf(
            AgentModel("antigravity", "Computer default", engine = EngineKind.ANTIGRAVITY),
            AgentModel("agy/gemini-4-neon-xhigh", "Gemini 4 Neon (XHigh)", engine = EngineKind.ANTIGRAVITY),
        )
        val state = AgentUiState(
            activeEngine = EngineKind.ANTIGRAVITY,
            modelCatalog = catalog,
            selectedModel = "agy/gemini-4-neon-xhigh",
        )
        assertEquals("Gemini 4 Neon (XHigh)", modelLabel(state, "agy/gemini-4-neon-xhigh"))
        assertEquals("Computer default", modelLabel(state, "antigravity"))
        assertEquals("gemini-4-neon-high", modelLabel(state, "agy/gemini-4-neon-high"))
        assertEquals("Gemini 4 Neon (XHigh) · Phone control off", statusSummary(state, nowSeconds = 0))
        val withLimits = state.copy(
            usageLimits = listOf(
                UsageLimit("Gemini · 5-hour", usedPercent = 87.0, windowMinutes = 300),
                UsageLimit("Gemini · Weekly", usedPercent = 23.0, windowMinutes = 10_080),
                UsageLimit("Claude & GPT · 5-hour", usedPercent = 0.0, windowMinutes = 300),
                UsageLimit("Claude & GPT · Weekly", usedPercent = 50.0, windowMinutes = 10_080),
            ),
        )
        assertEquals("Gemini 4 Neon (XHigh) · Gemini · 5-hour 13% left · Phone control off", statusSummary(withLimits, nowSeconds = 0))
        val claudeOnAgy = withLimits.copy(selectedModel = "agy/claude-opus-5-5-high")
        assertEquals("claude-opus-5-5-high · Claude & GPT · Weekly 50% left · Phone control off", statusSummary(claudeOnAgy, nowSeconds = 0))
        val queued = dev.androidagent.core.QueuedTurn("q1", "s1", "hi", model = "agy/gemini-4-neon-xhigh", engine = EngineKind.ANTIGRAVITY)
        assertEquals("Gemini 4 Neon (XHigh)", queuedTurnDetail(state, queued))
    }
    private val claudeCommands = listOf(
        AgentCommand("context", "Show current context usage"),
        AgentCommand("usage", "Show session cost and plan usage", aliases = listOf("cost", "stats")),
        AgentCommand("clear", "Start a new session with empty context", aliases = listOf("reset", "new")),
        AgentCommand("compact", "Free up context", "<optional custom summarization instructions>"),
        AgentCommand("effort", "Set effort level", "<low|medium|high>"),
        AgentCommand("rename", "Rename the current conversation", "[name]", aliases = listOf("name")),
        AgentCommand("goal", "Set a goal", "<condition>"),
    )

    @Test fun claudeCommandsTheAppAlreadyDoesByItsOwnButtonAreNotOfferedTwice() {
        val state = AgentUiState(activeEngine = EngineKind.CLAUDE, availableCommands = claudeCommands)
        assertEquals(listOf("context", "usage", "goal"), engineCommands(state).map { it.name })
    }

    @Test fun aChatWithoutEngineCommandsOffersNone() {
        assertTrue(engineCommands(AgentUiState(activeEngine = EngineKind.CODEX)).isEmpty())
    }

}
