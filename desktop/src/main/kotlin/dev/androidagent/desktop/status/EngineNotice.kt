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


package dev.androidagent.desktop.status

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.NodeState
import dev.androidagent.node.PickModel
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.SignIn
import dev.androidagent.node.StartSignIn

/** Why a chat's engine cannot run it now, as the notice draws it. */
internal sealed interface Notice {
    /** Signed out; [other] is the offered engine that is ready, for `Use … for this chat`. */
    data class SignedOut(val engine: Engine, val other: Engine?, val busy: Boolean) : Notice

    /** The runtime is being prepared: sending waits. */
    data class Preparing(val engine: Engine, val percent: Int?) : Notice

    /** The runtime is in ERROR; [message] is the node's, made one safe line. */
    data class RuntimeError(val engine: Engine, val message: String) : Notice

    data class NotInstalled(val engine: Engine) : Notice
    data class SigningIn(val engine: Engine) : Notice

    /** The sign-in ended in an error; [message] is the node's, made one safe line. */
    data class SignInFailed(val engine: Engine, val message: String, val busy: Boolean) : Notice

    /** A runtime stage or sign-in this build does not know: one neutral line. */
    data class Unknown(val engine: Engine) : Notice

    /** An engine the node knows but this build does not offer (ruling 12): its name only. */
    data class NotOffered(val name: String) : Notice

    /** An engine this build does not know at all. */
    data object UnknownEngine : Notice
}

/** The engine [chat]'s next message runs on: a pick that applies to the next message, else the chat's. */
internal fun nextEngine(chat: ChatState): Engine {
    val pending = chat.selection.pending
    return if (pending != null && !pending.waitsForIdle) pending.engine else chat.selection.engine
}

/** The notice [chat] needs, or null when its engine can run it (or the chat is not read yet). */
internal fun noticeFor(node: NodeState, chat: ChatState): Notice? {
    if (chat.gone || chat.loading) return null
    val kind = nextEngine(chat)
    val name = engineName(kind) ?: return Notice.UnknownEngine
    if (kind !in OFFERED_ENGINES) return Notice.NotOffered(name)
    val engine: EngineState = node.engines.firstOrNull { it.kind == kind } ?: return Notice.NotOffered(name)
    val runtime = engine.runtime
    when (runtime.stage) {
        RuntimeStage.ERROR -> return Notice.RuntimeError(kind, nodeLine(runtime.message))
        RuntimeStage.PREPARING -> return Notice.Preparing(kind, percentOf(runtime.progress))
        RuntimeStage.MISSING -> return Notice.NotInstalled(kind)
        RuntimeStage.UNKNOWN -> return Notice.Unknown(kind)
        RuntimeStage.READY, RuntimeStage.RUNNING -> Unit
    }
    return when (val signIn = engine.signIn) {
        is SignIn.SignedIn -> null
        SignIn.SignedOut -> {
            val other = OFFERED_ENGINES.firstOrNull { it != kind && node.engines.any { e -> e.kind == it && e.ready } }
            Notice.SignedOut(kind, other, engine.busy)
        }
        is SignIn.InProgress -> Notice.SigningIn(kind)
        is SignIn.Failed -> Notice.SignInFailed(kind, nodeLine(signIn.message), engine.busy)
        SignIn.Unknown, SignIn.Unrecognized -> Notice.Unknown(kind)
    }
}

/**
 * The block under the pane header when the chat's engine cannot run it (DESIGN §8, mockup 14
 * "Signed out"), in the messages' column. Its buttons are only those named for its kind; what the
 * composer may do stays the composer's (`ComposerState`), and the notice adds no Send or Stop.
 */
