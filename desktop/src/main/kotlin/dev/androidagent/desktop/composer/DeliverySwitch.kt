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


package dev.androidagent.desktop.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.components.control
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.text.CoreStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.pulse.PulseIcon

/**
 * What the Steer / Queue switch and the primary button show, made from `ComposerState` only
 * (constraints: never from `RunView`), and the user's [ComposerModel.chosen].
 *
 * - [switch]: draw the switch. It shows when the choices hold both Steer and Queue, or when the
 *   node forces one ([forced]): then the other is drawn off.
 * - [primary]: what Enter sends. Never `UNKNOWN`; `AUTO` only when the node's own values are of
 *   no use (an unknown delivery), so the node chooses.
 * - [other]: what Ctrl+Enter sends once; null when there is no other choice.
 */
data class DeliveryView(
    val switch: Boolean,
    val steerEnabled: Boolean,
    val queueEnabled: Boolean,
    val primary: Delivery,
    val other: Delivery?,
    val forced: DeliveryForce?,
)

private val SENDABLE = setOf(Delivery.SEND, Delivery.STEER, Delivery.QUEUE)

/**
 * The [DeliveryView] of [composer]. With both choices, [chosen] wins when it is one of them,
 * else the preference: Steer when [steerByDefault] (`UiPrefs.enterSteers`), Queue otherwise.
 */
fun deliveryView(composer: ComposerState, chosen: Delivery?, steerByDefault: Boolean): DeliveryView {
    val choices = composer.choices
    if (Delivery.STEER in choices && Delivery.QUEUE in choices) {
        val primary = chosen?.takeIf { it == Delivery.STEER || it == Delivery.QUEUE }
            ?: if (steerByDefault) Delivery.STEER else Delivery.QUEUE
        return DeliveryView(
            switch = true, steerEnabled = true, queueEnabled = true, primary = primary,
            other = if (primary == Delivery.STEER) Delivery.QUEUE else Delivery.STEER, forced = null,
        )
    }
    val only = choices.singleOrNull()?.takeIf { it in SENDABLE }
        ?: composer.delivery.takeIf { it in SENDABLE && (choices.isEmpty() || it in choices) }
        ?: Delivery.AUTO
    val forced = composer.forced
    return DeliveryView(
        switch = forced != null,
        steerEnabled = only == Delivery.STEER,
        queueEnabled = only == Delivery.QUEUE,
        primary = only,
        other = null,
        forced = forced,
    )
}

/** The words beside the switch: why the node forces one choice, else what the chosen one does. */
fun deliveryNote(view: DeliveryView, core: CoreStrings, strings: ComposerStrings): String? = when (view.forced) {
    null -> when {
        !view.switch -> null
        view.primary == Delivery.STEER -> core.joinsTheRunningTurn
        else -> core.runsAfterThisTurn
    }
    DeliveryForce.ATTACHMENTS -> strings.filesGoInTheirOwnTurn
    DeliveryForce.RUN_STARTING -> strings.queuedUntilTheRunStarts
    DeliveryForce.ENGINE_CANNOT_STEER -> strings.engineCannotSteer
    DeliveryForce.STOPPING -> strings.steerOffWhileStopping
    DeliveryForce.UNKNOWN -> core.runsAfterThisTurn
}

/**
 * The segmented switch (mockup `.seg`): a `bubble` track, radius 12, 2 in; two choices 28 high,
 * radius 10, 12.5 Medium in `text-2`; the chosen one `primary` with `on-primary`; one that is
 * off in `text-faint`, with [note] (the reason) as its tooltip. Queue shows how many turns wait
 * ([queued]). A click on a choice that is on calls [onChoose].
 */
@Composable
internal fun DeliverySwitch(
    view: DeliveryView,
    queued: Int,
    note: String?,
    paneIndex: Int,
    onChoose: (Delivery) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val label = strings.composer.deliveryChoice
    Row(
        modifier
            .testTag(ComposerTags.switch(paneIndex))
            .semantics { contentDescription = label }
            .selectableGroup()
            .background(colors.bubble, RoundedCornerShape(MikeDimens.segmentRadius + MikeDimens.space2))
            .padding(MikeDimens.space2),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Choice(
            MikeIcons.steer, strings.core.steer, selected = view.primary == Delivery.STEER && view.steerEnabled,
            enabled = view.steerEnabled, reason = note.takeIf { !view.steerEnabled },
            tag = ComposerTags.steer(paneIndex), onClick = { onChoose(Delivery.STEER) },
        )
        Choice(
            MikeIcons.queue, if (queued > 0) strings.composer.queueCount(strings.core.queue, queued) else strings.core.queue,
            selected = view.primary == Delivery.QUEUE && view.queueEnabled,
            enabled = view.queueEnabled, reason = note.takeIf { !view.queueEnabled },
            tag = ComposerTags.queue(paneIndex), onClick = { onChoose(Delivery.QUEUE) },
        )
    }
}

@Composable
private fun Choice(
    icon: PulseIcon,
    text: String,
    selected: Boolean,
    enabled: Boolean,
    reason: String?,
    tag: String,
    onClick: () -> Unit,
) {
    val colors = LocalMikeColors.current
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(MikeDimens.segmentRadius)
    val wash by washColor(source, base = Color.Transparent)
    val ink = when {
        selected -> colors.onPrimary
        !enabled -> colors.textFaint
        else -> colors.text2
    }
    Row(
        Modifier
            .testTag(tag)
            .height(MikeDimens.segment)
            .control(
                shape, enabled,
                Modifier.selectable(selected, interactionSource = source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick),
                reason = reason,
            )
            .background(if (selected) colors.primary else wash, shape)
            .padding(horizontal = MikeDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        MikeIcon(icon, contentDescription = null, tint = ink, onFill = selected, modifier = Modifier.size(MikeDimens.iconRow))
        Text(text, style = MikeType.labelSm, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
