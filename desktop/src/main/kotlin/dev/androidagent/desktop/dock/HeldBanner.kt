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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.components.DangerButton
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.ResumeQueue

/**
 * The held banner (DESIGN §5.3, mockup 06-B): `needs-bg`, no border. `Stop held 2 messages.
 * Resume runs them in order.`, or the restart's sentence, or a neutral one for a reason this
 * build does not know; `Clear` and `Resume` (`ResumeQueue`). `Clear` asks first, in the banner
 * itself; `Remove` then sends one `CancelQueued` per item, in the queue's order.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HeldBannerView(items: List<QueuedItem>, dock: DockScope) {
    val strings = LocalStrings.current
    val words = strings.dock
    val colors = LocalMikeColors.current
    val chat = dock.chat
    val sender = rememberSender(dock.client, items)
    // Asking before Clear is only on the screen; it starts over when the queue changes. PaneModel has no
    // field for it (see the report), so a picture starts it through LocalHeldAsking.
    val startAsking = LocalHeldAsking.current
    var asking by remember(items) { mutableStateOf(startAsking) }
    val n = items.size
    val sentence = when (chat.queueHoldReason) {
        QueueHoldReason.STOPPED -> words.heldByStop(n)
        QueueHoldReason.RESTARTED -> words.heldByRestart(n)
        QueueHoldReason.UNKNOWN, null -> words.held(n)
    }
    DockCard(DockTags.held, CardTone.HELD) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            MikeIcon(MikeIcons.queue, contentDescription = null, tint = colors.needs, modifier = Modifier.size(MikeDimens.iconRow))
            Text(if (asking) words.clearQuestion(n) else sentence, style = cardHeading, color = colors.text,
                modifier = Modifier.testTag(if (asking) DockTags.clearQuestion else DockTags.heldText))
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8), verticalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            if (asking) {
                QuietButton(strings.core.cancel, { asking = false }, Modifier.testTag(DockTags.clearNo))
                DangerButton(words.remove, {
                    if (asking && !sender.busy) {
                        asking = false
                        // One intent per item, in order; the client performs them one after another.
                        items.forEach { item -> dock.client.perform(CancelQueued(dock.client.newId(), chat.chatId, item.id)) }
                    }
                }, Modifier.testTag(DockTags.clearYes), enabled = !sender.busy)
            } else {
                QuietButton(strings.core.clear, { asking = true }, Modifier.testTag(DockTags.clear), enabled = !sender.busy)
                PrimaryButton(strings.core.resume, { sender.send(ResumeQueue(dock.client.newId(), chat.chatId)) }, Modifier.testTag(DockTags.resume), enabled = !sender.busy)
            }
        }
    }
}

/** True draws the held banner already asking before Clear: for a picture, until `PaneModel` holds this state. */
internal val LocalHeldAsking = staticCompositionLocalOf { false }
