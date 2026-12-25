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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.SelectableArea
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind

/** Lines of a command or of a file list shown before `Show all` (DESIGN §5.5). */
internal const val FOLD_LINES = 12

/** The approval card's heading style (mockup `.card .ch`: 14/20 SemiBold). */
internal val cardHeading = MikeType.listTitle.copy(fontWeight = FontWeight.W600)

/**
 * The approval card (DESIGN §5.5, mockup 05-A): the kind's icon and heading; the node's summary;
 * for a command, the command exactly as it will run (mono, left to right, every hidden
 * character drawn visibly, folded after 12 lines with `Show all`) and its folder; for a file
 * change, the files; the engine's reason; for a tool, other and an unknown kind, the node's own
 * title too. Then `Deny` (N), `Allow for this chat` (S) only when the node offers it, `Allow` (Y),
 * and `Or type your answer below` when typed text answers it. The node offers ALLOW and DENY;
 * nothing else is drawn.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ApprovalCardView(card: ApprovalCard, dock: DockScope) {
    val strings = LocalStrings.current
    val words = strings.dock
    val colors = LocalMikeColors.current
    val chat = dock.chat
    val sender = rememberSender(dock.client, card)
    val forChat = ApprovalChoice.ALLOW_FOR_CHAT in card.choices
    fun answer(choice: ApprovalChoice): Boolean {
        dock.answer(card.id, sender, AnswerApproval(dock.client.newId(), chat.chatId, card.id, choice))
        return true
    }
    val keys = rememberCardKeys(card.id, dock.ui, dock.focus, dock.focusManager) { command ->
        when (command) {
            Command.ALLOW -> answer(ApprovalChoice.ALLOW)
            Command.DENY -> answer(ApprovalChoice.DENY)
            Command.ALLOW_FOR_CHAT -> if (forChat) answer(ApprovalChoice.ALLOW_FOR_CHAT) else true
            else -> false
        }
    }
    val chatTitle = DockText.plain(chat.summary?.title.orEmpty(), multiline = false, max = 200)
    val what = card.command?.let { DockText.exactText(it) } ?: DockText.plain(card.summary, multiline = false)
    var overflow by remember(card.id) { mutableStateOf(false) }
    DockCard(DockTags.approvalCard, CardTone.APPROVAL, keys = keys, focus = dock.focus, announce = words.approvalNeeded(chatTitle, what)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            Icon(kindIcon(card.kind), contentDescription = null, tint = colors.needs, modifier = Modifier.size(MikeDimens.iconRow))
            Text(heading(card.kind, words), style = cardHeading, color = colors.text, modifier = Modifier.testTag(DockTags.approvalHeader))
        }
        SelectableArea {
            Column(verticalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                if (card.kind != ApprovalKind.COMMAND && card.kind != ApprovalKind.FILE_CHANGE && card.kind != ApprovalKind.NETWORK) {
                    NodeLine(card.title, DockTags.approvalTitle, strong = true)
                }
                NodeLine(summaryBeside(card), DockTags.approvalSummary)
                card.command?.let { CommandBlock(it, folded = !dock.pane.showAllCard) { cut -> overflow = cut } }
                if (card.files.isNotEmpty()) FileList(card.files, folded = !dock.pane.showAllCard)
                card.workingFolder?.let { LabelledLine(words.inFolder, DockText.exact(it, colors.needs, colors.needsBg), DockTags.approvalFolder, mono = true) }
                card.targetDeviceName?.takeIf { it.isNotBlank() }?.let { target ->
                    LabelledLine(words.targetDevice, AnnotatedString(DockText.plain(target)), DockTags.approvalTarget, mono = false)
                }
                card.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                    LabelledLine(words.reason, AnnotatedString(DockText.plain(reason)), DockTags.approvalReason, mono = false)
                }
            }
        }
        val lines = foldedAway(card)
        if (overflow || lines > 0) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                QuietButton(
                    if (dock.pane.showAllCard) words.showLess else words.showAll,
                    onClick = { dock.pane.showAllCard = !dock.pane.showAllCard },
                    small = true,
                    modifier = Modifier.testTag(DockTags.showAll),
                )
                if (!dock.pane.showAllCard && lines > 0) Text(words.moreLines(lines), style = MikeType.caption, color = colors.text3)
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(top = MikeDimens.space4),
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val on = !sender.busy
            SecondaryButton(strings.core.deny, { answer(ApprovalChoice.DENY) }, Modifier.testTag(DockTags.approvalDeny), enabled = on, key = "N")
            if (forChat) {
                SecondaryButton(strings.core.allowForThisChat, { answer(ApprovalChoice.ALLOW_FOR_CHAT) }, Modifier.testTag(DockTags.approvalAllowForChat), enabled = on, key = "S")
            }
            PrimaryButton(strings.core.allow, { answer(ApprovalChoice.ALLOW) }, Modifier.testTag(DockTags.approvalAllow), enabled = on, key = "Y")
            if (chat.composer.answersRequest) {
                Spacer(Modifier.weight(1f))
                Text(
                    words.typeAnswerHint, style = MikeType.caption, color = colors.text3, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.CenterVertically).testTag(DockTags.answerHint),
                )
            }
        }
    }
}

/** How many lines `Show all` would add: of the command and of the file list. */
private fun foldedAway(card: ApprovalCard): Int {
    val command = card.command?.let { DockText.exactText(it).lines().size } ?: 0
    return (command - FOLD_LINES).coerceAtLeast(0) + (card.files.size - FOLD_LINES).coerceAtLeast(0)
}

