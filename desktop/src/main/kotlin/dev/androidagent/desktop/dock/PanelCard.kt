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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.PanelCard

/** The longest button label drawn. */
private const val LABEL_CHARS = 60

/**
 * The panel card (DESIGN §14.8, the text fallback): the panel's title and text, in their own
 * direction, and one button per panel button; the primary one is the filled button. Each sends
 * `AnswerPanel` with its id, once.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PanelCardView(card: PanelCard, dock: DockScope) {
    val colors = LocalMikeColors.current
    val chat = dock.chat
    val sender = rememberSender(dock.client, card)
    val keys = rememberCardKeys(card.id, dock.ui, dock.focus, dock.focusManager) { false }
    val title = DockText.plain(card.title, multiline = false, max = 200)
    val text = DockText.plain(card.text)
    DockCard(DockTags.panelCard, CardTone.PLAIN, keys = keys, focus = dock.focus) {
        if (title.isNotBlank()) {
            SideOf(title) {
                Text(title, style = cardHeading.merge(paragraphOf(title)), color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (text.isNotBlank()) {
            SideOf(text) {
                Text(text, style = MikeType.body.merge(paragraphOf(text)), color = colors.text2, modifier = Modifier.testTag(DockTags.panelText))
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(top = MikeDimens.space4),
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            for (button in card.buttons) {
                val label = DockText.plain(button.label, multiline = false, max = LABEL_CHARS)
                val send = { dock.answer(card.id, sender, AnswerPanel(dock.client.newId(), chat.chatId, card.id, button.id)) }
                if (button.primary) {
                    PrimaryButton(label, send, Modifier.testTag(DockTags.panelPrimary(button.id)), enabled = !sender.busy)
                } else {
                    SecondaryButton(label, send, Modifier.testTag(DockTags.panelButton(button.id)), enabled = !sender.busy)
                }
            }
        }
    }
}
