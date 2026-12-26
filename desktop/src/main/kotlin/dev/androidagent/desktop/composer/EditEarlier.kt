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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.app.EditedMessage
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.chips.chipsModel
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.LimitStage
import dev.androidagent.uilogic.ChatWords

/** Why no earlier message of [chat] can be changed now, or null. The node checks the same again when the edit is sent. */
internal fun whyNoEdit(chat: ChatState): String? = when {
    chat.compactingSince != null -> ChatWords.EDIT_WHILE_COMPACTING
    chat.run.active -> ChatWords.EDIT_WHILE_WORKING
    chat.queued.isNotEmpty() -> ChatWords.EDIT_WHILE_QUEUED
    chat.limit?.stop?.let { it.stage != LimitStage.STOPPED } == true -> ChatWords.EDIT_WHILE_LIMITED
    chat.helpers.any { it.active } -> ChatWords.EDIT_WHILE_SUBAGENTS
    else -> null
}

/** "Edit and run again" on [message]: its words and files go into the composer. The chat does not change until it is sent. */
internal fun startEdit(pane: PaneModel, message: ChatMessageView) {
    if (pane.editing?.sending == true) return
    // Words put in are not typing: a message that begins with `/` opens no menu.
    chipsModel(pane).seenText = message.text
    pane.startEdit(EditedMessage(message.id, message.attachments), message.text)
}

/** Leaves the edit; what was in the composer before it is there again. Nothing happens once it was sent. */
internal fun cancelEdit(pane: PaneModel) {
    if (pane.editing?.sending == true) return
    endEdit(pane)
}

internal fun endEdit(pane: PaneModel) {
    chipsModel(pane).seenText = pane.draftText
    pane.endEdit()
}

/** The line over the field while an earlier message is edited: what sending does, and the way out. */
@Composable
internal fun EditingLine(edit: EditedMessage, paneIndex: Int, onCancel: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    Row(
        modifier.testTag(ComposerTags.editing(paneIndex)).fillMaxWidth().padding(bottom = MikeDimens.space8),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(ChatWords.EDITING, style = MikeType.label, color = colors.text)
            Text(ChatWords.EDITING_NOTE, style = MikeType.caption, color = colors.text2)
        }
        IconButton(
            MikeIcons.close, ChatWords.CANCEL_EDITING, onClick = onCancel,
            modifier = Modifier.testTag(ComposerTags.cancelEdit(paneIndex)), enabled = !edit.sending, key = "Esc", size = MikeDimens.denseTarget,
        )
    }
}