private fun kindIcon(kind: ApprovalKind): ImageVector = when (kind) {
    ApprovalKind.COMMAND -> MikeIcons.terminal
    ApprovalKind.FILE_CHANGE -> MikeIcons.file
    ApprovalKind.NETWORK -> MikeIcons.web
    ApprovalKind.TOOL -> MikeIcons.tool
    ApprovalKind.OTHER, ApprovalKind.UNKNOWN -> MikeIcons.warning
}

private fun heading(kind: ApprovalKind, words: DockStrings): String = when (kind) {
    ApprovalKind.COMMAND -> words.approvalCommand
    ApprovalKind.FILE_CHANGE -> words.approvalFiles
    ApprovalKind.NETWORK -> words.approvalNetwork
    ApprovalKind.TOOL -> words.approvalTool
    ApprovalKind.OTHER, ApprovalKind.UNKNOWN -> words.approvalOther
}

/** A line of English text from the node: cleaned, left to right (constraints). */
@Composable
internal fun NodeLine(text: String, tag: String, strong: Boolean = false) {
    val colors = LocalMikeColors.current
    val clean = DockText.plain(text)
    if (clean.isBlank()) return
    Text(
        clean,
        style = (if (strong) MikeType.body.copy(fontWeight = FontWeight.W500) else MikeType.body).merge(ltrParagraph),
        color = if (strong) colors.text else colors.text2,
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

/**
 * The command as it will run (mockup `.cmd`): `sunken`, a `line` border, radius 10, mono 13/20,
 * always left to right and aligned left, wrapped, never cut with an ellipsis. Folded, it shows
 * its first 12 lines and at most 12 drawn lines; [onFolds] says, while folded, whether anything
 * is folded away (a single long line can wrap past 12 drawn lines too).
 */
@Composable
private fun CommandBlock(command: String, folded: Boolean, onFolds: (Boolean) -> Unit) {
    val colors = LocalMikeColors.current
    val shown = DockText.exact(command, colors.needs, colors.needsBg)
    val lines = shown.text.lines()
    val cut = folded && lines.size > FOLD_LINES
    val text = if (cut) shown.subSequence(0, lines.take(FOLD_LINES).sumOf { it.length + 1 } - 1) else shown
    val shape = RoundedCornerShape(MikeDimens.commandBlockRadius)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            text,
            style = MikeType.code.merge(ltrParagraph),
            color = colors.text,
            maxLines = if (folded) FOLD_LINES else Int.MAX_VALUE,
            overflow = TextOverflow.Clip,
            onTextLayout = { if (folded) onFolds(cut || it.hasVisualOverflow) },
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.sunken, shape)
                .border(MikeDimens.border, colors.line, shape)
                .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space8)
                .testTag(DockTags.approvalCommand),
        )
    }
}

/** The files of a file change, each on its own line with a file mark, left to right; folded after 12. */
@Composable
private fun FileList(files: List<String>, folded: Boolean) {
    val colors = LocalMikeColors.current
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
            (if (folded) files.take(FOLD_LINES) else files).forEachIndexed { i, path ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText)) {
                    Icon(MikeIcons.file, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
                    Text(
                        DockText.exact(path, colors.needs, colors.needsBg), style = MikeType.code.merge(ltrParagraph), color = colors.text,
                        modifier = Modifier.weight(1f).testTag(DockTags.approvalFile(i)),
                    )
                }
            }
        }
    }
}

/** A label from the strings in the window's direction, then a value from the node, left to right. */
@Composable
private fun LabelledLine(label: String, value: AnnotatedString, tag: String, mono: Boolean) {
    val colors = LocalMikeColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText)) {
        Text(label, style = MikeType.body, color = colors.text3)
        Text(
            value, style = (if (mono) MikeType.code else MikeType.body).merge(ltrParagraph), color = colors.text2,
            modifier = Modifier.weight(1f, fill = false).testTag(tag),
        )
    }
}

/**
 * The summary of [card] without the lines the card draws in a place of their own: the command, its folder, one file
 * and the reason. A line is left out only when its words are exactly those, so nothing goes unseen.
 */
internal fun summaryBeside(card: ApprovalCard): String {
    var text = "\n" + card.summary + "\n"
    val drawn = listOf("Command" to card.command, "In" to card.workingFolder, "File" to card.files.singleOrNull(), "Why" to card.reason)
    for ((label, value) in drawn) if (!value.isNullOrBlank()) text = text.replace("\n$label: $value\n", "\n")
    return text.trim('\n')
}
