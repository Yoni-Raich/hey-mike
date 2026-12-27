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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlinx.coroutines.delay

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
    val visible = if (current != null && rows.any { it.accountId == current }) rows else {
        val name = state.activeSessionId?.let(state.remoteBindings::get)?.computerId
            ?.let { id -> state.computers.find { it.id == id }?.label }
        rows + AccountUsageRow(current ?: "current", name ?: "Current chat", false, null, null, state.activeEngine)
    }
    // A signed-in Codex account can still be live while this chat is using another provider.
    val currentId = current ?: "current"
    return visible.sortedByDescending { it.accountId == currentId }.map { row ->
        val useActive = row.accountId == currentId && !switching && state.usageLimits.isNotEmpty()
        val limits = if (useActive) state.usageLimits else row.windows.map { it.limit }
        val seconds = now / 1000L
        val windows = UsageSummary.windows(AccountUsageOverview.sinceReset(limits, seconds), seconds)
        row.copy(windows = windows, window = UsageSummary.primary(windows) ?: windows.firstOrNull(),
            readAtMillis = if (useActive) state.usageReadAtMillis ?: row.readAtMillis else row.readAtMillis)
    }
}

@Composable
internal fun UsageBanners(state: AgentUiState, actions: AgentUiActions) {
    // Update both live and cached countdowns without contacting any provider.
    val now by produceState(initialValue = System.currentTimeMillis()) {
        while (true) {
            delay(60_000L)
            value = System.currentTimeMillis()
        }
    }
    val all = usageRows(state, now)
    val current = all.first()
    val rows = all.drop(1)
    var expanded by rememberSaveable(current.engine, current.accountId) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(7.dp).background(MikeColors.accent, CircleShape))
            Text(current.engine.shortTitle() + " · " + current.name, style = MikeType.title, color = MikeColors.text)
        }
        UsageDetails(current, state, actions, now, current = true)
        if (rows.isNotEmpty()) {
            HorizontalDivider(color = MikeColors.line)
            OtherAccounts(rows, expanded, state, actions, now) { expanded = it }
        }
    }
}

@Composable
private fun OtherAccounts(
    rows: List<AccountUsageRow>,
    expanded: String?,
    state: AgentUiState,
    actions: AgentUiActions,
    now: Long,
    onExpand: (String?) -> Unit,
) {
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
            Text("Other accounts", Modifier.weight(1.9f), color = MikeColors.text2, style = MikeType.caption)
            titles.forEach { Text(it, Modifier.weight(1f), color = MikeColors.text2,
                style = MikeType.caption, textAlign = TextAlign.End) }
            Spacer(Modifier.width(28.dp))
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
                    onExpand(if (open) null else row.accountId)
                }
                .semantics {
                    contentDescription = row.name + ", " + provider + ", " + summary
                    stateDescription = if (open) "Expanded" else "Collapsed"
                }
                .heightIn(min = 58.dp).padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1.9f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(row.name, style = MikeType.bodyLg, color = MikeColors.text, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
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
                Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null, modifier = Modifier.padding(start = 8.dp).size(20.dp), tint = MikeColors.text2)
            }
            if (open) UsageDetails(row, state, actions, now)
        }
    }
}

@Composable
private fun UsageDetails(
    row: AccountUsageRow, state: AgentUiState, actions: AgentUiActions, now: Long, current: Boolean = false,
) {
    val account = state.savedAccounts.accounts.find { it.id == row.accountId }
    Column(Modifier.fillMaxWidth().padding(top = if (current) 10.dp else 0.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!current && account != null && account.label != row.name) Text(account.label, style = MikeType.body, color = MikeColors.text2)
        if (row.windows.isEmpty()) Text("Not read yet", style = MikeType.body, color = MikeColors.text2)
        row.windows.forEach { window ->
            val used = window.fraction
            val ink = used?.let(::quotaColor) ?: MikeColors.text2
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(listOfNotNull(window.label, window.resetText).joinToString(" · "),
                        Modifier.weight(1f), color = MikeColors.text, style = MikeType.body)
                    Text(window.left()?.let { "$it% left" } ?: "—", style = MikeType.label, color = ink)
                }
                if (used != null) LinearProgressIndicator(
                    progress = { 1f - used },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = ink, trackColor = MikeColors.text2.copy(alpha = 0.16f),
                    gapSize = 0.dp, drawStopIndicator = {},
                )
            }
        }
        row.readAtMillis?.let {
            Text(AccountUsageOverview.readText(it, now), style = MikeType.caption, color = MikeColors.text3)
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