@Composable
internal fun EngineNoticeBlock(node: NodeState, chat: ChatState, client: NodeClient, env: AppEnvironment, modifier: Modifier = Modifier) {
    val notice = noticeFor(node, chat) ?: return
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.status
    val chatId = chat.chatId
    NoticeColumn(modifier.testTag(StatusTags.engineNotice(chatId)).semantics { liveRegion = LiveRegionMode.Polite }) {
        when (notice) {
            is Notice.SignedOut -> Card {
                Heading(MikeIcons.account, colors.text2, s.signedOutOnComputer(name(notice.engine)), chatId)
                Sentence(s.signInToSend)
                Row(Modifier.padding(top = MikeDimens.space12), horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                    PrimaryButton(
                        strings.core.signIn,
                        onClick = { client.perform(StartSignIn(env.newId(), notice.engine)) },
                        modifier = Modifier.testTag(StatusTags.noticeSignIn(chatId)),
                        enabled = !notice.busy,
                        small = true,
                    )
                    val other = notice.other
                    if (other != null) {
                        SecondaryButton(
                            s.useEngineForChat(name(other)),
                            onClick = { client.perform(PickModel(env.newId(), chatId, other, model = null)) },
                            modifier = Modifier.testTag(StatusTags.noticeUseOther(chatId)),
                            small = true,
                        )
                    }
                }
            }
            is Notice.Preparing -> Banner {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                    StatusGlyph(ChatStatus.WORKING, size = MikeDimens.iconRow)
                    StatusText(s.sendsWhenReady(name(notice.engine)), MikeType.note, colors.text2, Modifier.weight(1f).testTag(StatusTags.noticeText(chatId)))
                    if (notice.percent != null) StatusText("${notice.percent}%", MikeType.note, colors.text3)
                }
                if (notice.percent != null) {
                    ProgressLine(notice.percent, colors.working, Modifier.padding(top = MikeDimens.space4).fillMaxWidth().height(MikeDimens.space2))
                }
            }
            is Notice.RuntimeError -> Card {
                Heading(MikeIcons.warning, colors.failed, s.cannotRun(name(notice.engine)), chatId)
                if (notice.message.isNotEmpty()) NodeMessage(notice.message, chatId)
                PrimaryButton(
                    s.downloadAgain,
                    onClick = { client.perform(PrepareEngine(env.newId(), notice.engine)) },
                    modifier = Modifier.padding(top = MikeDimens.space12).testTag(StatusTags.noticeDownload(chatId)),
                    icon = MikeIcons.download,
                    small = true,
                )
            }
            is Notice.SignInFailed -> Card {
                Heading(MikeIcons.warning, colors.failed, s.signInFailed(name(notice.engine)), chatId)
                if (notice.message.isNotEmpty()) NodeMessage(notice.message, chatId)
                PrimaryButton(
                    strings.core.signIn,
                    onClick = { client.perform(StartSignIn(env.newId(), notice.engine)) },
                    modifier = Modifier.padding(top = MikeDimens.space12).testTag(StatusTags.noticeSignIn(chatId)),
                    enabled = !notice.busy,
                    small = true,
                )
            }
            is Notice.NotInstalled -> Line(MikeIcons.info, s.notInstalled(name(notice.engine)), chatId)
            is Notice.SigningIn -> Line(MikeIcons.account, s.signingIn(name(notice.engine)), chatId)
            is Notice.Unknown -> Line(MikeIcons.info, s.unknownEngineState(name(notice.engine)), chatId)
            is Notice.NotOffered -> Card {
                StatusText(notice.name, MikeType.body.copy(fontWeight = FontWeight.SemiBold), colors.text2, Modifier.semantics { heading() })
                StatusText(s.notAvailable, MikeType.note, colors.text3, Modifier.padding(top = MikeDimens.space2).testTag(StatusTags.noticeText(chatId)), maxLines = 2)
            }
            Notice.UnknownEngine -> Line(MikeIcons.info, s.unknownEngine, chatId)
        }
    }
}

private fun name(engine: Engine): String = engineName(engine).orEmpty()

/** The messages' readable column (DESIGN §4.2: at most 760, centred, padding 32; 16 below 600), 12 below the header, as the pane's own cards. */
@Composable
private fun NoticeColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val side = if (maxWidth < MikeDimens.messageColumnNarrowBelow) MikeDimens.messageColumnPaddingNarrow else MikeDimens.messageColumnPadding
        Column(
            modifier
                .widthIn(max = MikeDimens.messageColumnMax)
                .fillMaxWidth()
                .padding(start = side, end = side, top = MikeDimens.space12),
            content = content,
        )
    }
}

/** A card of the mockups (`.card`): `surface`, radius 16, padding 14/16, a `line` border. */
@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.cardRadius)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(MikeDimens.border, colors.line, shape)
            .padding(horizontal = MikeDimens.cardPaddingHorizontal, vertical = MikeDimens.cardPaddingVertical),
        content = content,
    )
}

/** A quiet banner (36, radius 12, `surface`), as the pane's compacting banner. */
@Composable
private fun Banner(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.radius12)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = MikeDimens.activityHeader)
            .clip(shape)
            .background(colors.surface)
            .border(MikeDimens.border, colors.line, shape)
            .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space8),
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

/** One neutral line in a [Banner]: an icon in `text-3` and the sentence in `text-2`. No button. */
@Composable
private fun Line(icon: ImageVector, text: String, chatId: String) {
    val colors = LocalMikeColors.current
    Banner {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            Icon(icon, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
            StatusText(text, MikeType.note, colors.text2, Modifier.weight(1f).testTag(StatusTags.noticeText(chatId)), maxLines = 2)
        }
    }
}

/** The card's first line: an icon and the sentence in 600 14/20 (mockup 14). */
@Composable
private fun Heading(icon: ImageVector, tint: Color, text: String, chatId: String) {
    val colors = LocalMikeColors.current
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(top = MikeDimens.space2).size(MikeDimens.iconRow))
        StatusText(
            text,
            MikeType.body.copy(fontWeight = FontWeight.SemiBold),
            colors.text,
            Modifier.testTag(StatusTags.noticeText(chatId)).semantics { heading() },
            maxLines = 2,
        )
    }
}

@Composable
private fun Sentence(text: String) {
    StatusText(text, MikeType.body, LocalMikeColors.current.text2, Modifier.padding(top = MikeDimens.gapIconText), maxLines = 2)
}

/** The node's own English words: left to right and aligned left in either window, at most three lines. */
@Composable
private fun NodeMessage(message: String, chatId: String) {
    Text(
        message,
        modifier = Modifier.fillMaxWidth().padding(top = MikeDimens.gapIconText).testTag(StatusTags.noticeMessage(chatId)),
        style = MikeType.body.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
        color = LocalMikeColors.current.text2,
        maxLines = MESSAGE_LINES,
        overflow = TextOverflow.Ellipsis,
    )
}

private const val MESSAGE_LINES = 3
