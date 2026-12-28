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

import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.onSizeChanged
import dev.androidagent.desktop.theme.LocalMessageTextSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.buildAnnotatedString
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.composer.startEdit
import dev.androidagent.desktop.composer.whyNoEdit
import dev.androidagent.desktop.side.sideScreen
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.node.ChatState
import dev.androidagent.node.ContinueInNewChat
import dev.androidagent.node.IntentResult
import dev.androidagent.uilogic.ChatWords
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.markdown.MarkdownText
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.FileRef
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.problems.Problems
import dev.androidagent.uilogic.plainText
import dev.androidagent.uilogic.rtlLineStarts
import dev.androidagent.uilogic.withRtlLines

/**
 * What a picture forces that the pointer would otherwise decide (ruling 4 keeps everything a
 * picture needs out of `remember`; hover and a scroll position are the pointer's): the message
 * whose hover actions show, the row the list starts scrolled to (0 is the end), and how many
 * messages arrived below. Null in the app.
 */
internal data class MessagesPreset(val actionsFor: String? = null, val scrolledTo: Int = 0, val unseen: Int = 0)

internal val LocalMessagesPreset = staticCompositionLocalOf<MessagesPreset?> { null }

/** A reply a Stop ended is drawn at this opacity (DESIGN: "dimmed"). */
private const val DIMMED = 0.7f

/** The find matches of one message: [ranges] of its text, the [current] one by index, -1 when it is elsewhere. */
internal data class Highlights(val ranges: List<IntRange> = emptyList(), val current: Int = -1)

/** One message row of the list, by its [Row.Message.kind]. */
@Composable
internal fun MessageView(row: Row.Message, client: NodeClient, env: AppEnvironment, highlights: Highlights, engine: String?, onPicture: (FileRef) -> Unit) {
    val message = row.message
    when (row.kind) {
        MessageKind.USER -> UserMessage(message, client, env, highlights, onPicture)
        MessageKind.REPLY, MessageKind.STREAMING, MessageKind.INTERRUPTED -> Reply(message, row.kind, env, highlights)
        MessageKind.FAILED -> FailedMessage(message, highlights, engine)
        MessageKind.EXPIRED -> ExpiredLine(message)
        MessageKind.NOTE -> NoteLine(plainText(message.text))
        MessageKind.ROLE_LINE -> RoleLine(message, highlights)
        MessageKind.PLAIN -> Paragraph(message.text, highlights, MikeType.bodyLg, LocalMikeColors.current.text)
    }
}

/**
 * The user bubble (DESIGN §4.2): `bubble` fill, radius 20, padding 12/16 (ruling 10), at the end
 * edge of the layout, at most 80 % of the column; its text in its own direction per line
 * (`withRtlLines`). Attachments above it, the `Steered` tag under it.
 */
@Composable
private fun UserMessage(message: ChatMessageView, client: NodeClient, env: AppEnvironment, highlights: Highlights, onPicture: (FileRef) -> Unit) {
    val colors = LocalMikeColors.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        if (message.attachments.isNotEmpty()) {
            DisableSelection { AttachmentChips(message.attachments, client, env, Modifier.fillMaxWidth(MikeDimens.bubbleMaxFraction).padding(bottom = MikeDimens.gapIconText), onPicture) }
        }
        if (message.text.isNotEmpty()) {
            val report = LocalBubbleWidth.current
            Box(Modifier.fillMaxWidth(MikeDimens.bubbleMaxFraction), contentAlignment = Alignment.TopEnd) {
                Text(
                    highlighted(message.text, highlights, rtlLines = true),
                    modifier = Modifier
                        .testTag(MessagesTags.bubble(message.id))
                        .onSizeChanged { if (message.attachments.isEmpty()) report(it.width) }
                        .background(colors.bubble, RoundedCornerShape(MikeDimens.bubbleRadius))
                        .padding(horizontal = MikeDimens.bubblePaddingHorizontal, vertical = MikeDimens.bubblePaddingVertical),
                    style = MikeType.forMessage(MikeType.bodyLg, LocalMessageTextSize.current),
                    color = colors.text,
                )
            }
        }
        if (message.steered) SteeredTag(Modifier.padding(top = MikeDimens.gapIconText).testTag(MessagesTags.steered(message.id)))
    }
}

/** `Steered` (mockup `.tag`): `working` on `working-bg`, radius 8. */
@Composable
private fun SteeredTag(modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    Row(
        modifier
            .background(colors.workingBg, RoundedCornerShape(MikeDimens.radius8))
            .padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        MikeIcon(MikeIcons.steer, contentDescription = null, tint = colors.working, modifier = Modifier.size(MikeDimens.iconChip))
        Text(LocalStrings.current.messages.steered, style = MikeType.keyCap, color = colors.working)
    }
}

