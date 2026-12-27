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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeType
import dev.androidagent.core.*
import kotlin.math.roundToInt

private const val FIVE_HOURS = 300L
private const val WEEK = 10080L

private fun UsageWindow.period() = limit.windowMinutes ?: when (label.lowercase()) {
    "weekly", "7-day" -> WEEK
    "5-hour", "5 hours" -> FIVE_HOURS
    else -> null
}

private fun UsageWindow?.left() = this?.fraction?.let { ((1f - it) * 100).roundToInt().coerceIn(0, 100) }

private fun EngineKind.shortTitle() = when (this) {
    EngineKind.CODEX -> "Codex"
    EngineKind.CLAUDE -> "Claude"
    EngineKind.ANTIGRAVITY -> "Antigravity"
}

// Use the vault for identity, even while the previous overview is still in memory.
internal fun usageRows(state: AgentUiState, now: Long): List<AccountUsageRow> {
    val saved = state.savedAccounts
    val current = when (state.activeEngine) {
        EngineKind.CODEX -> saved.activeId
        EngineKind.CLAUDE -> AccountUsageOverview.CLAUDE_ID
        EngineKind.ANTIGRAVITY -> state.activeSessionId?.let(state.remoteBindings::get)?.let {
            AccountUsageOverview.ANTIGRAVITY_PREFIX + it.computerId
        }
    }
    val byId = state.usageOverview.associateBy { it.accountId }
    val rows = saved.accounts.sortedByDescending { it.id == saved.activeId }.map { account ->
        val row = byId[account.id] ?: AccountUsageRow(account.id, "", false, null, null)
        row.copy(name = AccountUsageOverview.shortName(account.label),
            live = account.id == saved.activeId && state.accountStatus?.signedIn != false,
            resetCredits = state.resetCredits[account.id] ?: row.resetCredits)
    } + state.usageOverview.filter { it.engine != EngineKind.CODEX }
    // A switch can publish a new active ID before the previous usage has cleared.
    val switching = state.activeEngine == EngineKind.CODEX && state.isSwitchingAccount
    val activeWindows = if (switching) emptyList() else UsageSummary.windows(state.usageLimits, now / 1000L)
    val visible = if (current != null && rows.any { it.accountId == current }) rows else {
        val name = state.activeSessionId?.let(state.remoteBindings::get)?.computerId
            ?.let { id -> state.computers.find { it.id == id }?.label }
        rows + AccountUsageRow(current ?: "current", name ?: "Current chat", false, null, null, state.activeEngine)
    }
    val currentId = current ?: "current"
    return visible.map { row ->
        if (row.accountId != currentId || activeWindows.isEmpty()) row
        else row.copy(windows = activeWindows, window = UsageSummary.primary(activeWindows),
            readAtMillis = state.usageReadAtMillis ?: row.readAtMillis)
    }
}

@Composable
internal fun UsageBanners(state: AgentUiState, actions: AgentUiActions) {
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val rows = usageRows(state, System.currentTimeMillis())
    val windows = rows.flatMap { it.windows }
    // Never put a nonstandard bucket under a misleading heading.
    val standard = windows.isNotEmpty() && windows.all { it.period() == FIVE_HOURS || it.period() == WEEK }
    val periods = if (standard) listOf(FIVE_HOURS, WEEK).filter { period -> windows.any { it.period() == period } }
        else listOf(null)
    val titles = periods.map { when (it) {
        FIVE_HOURS -> "5 hours"
        WEEK -> "Weekly"
        else -> "Remaining"
    } }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp)) {
            Text("Account", Modifier.weight(1.9f), color = MikeColors.text2, style = MikeType.caption)
            titles.forEach { Text(it, Modifier.weight(1f), color = MikeColors.text2,
                style = MikeType.caption, textAlign = TextAlign.End) }
        }
        rows.forEachIndexed { index, row ->
            val open = expanded == row.accountId
            val provider = row.engine.shortTitle()
            val values = periods.map { period ->
                // Some hosts report several model groups per window. Show the tightest limit.
                UsageSummary.primary(row.windows.filter { period == null || it.period() == period }).left()
            }
            val summary = titles.zip(values).joinToString(", ") { (title, number) ->
                title + " " + (number?.let { "$it% left" } ?: "unavailable")
            }
            if (index > 0) HorizontalDivider(color = MikeColors.line)
            Row(Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (open) "Hide details" else "Show details") {
                    expanded = if (open) null else row.accountId
                }
                .semantics {
                    contentDescription = row.name + ", " + provider + (if (row.live) ", in use" else "") + ", " + summary
                    stateDescription = if (open) "Expanded" else "Collapsed"
                }
                .heightIn(min = 58.dp).padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1.9f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.name, style = MikeType.bodyLg, color = MikeColors.text, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (row.live) Box(Modifier.padding(start = 7.dp).size(6.dp).background(MikeColors.accent, CircleShape))
                    }
                    Text(provider, style = MikeType.caption, color = MikeColors.text2)
                }
                values.forEach { left ->
                    Text(left?.let { "$it%" } ?: "—", Modifier.weight(1f), textAlign = TextAlign.End,
                        color = when {
                            left == null -> MikeColors.text3
                            left <= 15 -> MaterialTheme.colorScheme.error
                            else -> MikeColors.text
                        }, style = MikeType.bodyLg.copy(fontFeatureSettings = "tnum"))
                }
            }
            if (open) UsageDetails(row, state, actions)
        }
    }
}

@Composable
private fun UsageDetails(row: AccountUsageRow, state: AgentUiState, actions: AgentUiActions) {
    val account = state.savedAccounts.accounts.find { it.id == row.accountId }
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (account != null && account.label != row.name) Text(account.label, style = MikeType.body, color = MikeColors.text2)
        if (row.windows.isEmpty()) Text("Not read yet", style = MikeType.body, color = MikeColors.text2)
        row.windows.forEach { window ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(listOfNotNull(window.label, window.resetText).joinToString(" · "),
                    Modifier.weight(1f), color = MikeColors.text2, style = MikeType.body)
                Text(window.left()?.let { "$it%" } ?: "—", style = MikeType.body, color = MikeColors.text)
            }
        }
        row.readAtMillis?.let {
            Text(AccountUsageOverview.readText(it, System.currentTimeMillis()), style = MikeType.caption, color = MikeColors.text3)
        }
        ResetCreditsRows(row.resetCredits)
        if (account != null && !row.live) {
            val blocked = switchBlock(state)
            if (blocked != null) Text(blocked, style = MikeType.body, color = MikeColors.text2)
            else TextButton(onClick = { actions.onSwitchAccount(account.id) }) {
                Text(if (account.id == state.savedAccounts.activeId) "Retry sign-in" else "Switch account")
            }
        }
    }
}
