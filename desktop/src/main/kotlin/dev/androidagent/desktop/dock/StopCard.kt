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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.components.DangerButton
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.CheckStop
import dev.androidagent.node.ForceStop

/**
 * The stop-not-confirmed card (DESIGN §5.4, mockup 14): `Stop not confirmed`, the sentence, then
 * `Check again` (`CheckStop`) and `Force end` (`ForceStop`), each sent once until the run changes
 * (or the node refuses it).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StopCardView(dock: DockScope) {
    val strings = LocalStrings.current
    val colors = LocalMikeColors.current
    val chat = dock.chat
    // One sender per button: a check that changes nothing leaves Force end free.
    val check = rememberSender(dock.client, chat.run)
    val force = remember(chat.run) { Sender(dock.client) }
    DockCard(DockTags.stopCard, CardTone.PLAIN) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            MikeIcon(MikeIcons.warning, contentDescription = null, tint = colors.needs, modifier = Modifier.size(MikeDimens.iconRow))
            Text(strings.core.stopNotConfirmed, style = cardHeading, color = colors.text)
        }
        Text(strings.dock.stopNotConfirmedBody, style = MikeType.body, color = colors.text2, modifier = Modifier.testTag(DockTags.stopText))
        FlowRow(
            Modifier.fillMaxWidth().padding(top = MikeDimens.space4),
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            PrimaryButton(
                strings.core.checkAgain, { check.send(CheckStop(dock.client.newId(), chat.chatId)) },
                Modifier.testTag(DockTags.checkAgain), enabled = !check.busy,
            )
            DangerButton(
                strings.dock.forceEnd, { force.send(ForceStop(dock.client.newId(), chat.chatId)) },
                Modifier.testTag(DockTags.forceEnd), enabled = !force.busy,
            )
        }
    }
}
