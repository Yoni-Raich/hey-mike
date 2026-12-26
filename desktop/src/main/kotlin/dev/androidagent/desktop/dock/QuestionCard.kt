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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.SelectableArea
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.QuestionCard

/** Options a digit can pick (1 to 9). Later options are drawn and clicked, with no key. */
private const val KEYED_OPTIONS = 9

/** The longest option drawn; an option is a choice, not a page. */
private const val OPTION_CHARS = 300

/**
 * The question card (DESIGN §5.6, mockup 05-B): the question, its direction from its own text;
 * the options numbered 1 to 9, each read in its own direction with its number on the side it
 * starts on, a click or the digit sending `AnswerQuestion` at once; `Other answer…` (O), which
 * moves the focus to the composer when typed text answers the question; `Skip` (K), which
 * declines it (the contract's null answer, always offered for a question); and the hint.
 */
@Composable
internal fun QuestionCardView(card: QuestionCard, dock: DockScope) {
    val words = LocalStrings.current.dock
    val colors = LocalMikeColors.current
    val chat = dock.chat
    val sender = rememberSender(dock.client, card)
    val typed = chat.composer.answersRequest
    fun answer(text: String?) {
        dock.answer(card.id, sender, AnswerQuestion(dock.client.newId(), chat.chatId, card.id, text))
    }
    lateinit var keys: CardKeys
    keys = rememberCardKeys(card.id, dock.ui, dock.focus, dock.focusManager) { command ->
        val digit = Command.options.indexOf(command)
        when {
            digit >= 0 -> {
                card.options.getOrNull(digit)?.let { answer(it) }
                true
            }
            command == Command.OTHER_ANSWER -> {
                if (typed) keys.toComposerAfter(Key.O)
                true
            }
            command == Command.SKIP -> {
                answer(null)
                true
            }
            else -> false
        }
    }
    val question = DockText.plain(card.question)
    val chatTitle = DockText.plain(chat.summary?.title.orEmpty(), multiline = false, max = 200)
    DockCard(DockTags.questionCard, CardTone.PLAIN, keys = keys, focus = dock.focus, announce = words.questionAsked(chatTitle, question)) {
        Text(words.question, style = MikeType.caption, color = colors.text2, modifier = Modifier.testTag(DockTags.questionHeading))
        SelectableArea {
            SideOf(question) {
                Text(question, style = MikeType.title.merge(paragraphOf(question)), color = colors.text, modifier = Modifier.testTag(DockTags.questionText))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText)) {
            card.options.forEachIndexed { i, option ->
                val shown = DockText.plain(option, multiline = false, max = OPTION_CHARS)
                OptionRow(
                    mark = (i + 1).toString(), text = shown, enabled = !sender.busy,
                    tag = DockTags.option(i + 1), markTag = DockTags.optionNumber(i + 1), textTag = DockTags.optionText(i + 1),
                    keyed = i < KEYED_OPTIONS,
                ) { answer(option) }
            }
            if (typed) {
                OptionRow(mark = "O", text = words.otherAnswer, enabled = true, tag = DockTags.otherAnswer, quiet = true) {
                    dock.focus.toComposer(dock.focusManager)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            QuietButton(words.skip, { answer(null) }, Modifier.testTag(DockTags.skip), enabled = !sender.busy, key = "K")
            Text(
                words.questionHint(card.options.size.coerceAtMost(KEYED_OPTIONS), typed),
                style = MikeType.caption.copy(textAlign = TextAlign.End), color = colors.text3, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).testTag(DockTags.questionHint),
            )
        }
    }
}

/**
 * One option (mockup `.opt`): 36 high at least, padding 6/10, radius 10, a `line` border, the
 * `tint` wash on hover; [mark] in a 20 box (`.num`), then [text]. The row is laid out in the
 * direction of its own text, so a Hebrew option has its number on the right.
 */
@Composable
private fun OptionRow(
    mark: String,
    text: String,
    enabled: Boolean,
    tag: String,
    markTag: String? = null,
    textTag: String? = null,
    keyed: Boolean = true,
    quiet: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.optionRowRadius)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    CompositionLocalProvider(LocalLayoutDirection provides directionOf(text)) {
        Row(
            Modifier
                .fillMaxWidth()
                .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
                .focusRing(shape)
                .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
                // Else a screen reader hears only the number.
                .semantics { contentDescription = "$mark. $text" }
                .testTag(tag)
                .background(if (hovered && enabled) colors.tint else Color.Transparent, shape)
                .border(MikeDimens.border, colors.line, shape)
                .defaultMinSize(minHeight = MikeDimens.optionRow)
                .padding(horizontal = MikeDimens.optionRowPaddingHorizontal, vertical = MikeDimens.optionRowPaddingVertical),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
        ) {
            val markShape = RoundedCornerShape(MikeDimens.radius6)
            Box(
                Modifier
                    .then(if (markTag != null) Modifier.testTag(markTag) else Modifier)
                    .size(MikeDimens.space20)
                    .border(MikeDimens.border, if (keyed) colors.lineStrong else Color.Transparent, markShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(mark, style = MikeType.keyCap.copy(fontWeight = FontWeight.W600, textAlign = TextAlign.Center), color = colors.text2)
            }
            Text(
                text,
                style = MikeType.body.merge(paragraphOf(text)),
                color = if (quiet) colors.text2 else colors.text,
                modifier = Modifier
                    .weight(1f)
                    .then(if (textTag != null) Modifier.testTag(textTag) else Modifier),
            )
        }
    }
}
