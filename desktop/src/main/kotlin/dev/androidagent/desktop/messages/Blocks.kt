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


package dev.androidagent.desktop.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.components.Divider
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatState
import dev.androidagent.uilogic.ChatWords
import dev.androidagent.uilogic.intoDraft

/**
 * The error block of a failed turn (DESIGN §4.2, mockup 14 `.card.err`): `failed-bg`, radius
 * 12, what failed as its title, what Mike did and what to do next (`Details` unfolds the raw
 * text), then `Edit and send again` (the last user message's text back in the composer, only when
 * that message had no attachments; it never sends, because a step of the failed run may already have
 * happened), `Copy details` and `Details`. Whether Details is open is [PaneModel.expanded] (`details:<run>`), so a picture can open it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TurnFailedBlock(row: Row.TurnFailed, chat: ChatState, pane: PaneModel, actions: AppActions, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val detailsKey = "details:${row.runId ?: chat.chatId}"
    val open = detailsKey in pane.expanded
    Block(MessagesTags.turnFailed, row.problem.title, modifier) {
        val problem = row.problem
        Text(
            Bidi.safe(listOfNotNull(problem.said?.takeIf { it != problem.title }, problem.done, problem.next).joinToString("\n")),
            modifier = Modifier.testTag(MessagesTags.failureText).fillMaxWidth(),
            style = MikeType.body.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
            color = colors.text2,
        )
        if (open) Text(
            Bidi.safe(problem.detail),
            modifier = Modifier.testTag(MessagesTags.failureDetail).fillMaxWidth().padding(top = MikeDimens.space8),
            style = MikeType.code.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
            color = colors.text3,
        )
        FlowRow(
            Modifier.fillMaxWidth().padding(top = MikeDimens.space12),
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            row.useAgain?.let { text ->
                PrimaryButton(
                    ChatWords.USE_AGAIN,
                    onClick = {
                        val draft = intoDraft(pane.composer.text, text)
                        pane.composer = TextFieldValue(draft, TextRange(draft.length))
                        pane.typed(actions.env.clock())
                        actions.state.offer(Command.FOCUS_COMPOSER)
                    },
                    modifier = Modifier.testTag(MessagesTags.useAgain),
                    icon = MikeIcons.edit,
                )
            }
            SecondaryButton(
                strings.core.copyDetails, onClick = { actions.copy(row.problem.detail) },
                modifier = Modifier.testTag(MessagesTags.copyDetails), icon = MikeIcons.copy,
            )
            QuietButton(
                if (open) ChatWords.HIDE_DETAILS else ChatWords.DETAILS, onClick = { if (!pane.expanded.remove(detailsKey)) pane.expanded += detailsKey },
                modifier = Modifier.testTag(MessagesTags.details), icon = if (open) MikeIcons.collapse else MikeIcons.expand,
            )
        }
    }
}

/**
 * A run whose outcome is unknown (ruling 11, DESIGN §8): the same block, `Ended. The outcome of
 * the last step is unknown.`, what that means and what to check, and `Copy details`. Nothing offers to
 * run it again.
 */
@Composable
internal fun UncertainBlock(row: Row.Uncertain, actions: AppActions, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    Block(MessagesTags.uncertain, strings.messages.outcomeUnknown, modifier) {
        Text(
            Bidi.safe(listOfNotNull(row.problem.said, row.problem.done, row.problem.next).joinToString("\n")),
            modifier = Modifier.fillMaxWidth().padding(bottom = MikeDimens.space4),
            style = MikeType.body.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
            color = LocalMikeColors.current.text2,
        )
        SecondaryButton(
            strings.core.copyDetails, onClick = { actions.copy(row.details) },
            modifier = Modifier.testTag(MessagesTags.uncertainCopy), icon = MikeIcons.copy,
        )
    }
}

/** The block both share: `failed-bg`, radius 12, padding 14/16, a warning icon and the title in `failed`. */
@Composable
private fun Block(tag: String, title: String, modifier: Modifier, content: @Composable () -> Unit) {
    val colors = LocalMikeColors.current
    Column(
        modifier
            .testTag(tag)
            .fillMaxWidth()
            .background(colors.failedBg, RoundedCornerShape(MikeDimens.radius12))
            .padding(horizontal = MikeDimens.cardPaddingHorizontal, vertical = MikeDimens.cardPaddingVertical),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            MikeIcon(MikeIcons.warning, contentDescription = null, tint = colors.failed, modifier = Modifier.size(MikeDimens.iconRow))
            Text(title, style = MikeType.title.copy(fontSize = MikeType.body.fontSize, lineHeight = MikeType.body.lineHeight), color = colors.failed, modifier = Modifier.semantics { heading() })
        }
        content()
    }
}

/**
 * A quiet line between two rules (DESIGN §4.2, the phone's `CommandNote`): `caption` 12/16 in
 * `text-3`, centred, its own direction. Notes, system lines and the stopped note.
 */
@Composable
internal fun NoteLine(text: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
    ) {
        // The rules are weighted, so they are measured after the text and share what it leaves: the text sits in the middle.
        Box(Modifier.weight(1f)) { Divider() }
        Text(
            Bidi.safe(text),
            style = MikeType.caption.copy(textAlign = TextAlign.Center),
            color = colors.text3,
        )
        Box(Modifier.weight(1f)) { Divider() }
    }
}

/** The note after a stop (ruling 11): `Stopped by you. Steps that already ran are not undone.` No counts. */
@Composable
internal fun StoppedNote(modifier: Modifier = Modifier) {
    val core = LocalStrings.current.core
    NoteLine("${core.stoppedByYou} ${core.stepsAlreadyRanStay}", modifier.testTag(MessagesTags.stopped))
}
