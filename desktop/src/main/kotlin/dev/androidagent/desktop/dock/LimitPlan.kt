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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.DialogKind
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.Checkbox
import dev.androidagent.desktop.components.DialogAction
import dev.androidagent.desktop.components.DialogFrame
import dev.androidagent.desktop.components.DialogText
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.Engine
import dev.androidagent.node.LimitOptionView
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.SaveLimitPlan
import dev.androidagent.node.SwitchTarget
import dev.androidagent.uilogic.LimitWords

/** What [chatId] does when it hits a usage limit, set before it happens or for the next time. */
data class LimitPlanDialog(override val chatId: String) : DialogKind

/** Whether [chat] moves or waits by itself at a limit. */
internal fun LimitPlanView?.active(): Boolean = this != null && (continueAtReset || switchTo.isNotEmpty())

/** `Codex · work`: an option by its engine and its account. */
internal fun optionName(option: LimitOptionView): String =
    listOfNotNull(engineName(option.target.engine), option.account?.let { Bidi.ltr(it, false) }).joinToString(" · ")

/** The options a plan can name: every one but the chat's own, on an engine this build knows. */
internal fun planChoices(options: List<LimitOptionView>): List<LimitOptionView> =
    options.filter { !it.current && (it.target.engine == Engine.CODEX || it.target.engine == Engine.CLAUDE) }

/**
 * The limit plan of one chat, the phone's `LimitPlanSheet` as a dialog: the accounts and engines to
 * move to, in order, and whether to wait for the reset. Nothing is sent before Save (`SaveLimitPlan`);
 * Save with nothing chosen turns the plan off, as `Turn off` does.
 */
@Composable
internal fun LimitPlanAsk(chatId: String, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val words = LocalStrings.current.dock
    val core = LocalStrings.current.core
    val colors = LocalMikeColors.current
    val flow = remember(chatId) { client.chat(chatId) }
    val chat by flow.collectAsState()
    val limit = chat?.limit
    val formats = remember(env.zone) { Formats(env.zone) }
    val now = env.clock()
    val choices = planChoices(limit?.options.orEmpty())
    val picked = remember(chatId, limit?.plan) { mutableStateListOf<SwitchTarget>().apply { addAll(limit?.plan?.switchTo.orEmpty()) } }
    var waits by remember(chatId, limit?.plan) { mutableStateOf(limit?.plan?.continueAtReset == true) }
    // An account that was signed out meanwhile is not offered, so it is not saved either.
    val chosen = picked.filter { target -> choices.any { it.target == target } }
    fun close() {
        if ((ui.surface as? Surface.Dialog)?.kind == LimitPlanDialog(chatId)) ui.closeSurface()
    }
    fun save(plan: LimitPlanView) {
        client.perform(SaveLimitPlan(env.newId(), chatId, plan))
        close()
    }
    fun move(target: SwitchTarget, by: Int) {
        val next = chosen.toMutableList()
        val at = next.indexOf(target)
        next.add(at + by, next.removeAt(at))
        picked.clear()
        picked.addAll(next)
    }
    DialogFrame(
        title = LimitWords.TITLE,
        onDismiss = ::close,
        primary = DialogAction(words.save, { save(LimitPlanView(waits, chosen)) }, enabled = chat != null),
        secondary = DialogAction(core.cancel, ::close),
        tag = DockTags.limitPlan,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            DialogText(LimitWords.NOTHING_TWICE)
            limit?.options?.firstOrNull { it.current }?.let {
                Text(words.nowOn(optionName(it)), style = MikeType.caption, color = colors.text3)
            }
            Text(LimitWords.MOVE_TO, style = MikeType.listTitle, color = colors.text)
            if (choices.isEmpty()) DialogText(LimitWords.NOWHERE)
            // The chosen ones in their order, then the rest as the node lists them.
            val ordered = chosen.mapNotNull { target -> choices.firstOrNull { it.target == target } } + choices.filter { it.target !in chosen }
            for (option in ordered) key(option.target) {
                val place = chosen.indexOf(option.target)
                val name = optionName(option)
                val freeAt = option.freeAt?.takeIf { it > now }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
                    Checkbox(
                        place >= 0, { on -> if (on) picked.add(option.target) else picked.remove(option.target) },
                        if (place >= 0) "${place + 1}. $name" else name,
                        Modifier.weight(1f).testTag(DockTags.limitPlanOption(option.target.engine.name, option.target.accountId)),
                    )
                    Text(
                        freeAt?.let { words.freeAt(formats.resetTime(it, now)) } ?: LimitWords.HAS_USAGE,
                        style = MikeType.caption, color = if (freeAt == null) colors.text3 else colors.needs, maxLines = 1,
                    )
                    if (chosen.size > 1) {
                        IconButton(MikeIcons.collapse, words.moveUp(name), { move(option.target, -1) }, enabled = place > 0, size = MikeDimens.buttonSmall)
                        IconButton(MikeIcons.expand, words.moveDown(name), { move(option.target, 1) }, enabled = place >= 0 && place < chosen.lastIndex, size = MikeDimens.buttonSmall)
                    }
                }
            }
            Checkbox(waits, { waits = it }, LimitWords.WAIT, Modifier.testTag(DockTags.limitPlanWait))
            DialogText(if (chosen.isEmpty()) words.waitAlone else LimitWords.WAIT_AFTER)
            if (chosen.any { it.engine != chat?.selection?.engine }) DialogText(LimitWords.TOLD_FIRST)
            if (limit?.plan.active()) QuietButton(LimitWords.TURN_OFF, { save(LimitPlanView()) }, Modifier.testTag(DockTags.limitPlanOff))
        }
    }
}
