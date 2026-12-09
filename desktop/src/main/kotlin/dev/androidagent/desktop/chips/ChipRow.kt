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

package dev.androidagent.desktop.chips

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyMap
import dev.androidagent.desktop.components.Chip
import dev.androidagent.desktop.components.ChipTone
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.control
import dev.androidagent.desktop.components.overlayAnchor
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.desktop.text.CoreStrings
import dev.androidagent.node.ChatState
import dev.androidagent.node.Engine
import dev.androidagent.node.ModelSelection
import dev.androidagent.node.ModelView
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.SkillView
import dev.androidagent.node.TokenUsageView
import java.util.Locale
import kotlin.math.roundToInt

/** How full a chat's context is, for the context chip's colour (task B8: caution from 80 %, failed from 95 %). */
enum class ContextLevel { CALM, CAUTION, FULL }

/** The share of the context window the model read on its latest call, 0 to 100, rounded; null when either count is missing. */
fun contextPercent(usage: TokenUsageView?): Int? {
    val context = usage?.context ?: return null
    val window = usage.contextWindow?.takeIf { it > 0 } ?: return null
    return (context.coerceAtLeast(0) * 100.0 / window).roundToInt().coerceAtMost(100)
}

fun contextLevel(percent: Int): ContextLevel = when {
    percent >= 95 -> ContextLevel.FULL
    percent >= 80 -> ContextLevel.CAUTION
    else -> ContextLevel.CALM
}

/** How the permission chip looks for [level]: full access in the caution colour with its own icon; a level this build does not know, neutral. */
data class PermissionLook(val tone: ChipTone, val icon: ImageVector)

fun permissionLook(level: PermissionLevel): PermissionLook = when (level) {
    PermissionLevel.FULL -> PermissionLook(ChipTone.FULL, MikeIcons.warning)
    PermissionLevel.ASK, PermissionLevel.UNKNOWN -> PermissionLook(ChipTone.NEUTRAL, MikeIcons.permission)
}

/** The words of [level] on the chip; a level this build does not know says so, plainly. */
fun permissionText(level: PermissionLevel, core: CoreStrings, strings: ChipsStrings): String = when (level) {
    PermissionLevel.ASK -> core.askFirst
    PermissionLevel.FULL -> core.fullAccess
    PermissionLevel.UNKNOWN -> strings.permissionUnknown
}

/** An engine's name. Only Codex and Claude are offered (ruling 12); another engine is still named. */
fun engineName(engine: Engine, strings: ChipsStrings): String = when (engine) {
    Engine.CODEX -> strings.codex
    Engine.CLAUDE -> strings.claude
    Engine.ANTIGRAVITY -> strings.antigravity
    Engine.UNKNOWN -> strings.otherEngine
}

/** The engines a menu offers (ruling 12), in this order. */
val offeredEngines: List<Engine> = listOf(Engine.CODEX, Engine.CLAUDE)

/** An effort value in words (`xhigh` is `Extra High`); a value this build does not know reads as it is, its words capitalised. */
fun effortLabel(value: String, strings: ChipsStrings): String = when (value.trim().lowercase(Locale.ROOT)) {
    "minimal" -> strings.effortMinimal
    "low" -> strings.effortLow
    "medium" -> strings.effortMedium
    "high" -> strings.effortHigh
    "xhigh", "x-high", "extra_high", "extra-high", "extra high" -> strings.effortExtraHigh
    else -> words(value)
}

/** A model as a menu row and the chip show it: the catalog's display name when it says more than the id, else the id in words (`gpt-5.5` is `GPT-5.5`). */
fun modelTitle(id: String, displayName: String? = null): String {
    displayName?.trim()?.takeIf { it.isNotEmpty() && !it.equals(id, ignoreCase = true) }?.let { return it }
    return if (id.startsWith("gpt-")) "GPT-" + words(id.removePrefix("gpt-")) else words(id)
}

private fun words(text: String): String =
    text.trim().split('-', '_', ' ').filter { it.isNotEmpty() }.joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

/** The catalog entry of [model] on [engine], if the catalog has it. */
fun ModelSelection.find(engine: Engine, model: String?): ModelView? =
    model?.let { id -> catalog.firstOrNull { it.engine == engine && it.id == id } }

/** The effort a turn runs at: the chosen one, else the model's own (the phone's `effectiveEffort`). */
fun effectiveEffort(model: ModelView?, chosen: String?): String? {
    model ?: return chosen
    val offered = model.efforts.map { it.value }
    return chosen?.takeIf { it in offered } ?: model.defaultEffort?.takeIf { it in offered }
}

/**
 * The model chip's words (DESIGN §4.2, §5.7): `Codex fast · Medium`; the engine's name when the
 * model is the engine's default; with a pick waiting, `→ Claude · Claude standard` (an arrow
 * toward the end edge, `←` in Hebrew).
 */
