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

package dev.androidagent.desktop.side

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.components.Choice
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.LazyScrollArea
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.SectionHeader
import dev.androidagent.desktop.components.SegmentedControl
import dev.androidagent.desktop.components.SelectableArea
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.components.control
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.pane.rememberNow
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.HelperView
import dev.androidagent.node.NodeState
import dev.androidagent.node.RepeatHelper

/** The most characters of a result shown in a row's detail; the whole of it is in the subagent's chat. */
private const val RESULT_SHOWN = 2_000

/**
 * The Subagents tab: every subagent of the chat, or of all chats, in groups (Needs you, Working,
 * Waiting, Ended). A row says its state, engine, folder, time and last step, and opens in place
 * with what it was asked, its result and what can be done: open or answer in its chat, stop, see
 * its files, start again. Stop is on the row too. The phone's overview shows the same.
 *
 * It starts on the chat's own when it has any, else on all; a choice made here holds for the window.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SubagentsTab(node: NodeState, chatId: String?, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val s = strings.side
    val colors = LocalMikeColors.current
    val screen = ui.sideScreen
    if (node.helpers.isEmpty()) {
        EmptyNote(s.noSubagents, modifier, tag = SideTags.subagents)
        return
    }
    val own = remember(node.helpers, chatId) { subagentsOf(chatId, node.helpers) }
    val all = screen.allSubagents ?: own.isEmpty()
    val shown = if (all) node.helpers else own
    val groups = remember(shown) { subagentGroups(shown) }
    val stops = shown.filter { it.stoppable }
    val chats = remember(node.chats) { node.chats.associateBy { it.id } }
    val formats = remember(env.zone) { Formats(env.zone) }
    Column(modifier.testTag(SideTags.subagents)) {
        // The button goes under the choice when the two do not fit side by side.
        FlowRow(
            Modifier.fillMaxWidth().padding(start = MikeDimens.space12, end = MikeDimens.space12, top = MikeDimens.space12),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            SegmentedControl(
                listOf(Choice(s.thisChat), Choice(s.allChats)),
                selected = if (all) 1 else 0,
                onSelect = { screen.allSubagents = it == 1 },
                tag = SideTags.subagentsScope,
            )
            if (stops.size > 1) {
                QuietButton(
                    s.stopAllWorking, { stops.forEach { it.stopIntent(env.newId())?.let(client::perform) } },
                    Modifier.testTag(SideTags.subagentsStopAll), icon = MikeIcons.stop, small = true,
                )
            }
        }
        Label(
            if (shown.isEmpty()) s.noneInThisChat else subagentSummary(shown, strings),
            MikeType.note, colors.text2,
            Modifier.padding(start = MikeDimens.space20, end = MikeDimens.space12, top = MikeDimens.space8).testTag(SideTags.subagentsSummary),
        )
        LazyScrollArea(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = MikeDimens.space12, end = MikeDimens.space12, bottom = MikeDimens.space12),
        ) {
            for ((group, rows) in groups) {
                item(key = group.name) {
                    SectionHeader(
                        when (group) {
                            SubagentGroup.NEEDS_YOU -> strings.core.needsYou
                            SubagentGroup.WORKING -> strings.core.working
                            SubagentGroup.WAITING -> s.waiting
                            SubagentGroup.ENDED -> s.ended
                        },
                        Modifier.padding(start = MikeDimens.space8, top = MikeDimens.space8),
                        color = if (group == SubagentGroup.NEEDS_YOU) colors.needs else null,
                        count = rows.size,
                    )
                }
                items(rows, key = { it.id }) { helper ->
                    val open = helper.id in screen.openSubagents
                    Column {
                        SubagentRow(
                            helper, helper.chatId?.let(chats::get), open, env, formats,
                            onStop = { helper.stopIntent(env.newId())?.let(client::perform) },
                        ) { if (open) screen.openSubagents -= helper.id else screen.openSubagents += helper.id }
                        if (open) {
                            SubagentDetail(
                                helper, helper.parentChatId?.let(chats::get), helper.chatId in chats, repeats = node.helpers.size,
                                onOpen = { helper.chatId?.let(ui::openChat) },
                                onStop = { helper.stopIntent(env.newId())?.let(client::perform) },
                                onFiles = {
                                    helper.chatId?.let {
                                        ui.openChat(it)
                                        screen.tabs[it] = SideTab.FILES
                                        ui.side.tab = SideTab.FILES
                                    }
                                },
                                onRepeat = { helper.parentChatId?.let { client.perform(RepeatHelper(env.newId(), it, helper.id)) } },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The time of [helper]'s turn. On its own, so the second that passes redraws this text and nothing else. */
@Composable
internal fun SubagentTime(helper: HelperView, env: AppEnvironment, formats: Formats) {
    val now = rememberNow(env, ticking = helper.counting)
    val time = subagentTime(helper, now, formats) ?: return
    Text(time, style = MikeType.caption, color = LocalMikeColors.current.text3, maxLines = 1)
}

