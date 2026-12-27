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

package dev.androidagent.desktop.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.Engine
import dev.androidagent.node.Intent
import dev.androidagent.node.LimitOptionView
import dev.androidagent.node.LimitStage
import dev.androidagent.node.LimitStopView
import dev.androidagent.node.NodeState
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.uilogic.LimitWords
import kotlinx.coroutines.delay

private const val RESET_CHECK_MILLIS = 60_000L
private const val MINUTES_PER_HOUR = 60L
private const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR
private const val MINUTES_PER_WEEK = 7 * MINUTES_PER_DAY

/**
 * The limit card (DESIGN §8, mockup 14). Stopped: `Codex 5-hour limit reached. Resets at 14:20.`,
 * a close (`DismissLimit`), and one row per way on the node offers: the chat's own account waits
 * for the reset (`ContinueAtReset`), another Codex account or Claude continues now
 * (`SwitchAfterLimit`). An option on an engine this build does not offer (ruling 12) is left out.
 * Both stages that can wait also go on at once (`ContinueAfterLimit`) and open the plan for the next
 * limit ([LimitPlanDialog]). Waiting: `Continues at 14:20` with `Don't wait` (`CancelLimitWait`). Switching and continuing:
 * one line with a spinner and no button. A stage this build does not know: one neutral line.
 * Once the reset has passed the card says so, and offers to go on instead of to wait.
 * Every time is the node's, drawn on `AppEnvironment.clock` and `zone`.
 */
@Composable
internal fun LimitCardView(stop: LimitStopView, dock: DockScope) {
    val strings = LocalStrings.current
    val words = strings.dock
    val colors = LocalMikeColors.current
    val chat = dock.chat
    val limit = chat.limit ?: return
    val node by dock.client.state.collectAsState()
    val formats = remember(dock.env.zone) { Formats(dock.env.zone) }
    val now = rememberNow(stop.resetsAt, dock.env.clock)
    val sender = rememberSender(dock.client, limit)
    fun send(intent: Intent) = sender.send(intent)
    DockCard(DockTags.limitCard, CardTone.PLAIN) {
        when (stop.stage) {
            LimitStage.STOPPED -> {
                Heading(MikeIcons.clock, stoppedTitle(stop, node, formats, now, words)) {
                    IconButton(MikeIcons.close, words.closeLimit, { send(DismissLimit(dock.client.newId(), chat.chatId)) }, Modifier.testTag(DockTags.limitClose), enabled = !sender.busy, size = MikeDimens.buttonSmall)
                }
                Column(verticalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText)) {
                    limit.options.forEachIndexed { i, option ->
                        val shown = optionLook(option, stop, formats, now, words) ?: return@forEachIndexed
                        LimitOption(shown, enabled = !sender.busy && shown.free, tag = DockTags.limitOption(i)) {
                            send(
                                if (shown.waits) ContinueAtReset(dock.client.newId(), chat.chatId)
                                else SwitchAfterLimit(dock.client.newId(), chat.chatId, option.target),
                            )
                        }
                    }
                }
                WaysOn(if (stop.resetPassed(now)) LimitWords.CONTINUE_NOW else LimitWords.TRY_NOW, limit.plan.active(), !sender.busy, { send(ContinueAfterLimit(dock.client.newId(), chat.chatId)) }) {
                    dock.ui.open(Surface.Dialog(LimitPlanDialog(chat.chatId)))
                }
            }
            LimitStage.WAITING -> {
                val title = stop.continueAt?.let { words.continuesAt(formats.resetTime(it, now)) } ?: words.waitsForReset
                Heading(MikeIcons.clock, title) {
                    IconButton(MikeIcons.close, words.closeLimit, { send(DismissLimit(dock.client.newId(), chat.chatId)) }, Modifier.testTag(DockTags.limitClose), enabled = !sender.busy, size = MikeDimens.buttonSmall)
                }
                WaysOn(LimitWords.CONTINUE_NOW, limit.plan.active(), !sender.busy, { send(ContinueAfterLimit(dock.client.newId(), chat.chatId)) }, first = {
                    SecondaryButton(words.dontWait, { send(CancelLimitWait(dock.client.newId(), chat.chatId)) }, Modifier.testTag(DockTags.dontWait), enabled = !sender.busy)
                }) {
                    dock.ui.open(Surface.Dialog(LimitPlanDialog(chat.chatId)))
                }
            }
            LimitStage.SWITCHING, LimitStage.CONTINUING -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                    StatusGlyph(ChatStatus.WORKING)
                    Text(
                        if (stop.stage == LimitStage.SWITCHING) words.switching else words.continuing,
                        style = cardHeading, color = colors.text, modifier = Modifier.testTag(DockTags.limitTitle),
                    )
                }
            }
            LimitStage.UNKNOWN -> {
                Heading(MikeIcons.info, words.limitUnknown, ink = colors.text2) {}
            }
        }
    }
}

/** The time now, read again at [resetsAt], so a card left open does not promise a reset that has passed. */
@Composable
private fun rememberNow(resetsAt: Long?, clock: () -> Long): Long {
    var now by remember(resetsAt) { mutableLongStateOf(clock()) }
    LaunchedEffect(resetsAt) {
        while (resetsAt != null && now < resetsAt) {
            delay((resetsAt - now).coerceAtMost(RESET_CHECK_MILLIS))
            now = clock()
        }
    }
    return now
}

