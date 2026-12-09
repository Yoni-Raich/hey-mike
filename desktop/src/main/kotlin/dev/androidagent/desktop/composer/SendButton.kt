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

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyMap
import dev.androidagent.desktop.components.RoundButton
import dev.androidagent.desktop.components.RoundButtonStyle
import dev.androidagent.desktop.text.CoreStrings
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.node.Delivery

/** The label of the primary button: `Answer` while typed text answers a waiting card, else what [delivery] does. */
fun sendLabel(delivery: Delivery, answers: Boolean, core: CoreStrings, strings: ComposerStrings): String = when {
    answers -> strings.answer
    delivery == Delivery.STEER -> core.steer
    delivery == Delivery.QUEUE -> core.queue
    else -> core.send
}

/** Its icon: the bolt for Steer, list-plus for Queue (mirrored), the arrow up otherwise. */
fun sendIcon(delivery: Delivery, answers: Boolean): ImageVector = when {
    answers -> MikeIcons.send
    delivery == Delivery.STEER -> MikeIcons.steer
    delivery == Delivery.QUEUE -> MikeIcons.queue
    else -> MikeIcons.send
}

/**
 * The key a chord shows in a tooltip or a hint, as the key map names it (`Enter`, `Ctrl Enter`),
 * with the swap of `UiPrefs.sendWithCtrlEnter`: then Ctrl+Enter sends.
 */
fun sendKey(keyMap: KeyMap, ctrlEnterSends: Boolean): String =
    keyMap.chord(if (ctrlEnterSends) Command.SEND_OTHER else Command.SEND).text.replace('+', ' ')

/**
 * The round primary button of the composer (DESIGN §4.2): `primary` fill, its icon and label
 * following the delivery, the key in its tooltip; off (`disabled-fill`) while it cannot send,
 * with [reason] as its tooltip when there is one.
 */
@Composable
internal fun SendButton(
    label: String,
    icon: ImageVector,
    key: String,
    enabled: Boolean,
    reason: String?,
    paneIndex: Int,
    onClick: () -> Unit,
) {
    RoundButton(
        icon = icon,
        label = label,
        onClick = onClick,
        modifier = Modifier.testTag(ComposerTags.send(paneIndex)),
        enabled = enabled,
        key = key,
        reason = reason,
    )
}

/** Stop (`.round.out`): before the primary button while the chat runs; off while it stops. */
@Composable
internal fun StopButton(label: String, key: String, enabled: Boolean, reason: String?, paneIndex: Int, onClick: () -> Unit) {
    RoundButton(
        icon = MikeIcons.stop,
        label = label,
        onClick = onClick,
        modifier = Modifier.testTag(ComposerTags.stop(paneIndex)),
        style = RoundButtonStyle.OUTLINED,
        enabled = enabled,
        key = key,
        reason = reason,
    )
}
