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


package dev.androidagent.desktop.pane

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.tooltip
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.CoreStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.HelperView
import kotlinx.coroutines.launch

// The pane's states under the header (DESIGN §4.2, §8, §11; mockup 14). Each sits in the
// messages' column (at most 760, centred, padding 32; 16 below 600), so it lines up with them.

/** The readable column of the messages (DESIGN §4.2), for a banner of this pane. */
@Composable
internal fun PaneColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        val side = if (maxWidth < MikeDimens.messageColumnNarrowBelow) MikeDimens.messageColumnPaddingNarrow else MikeDimens.messageColumnPadding
        Column(
            Modifier
                .widthIn(max = MikeDimens.messageColumnMax)
                .fillMaxWidth()
                .padding(horizontal = side),
            content = content,
        )
    }
}

/**
 * Loading (P24): while the chat's state has not come, or says it is being read, three quiet
 * lines where the messages go: a user message's at the end edge, then two of a reply.
 */
@Composable
internal fun LoadingLines(chatId: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val label = LocalStrings.current.pane.loading
    PaneColumn(
        modifier
            .testTag(PaneTags.loading(chatId))
            .clearAndSetSemantics {
                contentDescription = label
                liveRegion = LiveRegionMode.Polite
            }
            .padding(top = MikeDimens.space24),
    ) {
        val shape = RoundedCornerShape(MikeDimens.radius8)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.fillMaxWidth(USER_SHARE).height(SKELETON_BUBBLE).clip(RoundedCornerShape(MikeDimens.bubbleRadius)).background(colors.bubble))
        }
        Box(Modifier.height(MikeDimens.space24))
        for (share in REPLY_SHARES) {
            Box(Modifier.fillMaxWidth(share).height(SKELETON_LINE).clip(shape).background(colors.sunken))
            Box(Modifier.height(MikeDimens.space12))
        }
    }
}

/**
 * Gone (P25): the chat was deleted or is unknown. One quiet centred sentence; nothing in this
 * pane sends anything for it any more, and the shell closes the pane.
 */
