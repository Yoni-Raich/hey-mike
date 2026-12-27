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

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.androidagent.core.*
import kotlin.math.roundToInt

@Composable
internal fun UsageBanners(state: AgentUiState) {
    val others = state.usageOverview.filter { it.engine != EngineKind.CODEX }
    val computer = state.activeSessionId?.let(state.remoteBindings::get)?.computerId
    val activeId = when (state.activeEngine) {
        EngineKind.CODEX -> state.savedAccounts.activeId
        EngineKind.CLAUDE -> AccountUsageOverview.CLAUDE_ID
        EngineKind.ANTIGRAVITY -> computer?.let { AccountUsageOverview.ANTIGRAVITY_PREFIX + it }
    }
    others.forEach { row ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Text(providerName(row.engine) + " · " + row.name, style = MaterialTheme.typography.bodyLarge)
            UsageBreakdown(row, if (row.accountId == activeId) state.usageLimits else emptyList())
            ResetCreditsRows(row.resetCredits)
        }
    }
    if (activeId == null || (state.activeEngine != EngineKind.CODEX && others.none { it.accountId == activeId })) {
        Text(providerName(state.activeEngine))
        UsageBreakdown(null, state.usageLimits)
    }
}

@Composable
internal fun UsageBreakdown(row: AccountUsageRow?, active: List<UsageLimit>) {
    val now = System.currentTimeMillis()
    val windows = if (active.isEmpty()) row?.windows.orEmpty() else UsageSummary.windows(active, now / 1000L)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (windows.isEmpty()) Text("Not read yet", style = MaterialTheme.typography.bodySmall, color = muted)
    windows.forEach { window ->
        val used = window.fraction?.coerceIn(0f, 1f)
        val ink = used?.let(::quotaColor) ?: muted
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(listOfNotNull(window.label, window.resetText).joinToString(" · "),
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Text(used?.let { ((1f - it) * 100).roundToInt().toString() + "% left" } ?: "Unavailable",
                color = ink, style = MaterialTheme.typography.labelMedium)
        }
        if (used != null) LinearProgressIndicator(progress = { 1f - used },
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).height(4.dp),
            color = ink, trackColor = muted.copy(alpha = 0.16f))
    }
    row?.readAtMillis?.let {
        Text(AccountUsageOverview.readText(it, now), style = MaterialTheme.typography.labelSmall, color = muted)
    }
}
