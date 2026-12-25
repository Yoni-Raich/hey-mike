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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import dev.androidagent.core.AgentTaskStatus
import dev.androidagent.uilogic.effortLabel
import dev.androidagent.uilogic.shortModelName

/** The overview of subagents while it is open: those of [chat], or of every chat when it is null. */
data class SubagentsView(val chat: String? = null)

/**
 * Every subagent in one place: what needs the user first, then what works, waits and has ended.
 * A row opens in place to its task, its result and what can be done with it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SubagentsSheet(view: SubagentsView, state: AgentUiState, actions: AgentUiActions) {
    ModalBottomSheet(
        onDismissRequest = actions.onCloseSubagents,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MikeColors.sidebar,
    ) { EnglishPage { SubagentsPage(view, state, actions) } }
}

@Composable
internal fun SubagentsPage(view: SubagentsView, state: AgentUiState, actions: AgentUiActions) {
    val own = remember(state.childAgents, state.activeSessionId) { state.activeSessionId?.let { subagentsOf(it, state.childAgents) }.orEmpty() }
    val shown = if (view.chat == null) state.childAgents else subagentsOf(view.chat, state.childAgents)
    val groups = remember(shown) { subagentGroups(shown) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    // One height: rows that change group would otherwise move the whole sheet under a finger.
    Column(Modifier.fillMaxWidth().fillMaxHeight(0.94f).navigationBarsPadding()) {
        Text("Subagents", Modifier.padding(horizontal = 20.dp).semantics { heading() }, style = MikeType.titleLg, color = MikeColors.text)
        Text(if (shown.isEmpty()) "None yet" else subagentSummary(shown), Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            style = MikeType.caption, color = MikeColors.text2)
        // A choice only where both answers differ.
        if (view.chat != null && own.size < state.childAgents.size || view.chat == null && own.isNotEmpty() && own.size < state.childAgents.size) {
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(view.chat != null, { actions.onOpenSubagents(state.activeSessionId) }, { Text("This chat") })
                FilterChip(view.chat == null, { actions.onOpenSubagents(null) }, { Text("All chats") })
            }
        }
        LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (shown.isEmpty()) item {
                Text("When Mike hands part of a job to a subagent, you see it here and can stop it or open its chat.",
                    Modifier.padding(horizontal = 8.dp, vertical = 16.dp), style = MikeType.bodyLg, color = MikeColors.text2)
            }
            groups.forEach { (group, rows) ->
                item(key = "group-${group.name}", contentType = "group") {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 12.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${group.title} · ${rows.size}", Modifier.weight(1f).semantics { heading() },
                            style = MikeType.caption, fontWeight = FontWeight.SemiBold, color = if (group == SubagentGroup.NEEDS_YOU) MikeColors.needs else MikeColors.text2)
                        val stoppable = rows.filter { it.sessionId != null }
                        if (group == SubagentGroup.WORKING && stoppable.size > 1) {
                            TextButton(onClick = { stoppable.forEach(actions::stopSubagent) }) { Text("Stop all working") }
                        }
                    }
                }
                items(rows, key = { it.id }, contentType = { "subagent" }) { child ->
                    SubagentRow(child, state, actions, open == child.id) { open = if (open == child.id) null else child.id }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubagentRow(child: ChildAgentItem, state: AgentUiState, actions: AgentUiActions, open: Boolean, onToggle: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MikeShapes.large, color = MikeColors.surface, contentColor = MikeColors.text) {
        Column {
            Surface(onClick = onToggle, color = Color.Transparent, contentColor = MikeColors.text, shape = MikeShapes.large,
                modifier = Modifier.semantics { contentDescription = "${child.title}, ${child.label}"; stateDescription = if (open) "Expanded" else "Collapsed" }) {
                Row(Modifier.padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SubagentText(child, Modifier.weight(1f), lines = if (open) 0 else 2)
                    Spacer(Modifier.width(8.dp))
                    Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(20.dp), tint = MikeColors.text3)
                }
            }
            if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.sessions.firstOrNull { it.id == child.parentSessionId }?.title?.let { Fact("Started by", it, lines = 1) }
                Fact("Task", child.task, lines = 6)
                if (child.model != null) Fact("Model", listOfNotNull(shortModelName(child.model), child.reasoningEffort?.let(::effortLabel)).joinToString(" · "), lines = 1)
                val ended = child.state == AgentTaskStatus.COMPLETED && child.result != null
                Fact(when {
                    ended -> "Result"
                    child.group == SubagentGroup.NEEDS_YOU -> "It asks"
                    child.group == SubagentGroup.ENDED -> "How it ended"
                    else -> "Now"
                }, if (ended) child.result!! else child.line(System.currentTimeMillis()), lines = Int.MAX_VALUE)
                if (child.state == AgentTaskStatus.UNKNOWN && child.repeatable) {
                    Text("Part of the work may be done. Look at its chat before you start it again.", style = MikeType.caption, color = MikeColors.needs)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    child.sessionId?.let { chat ->
                        FilledTonalButton(onClick = { actions.onCloseSubagents(); actions.onSelectSession(chat) }) {
                            Text(if (child.group == SubagentGroup.NEEDS_YOU) "Answer in its chat" else "Open chat")
                        }
                        if (child.live) OutlinedButton(onClick = { actions.stopSubagent(child) },
                            modifier = Modifier.semantics { contentDescription = "Stop subagent: ${child.title}" }) { Text("Stop") }
                        if (child.onPhone && child.terminal) OutlinedButton(onClick = {
                            actions.onCloseSubagents(); actions.onSelectSession(chat); actions.onOpenWorkspaceFiles()
                        }) { Text("Files") }
                    }
                    if (child.repeatable && child.continuesAt == null) OutlinedButton(onClick = { actions.onRepeatSubagent(child.id) }) { Text("Start again") }
                }
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String, lines: Int) {
    if (value.isBlank()) return
    Column {
        Text(label, style = MikeType.caption, color = MikeColors.text3)
        SelectionContainer(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
            Text(value, style = MikeType.bodyLg, color = MikeColors.text, maxLines = lines, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** The way in from the chat list: there while something works or waits, and for a day after the last one ended. */
@Composable
internal fun SubagentsLink(state: AgentUiState, onOpen: () -> Unit) {
    val items = state.childAgents
    val needs = items.any { it.group == SubagentGroup.NEEDS_YOU }
    Surface(onClick = onOpen, shape = MikeShapes.large, color = MikeColors.surface, contentColor = MikeColors.text,
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp)) {
        Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AccountTree, null, Modifier.size(20.dp), tint = if (needs) MikeColors.needs else MikeColors.text2)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Subagents", style = MikeType.bodyLg)
                val live = items.filter { it.live }
                Text(if (live.isEmpty()) "None at work" else subagentSummary(live), style = MikeType.caption,
                    color = if (needs) MikeColors.needs else MikeColors.text2)
            }
        }
    }
}

internal fun subagentsLinkShown(items: List<ChildAgentItem>, now: Long): Boolean =
    items.any { it.live || now - (it.endedAt ?: it.createdAt) < 24 * 3_600_000L }