/** The state in its colour, then the engine and the folder: one text, so it shortens at its end. */
@Composable
internal fun SubagentState(helper: HelperView, chat: ChatSummary?, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val colors = LocalMikeColors.current
    val rest = listOfNotNull(helper.engine?.let { engineName(it, strings) }, chat?.folder?.name?.let { Bidi.auto(it) })
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = subagentColor(helper, colors), fontWeight = FontWeight.SemiBold)) { append(subagentState(helper, strings)) }
            for (part in rest) append(" · $part")
        },
        modifier = modifier,
        style = MikeType.caption,
        color = colors.text3,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SubagentRow(
    helper: HelperView, chat: ChatSummary?, open: Boolean, env: AppEnvironment, formats: Formats, onStop: () -> Unit, onToggle: () -> Unit,
) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val shape = RoundedCornerShape(MikeDimens.radius8)
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, base = if (open) colors.selected else Color.Transparent)
    Row(
        Modifier
            .testTag(SideTags.helper(helper.id))
            .fillMaxWidth()
            .control(shape, enabled = true, Modifier.clickable(source, indication = null, role = Role.Button, onClick = onToggle))
            .semantics { stateDescription = if (open) strings.side.expanded else strings.side.collapsed }
            .background(wash, shape)
            .padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space8),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        // Its state is in words beside it.
        StatusGlyph(subagentGlyph(helper), Modifier.padding(top = MikeDimens.space2).clearAndSetSemantics { }, size = MikeDimens.iconRow)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MikeDimens.space2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                Label(helper.title, MikeType.label, colors.text, Modifier.weight(1f), maxLines = 2)
                SubagentTime(helper, env, formats)
            }
            SubagentState(helper, chat)
            subagentStep(helper, env.clock(), formats, strings)?.let { Label(it, MikeType.caption, colors.text2, maxLines = 2) }
        }
        if (helper.stoppable) {
            IconButton(
                MikeIcons.stop, strings.side.stopSubagent(Bidi.auto(helper.title)), onStop,
                Modifier.testTag(SideTags.helperStop(helper.id)), size = MikeDimens.buttonSmall,
            )
        }
    }
}

/** What it was asked, by whom, on which model, its result, and the actions. [repeats] changes when a new subagent is listed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubagentDetail(
    helper: HelperView, parent: ChatSummary?, hasChat: Boolean, repeats: Int,
    onOpen: () -> Unit, onStop: () -> Unit, onFiles: () -> Unit, onRepeat: () -> Unit,
) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.side
    val card = RoundedCornerShape(MikeDimens.radius12)
    Column(
        Modifier
            .testTag(SideTags.subagentDetail(helper.id))
            .fillMaxWidth()
            .padding(top = MikeDimens.space4, bottom = MikeDimens.space8)
            .background(colors.canvas, card)
            .border(MikeDimens.border, colors.line, card)
            .padding(MikeDimens.space12),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space12),
    ) {
        if (parent != null) Said(s.startedBy, parent.title)
        Said(s.task, helper.task)
        helper.model?.let { model -> Said(s.model, listOfNotNull(model, helper.effort?.let(s::effort)).joinToString(" · ")) }
        helper.result?.takeIf { it.isNotBlank() }?.let { Said(s.result, if (it.length > RESULT_SHOWN) it.take(RESULT_SHOWN) + "…" else it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8), verticalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            if (hasChat) {
                if (helper.group == SubagentGroup.NEEDS_YOU) {
                    PrimaryButton(s.answerInChat, onOpen, Modifier.testTag(SideTags.subagentOpen(helper.id)), small = true)
                } else {
                    SecondaryButton(s.openChat, onOpen, Modifier.testTag(SideTags.subagentOpen(helper.id)), small = true)
                }
            }
            if (helper.stoppable) SecondaryButton(strings.core.stop, onStop, icon = MikeIcons.stop, small = true)
            if (hasChat) SecondaryButton(strings.core.files, onFiles, Modifier.testTag(SideTags.subagentFiles(helper.id)), small = true)
            if (helper.repeatable && helper.continuesAt == null) {
                // Once: the button is back when the new one is listed, or after the node refused.
                var asked by remember(repeats) { mutableStateOf(false) }
                SecondaryButton(
                    s.startAgain, { asked = true; onRepeat() },
                    Modifier.testTag(SideTags.subagentRepeat(helper.id)).semantics { contentDescription = s.startAgain }, enabled = !asked, small = true,
                )
            }
        }
    }
}

/** A label over a text that can be selected. Each line takes its own direction, as a message does. */
@Composable
private fun Said(label: String, text: String) {
    Column {
        Overline(label, Modifier.padding(bottom = MikeDimens.space2))
        SelectableArea {
            Column { for (line in text.lines()) Text(Bidi.safe(line), Modifier.fillMaxWidth(), style = MikeType.note, color = LocalMikeColors.current.text) }
        }
    }
}