private fun LimitStopView.resetPassed(now: Long): Boolean = resetsAt?.let { it <= now } == true

/** The last line of the card: go on at once ([now], `ContinueAfterLimit`), and the plan for the next limit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WaysOn(now: String, planned: Boolean, enabled: Boolean, onNow: () -> Unit, first: @Composable () -> Unit = {}, onPlan: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8), verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
        first()
        SecondaryButton(now, onNow, Modifier.testTag(DockTags.limitNow), enabled = enabled)
        QuietButton(LimitWords.openPlan(planned), onPlan, Modifier.testTag(DockTags.limitOpenPlan))
    }
}

/** The card's first line: an icon, [title], and [end] at the end edge. */
@Composable
private fun Heading(icon: ImageVector, title: String, ink: Color = LocalMikeColors.current.text, end: @Composable () -> Unit) {
    val colors = LocalMikeColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
        Icon(icon, contentDescription = null, tint = colors.needs, modifier = Modifier.size(MikeDimens.iconRow))
        Text(title, style = cardHeading, color = ink, modifier = Modifier.weight(1f).testTag(DockTags.limitTitle))
        end()
    }
}

/**
 * `Codex 5-hour limit reached. Resets at 14:20.` The window's length comes from the engine's
 * usage window that resets when the stop does; without one the sentence leaves it out.
 */
private fun stoppedTitle(stop: LimitStopView, node: NodeState, formats: Formats, now: Long, words: DockStrings): String {
    val engine = engineName(stop.target.engine)
    val window = node.engines.firstOrNull { it.kind == stop.target.engine }?.usage
        ?.firstOrNull { it.resetsAt != null && it.resetsAt == stop.resetsAt }?.windowMinutes
    val reached = when {
        window == MINUTES_PER_WEEK -> words.weeklyLimitReached(engine)
        window != null && window % MINUTES_PER_HOUR == 0L && window < MINUTES_PER_DAY -> words.limitReached(engine, (window / MINUTES_PER_HOUR).toInt())
        else -> words.limitReached(engine, 0)
    }
    val at = stop.resetsAt?.let { formats.resetTime(it, now) } ?: return reached
    return "$reached ${if (stop.resetPassed(now)) words.wasResetAt(at) else words.resetsAt(at)}"
}

/** The name of [engine] as the design writes it; another engine's name from the contract (ruling 12): Latin letters only, so it needs no direction mark. */
internal fun engineName(engine: Engine): String = when (engine) {
    Engine.CODEX -> "Codex"
    Engine.CLAUDE -> "Claude"
    Engine.ANTIGRAVITY, Engine.UNKNOWN -> engine.name.lowercase().replaceFirstChar { it.uppercase() }
}

/** What one option row says and does. */
private class OptionLook(val icon: ImageVector, val label: String, val note: String?, val waits: Boolean, val free: Boolean, val chosen: Boolean)

private fun optionLook(option: LimitOptionView, stop: LimitStopView, formats: Formats, now: Long, words: DockStrings): OptionLook? {
    val freeAt = option.freeAt?.takeIf { it > now }
    val waits = option.current || option.target == stop.target
    return when {
        // Nothing left to wait for: "Continue now" below is the way on.
        waits && stop.resetPassed(now) -> null
        waits -> OptionLook(
            MikeIcons.clock,
            (stop.resetsAt ?: option.freeAt)?.let { words.continueAt(formats.resetTime(it, now)) } ?: words.continueWhenItResets,
            words.yourMessageWaits, waits = true, free = true, chosen = true,
        )
        option.target.engine == Engine.CODEX -> OptionLook(
            MikeIcons.account, words.switchTo(option.account ?: option.target.accountId ?: engineName(Engine.CODEX)),
            freeAt?.let { words.freeAt(formats.resetTime(it, now)) }, waits = false, free = freeAt == null, chosen = false,
        )
        option.target.engine == Engine.CLAUDE -> OptionLook(
            MikeIcons.engines, words.useEngine(engineName(Engine.CLAUDE)),
            freeAt?.let { words.freeAt(formats.resetTime(it, now)) }, waits = false, free = freeAt == null, chosen = false,
        )
        else -> null
    }
}

/** One way on (mockup `.opt`; the waiting one `.opt.on`: `accent` border on `tint`). Off when its account has no usage now. */
@Composable
private fun LimitOption(look: OptionLook, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.optionRowRadius)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val ground = when {
        look.chosen -> colors.tint
        hovered && enabled -> colors.tint
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .focusRing(shape)
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .then(if (!enabled && look.note != null) Modifier.semantics { stateDescription = look.note } else Modifier)
            .testTag(tag)
            .background(ground, shape)
            .border(MikeDimens.border, if (look.chosen) colors.accent else colors.line, shape)
            .defaultMinSize(minHeight = MikeDimens.optionRow)
            .padding(horizontal = MikeDimens.optionRowPaddingHorizontal, vertical = MikeDimens.optionRowPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Icon(look.icon, contentDescription = null, tint = if (look.chosen) colors.accent else colors.text2, modifier = Modifier.size(MikeDimens.iconRow))
        Text(look.label, style = MikeType.body, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (look.note != null) {
            Text(look.note, style = MikeType.caption, color = colors.text3, maxLines = 1, textAlign = TextAlign.End)
        }
    }
}