fun modelChipText(selection: ModelSelection, strings: ChipsStrings): String {
    val pending = selection.pending
    if (pending != null) {
        val model = selection.find(pending.engine, pending.model)
        val name = pending.model?.let { modelTitle(it, model?.displayName) }
        val text = when {
            pending.engine != selection.engine && name != null -> engineName(pending.engine, strings) + " · " + name
            pending.engine != selection.engine -> engineName(pending.engine, strings)
            name != null -> name + (effectiveEffort(model, pending.effort)?.let { " · " + effortLabel(it, strings) } ?: "")
            else -> engineName(pending.engine, strings)
        }
        return strings.pendingPick(text)
    }
    val model = selection.find(selection.engine, selection.model)
    val name = selection.model?.let { modelTitle(it, model?.displayName) } ?: engineName(selection.engine, strings)
    val effort = effectiveEffort(model, selection.effort)
    return if (effort != null) name + " · " + effortLabel(effort, strings) else name
}

/** A key's chord as the design writes it beside a control (`Ctrl Shift P`). */
internal fun KeyMap.shown(command: Command): String = chord(command).text.replace('+', ' ')

/**
 * The row of chips under the composer (DESIGN §4.2, mockups 01 and 07): the picked skill, the
 * model chip, the permission chip, Plan, the context chip, `/ Skills`; 28 high, 8 apart, wrapping
 * when narrow. Each chip that opens a menu is that menu's overlay anchor and shows it open
 * (`tint`). Plan is off when `canPlan` is false and `/ Skills` when `canSubmit` is false: each
 * chip by its own flag of `chat.composer`, nothing else.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChipRow(
    chat: ChatState,
    paneIndex: Int,
    openMenu: OpenMenu?,
    skill: SkillView?,
    skillName: String?,
    contextTooltip: String?,
    blockedReason: String?,
    onModel: () -> Unit,
    onPermission: () -> Unit,
    onPlan: () -> Unit,
    onSkills: () -> Unit,
    onRemoveSkill: () -> Unit,
    strings: ChipsStrings,
    core: CoreStrings,
    modifier: Modifier = Modifier,
) {
    val composer = chat.composer
    FlowRow(
        modifier.testTag(ChipsTags.chips(paneIndex)),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        if (skillName != null) {
            SkillChip(skill?.label ?: skillName, paneIndex, onRemoveSkill, strings)
        }
        val modelText = modelChipText(chat.selection, strings)
        Chip(
            text = modelText,
            onClick = onModel,
            modifier = Modifier
                .overlayAnchor(ChipsTags.modelChip(paneIndex))
                .semantics { contentDescription = strings.modelAndEffort },
            selected = openMenu == OpenMenu.MODEL,
            trailing = MikeIcons.expand,
        )
        val look = permissionLook(chat.permission)
        Chip(
            text = permissionText(chat.permission, core, strings),
            onClick = onPermission,
            modifier = Modifier
                .overlayAnchor(ChipsTags.permissionChip(paneIndex))
                .semantics { contentDescription = strings.permission },
            leading = look.icon,
            selected = openMenu == OpenMenu.PERMISSION,
            trailing = MikeIcons.expand,
            tone = look.tone,
        )
        Chip(
            text = strings.plan,
            onClick = onPlan,
            modifier = Modifier
                .testTag(ChipsTags.planChip(paneIndex))
                .semantics { stateDescription = if (chat.planMode) strings.planModeOn else strings.planModeOff },
            tone = if (chat.planMode) ChipTone.ACCENT else ChipTone.NEUTRAL,
            leading = if (chat.planMode) MikeIcons.check else null,
            enabled = composer.canPlan,
            reason = strings.planNotHere,
        )
        val percent = contextPercent(chat.usage)
        if (percent != null && contextTooltip != null) {
            ContextChip(percent, contextTooltip, paneIndex, strings)
        }
        Chip(
            text = strings.skillsChip,
            onClick = onSkills,
            modifier = Modifier
                .overlayAnchor(ChipsTags.skillsChip(paneIndex))
                .semantics { contentDescription = strings.skillsAndCommands },
            selected = openMenu == OpenMenu.SLASH,
            enabled = composer.canSubmit,
            reason = blockedReason,
        )
    }
}

/** Which of this pane's menus is open, for the chip that shows it open. */
internal enum class OpenMenu { MODEL, PERMISSION, SLASH }

/** The picked skill (DESIGN §4.2: "a chip in the field's row"): accent outline, its label, and a ✕ that takes it off. */
@Composable
private fun SkillChip(label: String, paneIndex: Int, onRemove: () -> Unit, strings: ChipsStrings) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.filterChipRadius)
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, base = Color.Transparent)
    Row(
        Modifier
            .testTag(ChipsTags.skillChip(paneIndex))
            .height(MikeDimens.chip)
            .semantics { contentDescription = strings.skillChip(label) }
            .border(MikeDimens.border, colors.accent, shape)
            .padding(start = MikeDimens.buttonSmallPadding, end = MikeDimens.space4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        Icon(MikeIcons.thought, contentDescription = null, tint = colors.accent, modifier = Modifier.size(MikeDimens.iconChip))
        Label(label, MikeType.labelSm, colors.accent)
        val round = MikeDimens.radiusFull
        Row(
            Modifier
                .testTag(ChipsTags.skillChipRemove(paneIndex))
                .size(MikeDimens.space20)
                .control(round, true, Modifier.clickable(source, indication = null, role = Role.Button, onClick = onRemove), tooltip = strings.removeSkill)
                .semantics { contentDescription = strings.removeSkill }
                .background(wash, round),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(MikeIcons.close, contentDescription = null, tint = colors.accent, modifier = Modifier.size(MikeDimens.iconChip))
        }
    }
}