/**
 * An assistant reply: no bubble, the column's full width, through the Markdown renderer
 * (`streaming` while it arrives). An interrupted one is dimmed, with `Interrupted` under it.
 */
@Composable
private fun Reply(message: ChatMessageView, kind: MessageKind, env: AppEnvironment, highlights: Highlights) {
    val colors = LocalMikeColors.current
    val interrupted = kind == MessageKind.INTERRUPTED
    Column(Modifier.fillMaxWidth()) {
        MarkdownText(
            message.text,
            streaming = kind == MessageKind.STREAMING,
            highlights = highlights.ranges,
            currentHighlight = highlights.current,
            onLink = { env.platform.openLink(it) },
            modifier = Modifier.fillMaxWidth().alpha(if (interrupted) DIMMED else 1f),
        )
        if (interrupted) {
            Row(
                Modifier.testTag(MessagesTags.interrupted(message.id)).padding(top = MikeDimens.space4),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
            ) {
                MikeIcon(MikeIcons.stop, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconChip))
                Text(LocalStrings.current.messages.interrupted, style = MikeType.caption, color = colors.text3)
            }
        }
    }
}

/** A message in the state ERROR or FAILED: a `failed` warning mark, the role's name when it has one, its text, and `Failed`. */
@Composable
private fun FailedMessage(message: ChatMessageView, highlights: Highlights, engine: String?) {
    val colors = LocalMikeColors.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
        MikeIcon(
            MikeIcons.warning, contentDescription = null, tint = colors.failed,
            modifier = Modifier.padding(top = MikeDimens.space2).size(MikeDimens.iconRow),
        )
        Column(Modifier.weight(1f)) {
            roleName(message.role)?.let { Text(it, style = MikeType.caption, color = colors.text3) }
            // The failure of a run says first, in Mike's words, what it was, as on the phone; the engine's own words follow.
            val title = remember(message, engine) { if (message.role == MessageRole.SYSTEM) Problems.ofRun(message.text, engine).title else null }
            if (title != null) Text(title, style = MikeType.body, color = colors.text2, modifier = Modifier.testTag(MessagesTags.failedMark(message.id)))
            Paragraph(message.text, highlights, if (title == null) MikeType.body else MikeType.caption, if (title == null) colors.text2 else colors.text3)
            if (title == null) Text(
                LocalStrings.current.core.failed, style = MikeType.caption, color = colors.failed,
                modifier = Modifier.testTag(MessagesTags.failedMark(message.id)),
            )
        }
    }
}

/** A `show_ui` panel that closed: its title and what became of it, in one quiet line. */
@Composable
private fun ExpiredLine(message: ChatMessageView) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current.messages
    val after = if (message.state == MessageState.EXPIRED_AFTER_TAPS) strings.expiredAfterTaps else strings.expired
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
        MikeIcon(MikeIcons.clock, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
        Text("${Bidi.auto(message.text)} · $after", style = MikeType.caption, color = colors.text3)
    }
}

/** A remote activity or a helper's message: a quiet line led by the role's name. */
@Composable
private fun RoleLine(message: ChatMessageView, highlights: Highlights) {
    val colors = LocalMikeColors.current
    val icon = if (message.role == MessageRole.SUBAGENT) MikeIcons.subagents else MikeIcons.computer
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
        MikeIcon(icon, contentDescription = null, tint = colors.text3, modifier = Modifier.padding(top = MikeDimens.space2).size(MikeDimens.iconRow))
        Column(Modifier.weight(1f)) {
            roleName(message.role)?.let { Text(it, style = MikeType.caption, color = colors.text3) }
            Paragraph(message.text, highlights, MikeType.body, colors.text2)
        }
    }
}

/** The role's name on a quiet line; none for a role that shows no name. */
@Composable
private fun roleName(role: String): String? = when (role) {
    MessageRole.SUBAGENT -> LocalStrings.current.messages.roleHelper
    else -> null
}

/**
 * A quiet paragraph in its own direction per line, with the find matches painted. Markdown marks
 * (ticks, stars) are taken away: these lines are not rendered as Markdown. When that changes the
 * text, the matches (counted in the text as sent) are not painted.
 */
@Composable
private fun Paragraph(text: String, highlights: Highlights, style: TextStyle, color: Color) {
    val plain = plainText(text)
    val shown = if (plain == text) highlights else Highlights()
    Text(highlighted(plain, shown, rtlLines = true), style = MikeType.forMessage(style, LocalMessageTextSize.current), color = color, modifier = Modifier.fillMaxWidth())
}

