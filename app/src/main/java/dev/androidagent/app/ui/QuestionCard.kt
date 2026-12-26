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

package dev.androidagent.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import dev.androidagent.core.UserQuestion
import dev.androidagent.uilogic.ChatWords

/**
 * The one frame for whatever holds the run until the person acts: a question or an approval.
 *
 * Only [body] scrolls. The label, [action] and [footer] stay in view however long the words
 * are or however little room the keyboard leaves. The height has an end of its own because
 * voice mode gives it none.
 */
@Composable
internal fun NeedsYouCard(
    label: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MikeShapes.bubble,
        color = MikeColors.surface,
        contentColor = MikeColors.text,
        border = BorderStroke(1.dp, MikeColors.lineStrong),
    ) {
        Column(Modifier.heightIn(max = 420.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusDot(MikeColors.needs, size = 7.dp)
                Text(label, Modifier.weight(1f), style = MikeType.labelSm, color = MikeColors.needs, maxLines = 1, overflow = TextOverflow.Ellipsis)
                action?.invoke()
            }
            val scroll = rememberScrollState()
            Column(
                // Allow stays in view, so words that go on below must be seen to go on.
                Modifier.weight(1f, fill = false).fadeWhereMoreFollows(scroll).verticalScroll(scroll)
                    .padding(start = 16.dp, end = 16.dp, bottom = if (footer == null) 16.dp else 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = body,
            )
            footer?.invoke()
        }
    }
}

private val MoreFade = 40.dp

private fun Modifier.fadeWhereMoreFollows(scroll: ScrollState): Modifier = drawWithContent {
    drawContent()
    if (scroll.canScrollForward) {
        val top = size.height - MoreFade.toPx()
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, MikeColors.surface), top, size.height), Offset(0f, top))
    }
}

/**
 * What Mike asked with `ask_user`, pinned above the composer like an approval:
 * the chat list follows its newest message, and a card in it would scroll away.
 *
 * Each option is one tap. Free text is typed in the composer below, which says
 * so in its own hint. Skip tells Mike the user is not answering, so he does not
 * wait out the timeout.
 */
@Composable
internal fun QuestionCard(
    question: UserQuestion,
    onAnswer: (questionId: String, answer: String?) -> Unit,
    modifier: Modifier = Modifier,
    /** The subagent that asks, by its title; null for the chat itself. */
    from: String? = null,
) {
    NeedsYouCard(
        label = if (from == null) ChatWords.ASKING else "Subagent · $from",
        modifier = modifier,
        action = { TextButton(onClick = { onAnswer(question.id, null) }) { Text(ChatWords.SKIP, style = MikeType.label, color = MikeColors.text2) } },
    ) {
        // Blocks the run until answered, so a screen reader is interrupted, as for an approval.
        Text(
            question.question,
            style = MikeType.bodyLg,
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp).semantics { liveRegion = LiveRegionMode.Assertive },
        )
        question.options.forEach { option ->
            Surface(
                onClick = { onAnswer(question.id, option) },
                modifier = Modifier.fillMaxWidth(),
                shape = MikeShapes.medium,
                color = MikeColors.raised,
                contentColor = MikeColors.text,
                border = BorderStroke(1.dp, MikeColors.lineRaised),
            ) {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(option, Modifier.fillMaxWidth(), style = MikeType.bodyLg)
                }
            }
        }
    }
}
