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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.SelectableArea
import dev.androidagent.desktop.components.LazyScrollArea
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.control
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.messages.isStep
import dev.androidagent.desktop.messages.stepOf
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.MessageRole
import dev.androidagent.uilogic.ActivityStep
import dev.androidagent.uilogic.StepState

/**
 * One turn of a chat as the Activity tab lists it: the steps that followed
 * one user message, oldest first. [id] is that user message's id ("" before the first one);
 * [ask] is its first line, null when there is none.
 */
data class ActivityTurn(val id: String, val ask: String?, val steps: List<ChatMessageView>)

/**
 * The steps of a chat (ruling 11: Mike's tools and the engines' own steps), by turn, the newest turn first, each
 * turn's steps in the order they ran. A turn starts at a user message that did not join a running
 * turn (`steered`). A turn with no step is left out; so is every other role, a role no build knows
 * included.
 */
fun activityTurns(messages: List<ChatMessageView>): List<ActivityTurn> {
    val turns = mutableListOf<ActivityTurn>()
    var id = ""
    var ask: String? = null
    var steps = mutableListOf<ChatMessageView>()
    fun close() {
        if (steps.isNotEmpty()) turns += ActivityTurn(id, ask, steps)
    }
    for (message in messages) {
        if (isStep(message)) {
            steps += message
        } else if (message.role == MessageRole.USER && !message.steered) {
            close()
            steps = mutableListOf()
            id = message.id
            ask = firstLine(message.text).ifEmpty { null }
        }
    }
    close()
    return turns.reversed()
}

/** The most lines of a step's text drawn in its detail (DESIGN §4.3); Copy copies all of it. */
private const val MAX_LINES = 2_000

/**
 * The Activity tab (DESIGN §4.3, ruling 11): the chat's steps, newest turn first, one line each
 * (worded as in the chat, left to right, shortened in the middle). The selected step
 * (`ui.side.selectedStep`, which a message group may also set) opens below its row with its whole
 * text in the mono font, left to right in either window, selectable, with Copy; it is scrolled
 * into view when it is chosen. No chat or no step: `Nothing yet`.
 */
@Composable
internal fun ActivityTab(chat: ChatState?, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val turns = remember(chat?.messages) { activityTurns(chat?.messages.orEmpty()) }
    if (turns.isEmpty()) {
        EmptyNote(strings.side.nothingYet, modifier, tag = SideTags.activity)
        return
    }
    val selected = ui.side.selectedStep
    val list = rememberLazyListState()
    val keys = remember(turns) { turns.flatMap { turn -> listOfNotNull(turn.ask?.let { "turn:${turn.id}" }) + turn.steps.map { it.id } } }
    LaunchedEffect(selected, keys) {
        val index = keys.indexOf(selected ?: return@LaunchedEffect)
        if (index < 0) return@LaunchedEffect
        val info = list.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        val whole = item != null && item.offset >= info.viewportStartOffset && item.offset + item.size <= info.viewportEndOffset
        if (!whole) list.scrollToItem(index)
    }
    LazyScrollArea(
        modifier.testTag(SideTags.activity),
        state = list,
        contentPadding = PaddingValues(MikeDimens.space12),
    ) {
        turns.forEachIndexed { at, turn ->
            if (turn.ask != null) {
                item(key = "turn:${turn.id}") { TurnHeader(turn.ask, first = at == 0) }
            }
            items(turn.steps, key = { it.id }) { message ->
                val on = message.id == selected
                val step = stepOf(message, live = at == 0 && chat?.run?.active == true)
                Column {
                    StepRow(step, on) { ui.side.selectedStep = if (on) null else step.id }
                    if (on) {
                        val output = outputOf(message, step)
                        StepDetail(output) { AppActions(client, ui, env).copy(output) }
                    }
                }
            }
        }
    }
}

/** What a step's detail holds: an engine's step without the engine's own name for it, else the whole text. */
private fun outputOf(message: ChatMessageView, step: ActivityStep): String =
    if (message.role == MessageRole.REMOTE_ACTIVITY) step.detail.ifEmpty { step.label } else message.text

/** The first line of the user message a turn answers: `text-3`, one line, in its own direction. */
@Composable
private fun TurnHeader(ask: String, first: Boolean) {
    val colors = LocalMikeColors.current
    Text(
        Bidi.auto(ask),
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = MikeDimens.space8,
                end = MikeDimens.space8,
                top = if (first) 0.dp else MikeDimens.space12,
                bottom = MikeDimens.space4,
            ),
        style = MikeType.caption,
        color = colors.text3,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * One step (mockup `.sstep`): 30 high, radius 8, padding 8, 12.5/18 `text-2`; selected: the
 * `selected` fill and `text`; a failed step in `failed`, one still running in `working`; a state no
 * build knows is drawn as a finished one. Hover and press wash it; the keyboard reaches it.
 */
@Composable
private fun StepRow(step: ActivityStep, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.radius8)
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, base = if (selected) colors.selected else Color.Transparent)
    val ink = stepColor(step.state, selected, colors)
    Row(
        Modifier
            .testTag(SideTags.step(step.id))
            .fillMaxWidth()
            .height(MikeDimens.activityStep)
            .control(shape, enabled = true, Modifier.clickable(source, indication = null, role = Role.Button, onClick = onClick))
            .semantics { this.selected = selected }
            .background(wash, shape)
            .padding(horizontal = MikeDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiddleText(step.label, MikeType.note, ink, Modifier.weight(1f), ltr = true)
    }
}

private fun stepColor(state: StepState, selected: Boolean, colors: MikeColors): Color = when (state) {
    StepState.FAILED -> colors.failed
    StepState.RUNNING -> colors.working
    StepState.DONE, StepState.STOPPED -> if (selected) colors.text else colors.text2
}

/**
 * The selected step's detail (mockup `.det`): on the canvas, a `line` border, radius 12, padding
 * 12; `Output` over the whole text in a sunken mono box (`.out`, 12/18), left to right,
 * selectable; Copy under it.
 */
@Composable
private fun StepDetail(output: String, onCopy: () -> Unit) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val card = RoundedCornerShape(MikeDimens.radius12)
    val box = RoundedCornerShape(MikeDimens.commandBlockRadius)
    val lines = output.lines()
    val shown = if (lines.size > MAX_LINES) lines.takeLast(MAX_LINES).joinToString("\n") else output
    Column(
        Modifier
            .testTag(SideTags.stepDetail)
            .fillMaxWidth()
            .padding(top = MikeDimens.space4, bottom = MikeDimens.space8)
            .background(colors.canvas, card)
            .border(MikeDimens.border, colors.line, card)
            .padding(MikeDimens.space12),
    ) {
        Overline(strings.side.output, Modifier.padding(bottom = MikeDimens.space4))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                Modifier
                    .testTag(SideTags.stepOutput)
                    .fillMaxWidth()
                    .background(colors.sunken, box)
                    .border(MikeDimens.border, colors.line, box)
                    .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space8),
                contentAlignment = Alignment.TopStart,
            ) {
                SelectableArea {
                    Text(
                        Bidi.safe(shown),
                        modifier = Modifier.testTag(SideTags.stepText),
                        style = MikeType.codeSm.copy(textDirection = TextDirection.Ltr),
                        color = colors.text,
                    )
                }
            }
        }
        Row(Modifier.padding(top = MikeDimens.space8)) {
            SecondaryButton(strings.core.copy, onCopy, Modifier.testTag(SideTags.stepCopy), icon = MikeIcons.copy, small = true)
        }
    }
}