/**
 * [text] with each line that holds Hebrew or Arabic marked right to left ([rtlLines]), and the
 * find matches painted: every match on `needs-bg`, the current one on `needs` in `on-primary`.
 * The ranges count in [text]; the marks the line rule adds move them along. An isolate in the
 * text becomes an embedding (`Bidi.safe`, same length), so a click or a selection in it is safe.
 */
@Composable
internal fun highlighted(text: String, highlights: Highlights, rtlLines: Boolean): AnnotatedString {
    val colors = LocalMikeColors.current
    val shown = Bidi.safe(if (rtlLines) withRtlLines(text) else text)
    if (highlights.ranges.isEmpty()) return AnnotatedString(shown)
    val starts = if (rtlLines) rtlLineStarts(text) else emptyList()
    fun at(offset: Int) = offset + starts.count { it <= offset }
    return buildAnnotatedString {
        append(shown)
        highlights.ranges.forEachIndexed { i, range ->
            val style = if (i == highlights.current) SpanStyle(background = colors.needs, color = colors.onPrimary) else SpanStyle(background = colors.needsBg)
            val from = at(range.first).coerceIn(0, shown.length)
            val to = (at(range.last) + 1).coerceIn(from, shown.length)
            addStyle(style, from, to)
        }
    }
}

/** Told the width of the user's bubble in pixels, so the row can put its hover actions beside it. */
internal val LocalBubbleWidth = compositionLocalOf<(Int) -> Unit> { {} }

/** The messages whose hover actions are offered: what the user and the agent wrote. */
internal fun hasActions(kind: MessageKind): Boolean =
    kind == MessageKind.USER || kind == MessageKind.REPLY || kind == MessageKind.INTERRUPTED

/**
 * The hover actions of a message of the user, or of a whole answer whose last piece is [message]
 * (DESIGN §4.2): `Copy` (plain text), `Copy as Markdown` and `Quote in reply`, all of [text], on a
 * small [raised] bar or on the page itself. Quote puts the text, quoted,
 * at the end of the composer of [pane] and asks the composer for the focus; it never sends.
 * Then, as icons, `Edit and run again` on the user's own messages and `Continue in a new chat` on all.
 */
@Composable
internal fun HoverActions(message: ChatMessageView, text: String, chat: ChatState, pane: PaneModel, actions: AppActions, modifier: Modifier = Modifier, raised: Boolean = true) {
    val strings = LocalStrings.current
    Row(
        modifier
            .testTag(MessagesTags.actions(message.id))
            .then(if (raised) Modifier.raisedSurface(RoundedCornerShape(MikeDimens.radius8)).padding(MikeDimens.space2) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QuietButton(strings.core.copy, onClick = { actions.copy(plainText(text)) }, small = true, icon = MikeIcons.copy, modifier = Modifier.testTag(MessagesTags.copy(message.id)))
        QuietButton(strings.messages.copyAsMarkdown, onClick = { actions.copy(text) }, small = true, modifier = Modifier.testTag(MessagesTags.copyMarkdown(message.id)))
        QuietButton(
            strings.messages.quoteInReply,
            onClick = {
                val quoted = quoteInto(pane.composer.text, text)
                pane.composer = TextFieldValue(quoted, TextRange(quoted.length))
                pane.typed(actions.env.clock())
                actions.state.offer(Command.FOCUS_COMPOSER)
            },
            small = true,
            modifier = Modifier.testTag(MessagesTags.quote(message.id)),
        )
        if (message.role == MessageRole.USER) {
            val why = whyNoEdit(chat)
            IconButton(
                MikeIcons.edit, ChatWords.EDIT_EARLIER,
                onClick = {
                    startEdit(pane, message)
                    actions.state.offer(Command.FOCUS_COMPOSER)
                },
                modifier = Modifier.testTag(MessagesTags.editEarlier(message.id)),
                enabled = why == null && pane.editing?.sending != true, reason = why, size = MikeDimens.denseTarget,
            )
        }
        IconButton(
            MikeIcons.fork, ChatWords.CONTINUE_FROM, onClick = { continueInNewChat(message.id, pane, actions) },
            modifier = Modifier.testTag(MessagesTags.continueFrom(message.id)),
            enabled = pane.continuingFrom == null, size = MikeDimens.denseTarget,
        )
    }
}

/** Asks for a new chat that goes on from [messageId]; it opens when it is in the node's list, as every new chat does. */
private fun continueInNewChat(messageId: String, pane: PaneModel, actions: AppActions) {
    pane.continuingFrom = messageId
    actions.client.perform(ContinueInNewChat(actions.env.newId(), pane.chatId, messageId)) { result ->
        pane.continuingFrom = null
        if (result is IntentResult.Accepted) result.value?.let { actions.state.sideScreen.awaiting = it }
    }
}