@Composable
internal fun GoneState(chatId: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val text = LocalStrings.current.pane.gone
    PaneColumn(modifier.testTag(PaneTags.gone(chatId)).padding(vertical = MikeDimens.space40)) {
        Text(
            text,
            style = MikeType.body.copy(textAlign = TextAlign.Center),
            color = colors.text2,
            modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** Not started (N03): a chat with nothing sent yet. The side area's own pane goes here once wired (see the report). */
@Composable
internal fun BlankState(chatId: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val text = LocalStrings.current.pane.notStarted
    PaneColumn(modifier.testTag(PaneTags.blank(chatId)).padding(vertical = MikeDimens.space40)) {
        Text(text, style = MikeType.body.copy(textAlign = TextAlign.Center), color = colors.text3, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * Compacting (P30): a quiet banner while the history is compacted, with how long it has run
 * (from `compactingSince` on the injected clock): the still working arc and `text-2` words on
 * `surface`, radius 12, 36 high.
 */
@Composable
internal fun CompactingBanner(chatId: String, elapsed: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val text = LocalStrings.current.pane.compacting(elapsed)
    PaneColumn(modifier.padding(top = MikeDimens.space12)) {
        Row(
            Modifier
                .testTag(PaneTags.compacting(chatId))
                .fillMaxWidth()
                .heightIn(min = MikeDimens.activityHeader)
                .clip(RoundedCornerShape(MikeDimens.radius12))
                .background(colors.surface)
                .border(MikeDimens.border, colors.line, RoundedCornerShape(MikeDimens.radius12))
                .clearAndSetSemantics {
                    this.text = AnnotatedString(text)
                    liveRegion = LiveRegionMode.Polite
                }
                .padding(horizontal = MikeDimens.space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            StatusGlyph(ChatStatus.STARTING, size = MikeDimens.iconRow)
            Label(text, MikeType.note, colors.text2)
        }
    }
}

/**
 * Folder gone (P32, DESIGN §8, mockup 14 card): the warning, "The folder ‹path› is gone." in
 * 600 14/20, "Mike cannot work in this chat." in `text-2`, and `Choose a new folder` when the
 * composer allows a change of folder (`canChangeFolder`).
 */
@Composable
internal fun FolderGoneCard(summary: ChatSummary, chat: ChatState?, actions: PaneActions, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.pane
    val path = summary.folder?.path ?: return
    val scope = rememberCoroutineScope()
    PaneColumn(modifier.padding(top = MikeDimens.space12)) {
        Card(Modifier.testTag(PaneTags.folderGone(summary.id))) {
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                Icon(MikeIcons.warning, contentDescription = null, tint = colors.needs, modifier = Modifier.padding(top = MikeDimens.space2).size(MikeDimens.iconRow))
                Text(
                    s.folderGone(Bidi.ltr(path, LocalStrings.current.language)),
                    style = MikeType.body.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.text,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Text(s.cannotWorkHere, style = MikeType.body, color = colors.text2, modifier = Modifier.padding(top = MikeDimens.gapIconText))
            if (chat?.composer?.canChangeFolder == true && !chat.gone) {
                PrimaryButton(
                    s.chooseNewFolder,
                    { scope.launch { actions.chooseFolder(summary, chat) } },
                    Modifier.padding(top = MikeDimens.space12).testTag(PaneTags.chooseFolder(summary.id)),
                    icon = MikeIcons.folder,
                )
            }
        }
    }
}

/**
 * The parent banner of a helper chat (P29, DESIGN §11 `ParentBanner`): "Helper of ‹title›" and
 * `Open`, which shows the parent in this pane. With the parent unknown to the list it says no
 * title and offers nothing.
 */
@Composable
internal fun ParentBanner(summary: ChatSummary, parent: ChatSummary?, actions: PaneActions, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.pane
    val title = parent?.title ?: return
    PaneColumn(modifier.padding(top = MikeDimens.space12)) {
        Row(
            Modifier
                .testTag(PaneTags.parentBanner(summary.id))
                .fillMaxWidth()
                .heightIn(min = MikeDimens.activityHeader)
                .clip(RoundedCornerShape(MikeDimens.radius12))
                .background(colors.surface)
                .border(MikeDimens.border, colors.line, RoundedCornerShape(MikeDimens.radius12))
                .padding(start = MikeDimens.space12, end = MikeDimens.space4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            Icon(MikeIcons.back, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
            Label(s.helperOf(Bidi.auto(title, LocalStrings.current.language)), MikeType.note, colors.text2, Modifier.weight(1f))
            QuietButton(s.openParent, { actions.open(parent.id) }, small = true)
        }
    }
}

/**
 * The helper cards of a parent chat (P29, DESIGN §11 `HelperCard`): a heading with the count,
 * then one row per helper: its glyph, title, status and progress, and `Stop` while it is in
 * progress (queued, starting, running, waiting for the user), which stops the helper's own
 * chat. A click on a row with a chat opens it. An unknown status is drawn plain, with no Stop.
 */
@Composable
internal fun HelperCards(helpers: List<HelperView>, actions: PaneActions, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.pane
    PaneColumn(modifier.padding(top = MikeDimens.space12)) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(MikeDimens.radius12))
                .background(colors.surface)
                .border(MikeDimens.border, colors.line, RoundedCornerShape(MikeDimens.radius12))
                .padding(vertical = MikeDimens.space4),
        ) {
            Text(
                MikeType.overlineText(s.helpers(helpers.size), strings.language),
                style = MikeType.overline,
                color = colors.text3,
                modifier = Modifier
                    .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space4)
                    .semantics { heading() },
            )
            for (helper in helpers) HelperRow(helper, actions, strings.core, s)
        }
    }
}

@Composable
private fun HelperRow(helper: HelperView, actions: PaneActions, core: CoreStrings, s: PaneStrings) {
    val colors = LocalMikeColors.current
    val chatId = helper.chatId
    val status = helperStatusText(helper.status, core, s)
    val language = LocalStrings.current.language
    val line = listOfNotNull(status, helper.progress?.takeIf { it.isNotBlank() }?.let { Bidi.auto(it, language) }).joinToString(" · ")
    val shape = RoundedCornerShape(MikeDimens.radius8)
    Row(
        Modifier
            .testTag(PaneTags.helper(helper.id))
            .fillMaxWidth()
            .heightIn(min = MikeDimens.optionRow)
            .padding(horizontal = MikeDimens.space4)
            .then(
                if (chatId != null) {
                    Modifier
                        .focusRing(shape)
                        .clip(shape)
                        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { actions.open(chatId) }
                } else {
                    Modifier
                },
            )
            .padding(horizontal = MikeDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        StatusGlyph(helperGlyph(helper.status), size = MikeDimens.iconRow)
        // The title and the status share the room; what they leave stays empty, so Stop keeps the end edge.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            Label(helper.title, MikeType.body, colors.text, Modifier.weight(1f, fill = false).tooltip(helper.task))
            Label(line, MikeType.note, colors.text3, Modifier.weight(1f, fill = false))
        }
        if (PaneActions.helperStoppable(helper)) {
            QuietButton(
                core.stop,
                { actions.stopHelper(helper) },
                Modifier.testTag(PaneTags.helperStop(helper.id)).semantics { contentDescription = s.stopHelper(Bidi.auto(helper.title, language)) },
                icon = MikeIcons.stop,
                small = true,
            )
        }
    }
}

/** The words of a helper's status (facts: `HelperStatus`); a cancelled helper reads `Stopped` (never the forbidden word). */
internal fun helperStatusText(status: String, core: CoreStrings, s: PaneStrings): String = when (status) {
    HelperStatus.QUEUED -> s.helperQueued
    HelperStatus.STARTING -> core.starting
    HelperStatus.RUNNING -> s.helperRunning
    HelperStatus.WAITING_FOR_USER -> s.helperWaiting
    HelperStatus.STOPPING -> core.stopping
    HelperStatus.COMPLETED -> core.done
    HelperStatus.FAILED -> core.failed
    HelperStatus.CANCELLED -> core.stopped
    else -> s.helperUnknown
}

/** The list's glyph for a helper's status, so a helper looks like its own row in the list. */
private fun helperGlyph(status: String): ChatStatus = when (status) {
    HelperStatus.QUEUED, HelperStatus.STARTING -> ChatStatus.STARTING
    HelperStatus.RUNNING -> ChatStatus.WORKING
    HelperStatus.WAITING_FOR_USER -> ChatStatus.NEEDS_ANSWER
    HelperStatus.STOPPING -> ChatStatus.STOPPING
    HelperStatus.COMPLETED -> ChatStatus.DONE
    HelperStatus.FAILED -> ChatStatus.FAILED
    HelperStatus.CANCELLED -> ChatStatus.STOPPED
    else -> ChatStatus.UNKNOWN
}

/** A card of the mockups (`.card`): `surface`, radius 16, padding 14/16, a `line` border. */
@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.cardRadius)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(MikeDimens.border, colors.line, shape)
            .padding(horizontal = MikeDimens.cardPaddingHorizontal, vertical = MikeDimens.cardPaddingVertical),
        content = content,
    )
}

/** The skeleton: a user line 40 % of the column at the end edge, reply lines of 90 % and 60 %. */
private const val USER_SHARE = 0.4f
private val REPLY_SHARES = listOf(0.9f, 0.75f, 0.6f)
private val SKELETON_BUBBLE: Dp = MikeDimens.space40
private val SKELETON_LINE: Dp = MikeDimens.space12
