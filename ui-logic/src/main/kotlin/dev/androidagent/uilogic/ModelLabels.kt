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

package dev.androidagent.uilogic

import dev.androidagent.core.AgentModel
import dev.androidagent.core.EngineKind

/** The model page's groups, in the order shown: each engine that offers models, with them. */
fun modelGroups(catalog: List<AgentModel>): List<Pair<EngineKind, List<AgentModel>>> =
    EngineKind.entries.mapNotNull { kind -> catalog.filter { it.engine == kind }.takeIf { it.isNotEmpty() }?.let { kind to it } }

/** "xhigh" as it reads in a menu: "Extra High". */
fun effortLabel(value: String): String = when (value.trim().lowercase()) {
    "xhigh", "x-high", "extra_high", "extra-high", "extra high" -> "Extra High"
    else -> words(value)
}

/** "gpt-6-luna" as the chip shows it: "6 Luna". */
fun shortModelName(id: String): String = words(id.removePrefix("gpt-"))

/**
 * "gpt-6-luna" as a menu row: "GPT-6 Luna". The engine's own display name wins
 * when it says something other than the id.
 */
fun modelTitle(id: String, displayName: String? = null): String {
    displayName?.trim()?.takeIf { it.isNotEmpty() && !it.equals(id, ignoreCase = true) }?.let { return it }
    return if (id.startsWith("gpt-")) "GPT-" + shortModelName(id) else shortModelName(id)
}

private fun words(text: String): String =
    text.trim().split('-', '_', ' ').filter { it.isNotEmpty() }.joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

/** The level a turn runs at: the one chosen, else the one the model advertises as its own. */
fun effectiveEffort(model: AgentModel?, selected: String?): String? {
    model ?: return selected
    val offered = model.reasoningEfforts.map { it.value }
    return selected?.takeIf { it in offered } ?: model.defaultReasoningEffort?.takeIf { it in offered }
}
