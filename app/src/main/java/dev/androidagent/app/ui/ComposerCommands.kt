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
import dev.androidagent.core.ConnectionPhase
import dev.androidagent.core.EngineKind
import dev.androidagent.core.UsageSummary
import dev.androidagent.core.capabilities
import kotlin.math.roundToInt
import dev.androidagent.uilogic.ComposerCommand

/**
 * What the chat's engine lists behind `/`, minus what the app already does
 * by its own command or button: a new chat, compacting, the model and effort
 * pickers, renaming. The engine's list is shown as it gave it.
 */
internal fun engineCommands(state: AgentUiState): List<AgentCommand> {
    val covered = ComposerCommand.values().map { it.id }.toSet() + setOf("clear", "effort")
    return state.availableCommands.filter { command -> (listOf(command.name) + command.aliases).none { it in covered } }
}

/**
 * A Claude model's shown name, such as "Sonnet 5.5" for `sonnet`, or null for
 * a Codex model. Codex keeps showing its model ids as before.
 */
internal fun claudeModelName(state: AgentUiState, id: String): String? {
    val model = state.modelCatalog.firstOrNull { it.id == id && it.engine == EngineKind.CLAUDE }
        ?: return id.takeIf { state.selectedEngine == EngineKind.CLAUDE && state.modelCatalog.none { it.id == id } }
    return model.displayName.takeIf { it.isNotBlank() } ?: id
}

/**
 * Shown name for engines that use display names rather than raw IDs (such as
 * Claude and Antigravity), or null for Codex models which keep showing their IDs.
 */
internal fun displayModelName(state: AgentUiState, id: String): String? {
    val listed = state.modelCatalog.firstOrNull { it.id == id && it.engine.capabilities.usesDisplayNames }
    if (listed != null) return listed.displayName.takeIf { it.isNotBlank() } ?: id.removePrefix("agy/")
    EngineKind.entries.firstOrNull { it.capabilities.defaultModelId == id }?.capabilities?.defaultModelLabel?.let { return it }
    if (id.startsWith("agy/")) return id.removePrefix("agy/")
    return id.takeIf { state.selectedEngine.capabilities.usesDisplayNames && state.modelCatalog.none { it.id == id } }
}

/** How the chip, the picker and /status name a model. */
internal fun modelLabel(state: AgentUiState, id: String): String = displayModelName(state, id) ?: id.removePrefix("gpt-")

/** The short line under a Claude model in the picker, such as Fable's extra-usage hint. Empty for Codex. */
internal fun modelNote(state: AgentUiState, id: String): String =
    state.modelCatalog.firstOrNull { it.id == id && it.engine == EngineKind.CLAUDE }?.description.orEmpty()

/**
 * One line for /status. Context use is left out on purpose: the engine reports
 * the thread's running token total, not what is in the window now.
 */
internal fun statusSummary(state: AgentUiState, nowSeconds: Long = System.currentTimeMillis() / 1000L): String {
    val parts = mutableListOf<String>()
    val model = state.selectedModel?.let { modelLabel(state, it) } ?: "Default model"
    parts += model + state.selectedReasoningEffort?.let { " · $it" }.orEmpty()
    if (state.planMode) parts += "Plan mode"
    activeUsagePrimary(state, UsageSummary.windows(state.usageLimits, nowSeconds))?.let { window ->
        window.fraction?.let { used -> parts += "${window.label} ${100 - (used * 100).roundToInt()}% left" }
    }
    val a11y = state.a11yStatus.connected
    val adb = state.adbStatus.phase == ConnectionPhase.CONNECTED
    parts += when {
        a11y && adb -> "Accessibility and ADB on"
        a11y -> "Accessibility on"
        adb -> "ADB connected"
        else -> "Phone control off"
    }
    return parts.joinToString(" · ")
}
