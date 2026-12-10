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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.FindModel
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.components.FieldIcon
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.LocalOverlay
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatMessageView

/** One match of the find bar: the message [messageId] holds the query at [range] of its text (end inclusive). */
data class FindMatch(val messageId: String, val range: IntRange)

/**
 * Every place [query] stands in [messages], in message order and, within a message, from its
 * start; matches do not overlap. Case is ignored (a Hebrew letter has none and matches itself).
 * A blank query matches nothing. It searches each message's stored text as it is, so the count
 * agrees with what the messages paint (task B5 searches the same text). Pure.
 */
fun findMatches(messages: List<ChatMessageView>, query: String): List<FindMatch> {
    if (query.isBlank()) return emptyList()
    val out = mutableListOf<FindMatch>()
    for (message in messages) {
        val text = message.text
        var at = 0
        while (at + query.length <= text.length) {
            if (text.regionMatches(at, query, 0, query.length, ignoreCase = true)) {
                out += FindMatch(message.id, at until at + query.length)
                at += query.length
            } else {
                at++
            }
        }
    }
    return out
}

/** The current match's index in [count] matches, or -1 with none; `FindModel.current` may stray, so it is taken modulo. */
internal fun FindModel.currentOf(count: Int): Int = if (count <= 0) -1 else current.mod(count)

/**
 * The find bar of the pane at [paneIndex] (DESIGN §5.9, mockup 14 `.find`): `raised`, radius 10,
 * 40 high, at the top end of the pane over the messages. The field (Enter next, Shift+Enter
 * previous, Esc closes), the count (`2 of 9`, `No results`), previous, next, close. F3 and
 * Shift+F3 come from the key map through the header. When new messages arrive the current match
 * stays the same match, wherever it now stands in the list.
 */
@Composable
internal fun FindBar(find: FindModel, messages: List<ChatMessageView>, pane: PaneModel, paneIndex: Int, actions: PaneActions, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.pane
    val overlay = LocalOverlay.current
    val query = find.query.text
    val matches = remember(messages, query) { findMatches(messages, query) }
    val current = find.currentOf(matches.size)

    // Keep the same match current when the list of matches changes under it (new messages).
    val seen = remember(find) { arrayOf<List<FindMatch>>(matches) }
    SideEffect {
        val before = seen[0]
        if (before === matches) return@SideEffect
        val was = before.getOrNull(find.currentOf(before.size))
        seen[0] = matches
        if (was != null) {
            val now = matches.indexOf(was)
            if (now >= 0 && now != find.current) find.current = now
        }
    }

    val requester = remember { FocusRequester() }
    val fieldFocused = remember { booleanArrayOf(false) }
    val screen = pane.screen
    LaunchedEffect(screen.findFocus) {
        if (screen.findFocus == 0L) return@LaunchedEffect
        // Note where the focus is, to give it back on close, unless it is already in this bar.
        val holder = overlay?.activeTarget()
        if (holder != null && !fieldFocused[0]) screen.findReturn = holder
        runCatching { requester.requestFocus() }
    }

    val count = when {
        query.isEmpty() -> null
        matches.isEmpty() -> s.noResults
        else -> s.matchOf(current + 1, matches.size)
    }
    Row(
        modifier
            .testTag(PaneTags.findBar(paneIndex))
            .height(MikeDimens.findBar)
            .raisedSurface(RoundedCornerShape(FIND_RADIUS))
            .padding(start = MikeDimens.buttonSmallPadding, end = MikeDimens.gapIconText),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
    ) {
        MikeTextField(
            value = find.query,
            onValueChange = { value ->
                if (value.text != find.query.text) find.current = 0
                find.query = value
            },
            placeholder = s.findField,
            label = s.findField,
            modifier = Modifier
                .testTag(PaneTags.findField(paneIndex))
                .width(FIELD_WIDTH)
                .focusRequester(requester)
                .onFocusChanged { fieldFocused[0] = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.Enter, Key.NumPadEnter -> {
                            actions.stepFind(pane, matches.size, if (event.isShiftPressed) -1 else 1)
                            true
                        }
                        Key.Escape -> {
                            actions.closeFind(pane)
                            true
                        }
                        else -> false
                    }
                },
            leading = { FieldIcon(MikeIcons.search) },
            bordered = false,
            fill = Color.Transparent,
            contentPadding = PaddingValues(horizontal = MikeDimens.space4),
        )
        if (count != null) {
            Label(
                count,
                MikeType.note,
                colors.text3,
                Modifier
                    .testTag(PaneTags.findCount(paneIndex))
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        IconButton(
            MikeIcons.collapse, s.previousMatch, { actions.stepFind(pane, matches.size, -1) },
            Modifier.testTag(PaneTags.findPrevious(paneIndex)), enabled = matches.isNotEmpty(), key = "Shift F3", size = MikeDimens.buttonSmall,
        )
        IconButton(
            MikeIcons.expand, s.nextMatch, { actions.stepFind(pane, matches.size, 1) },
            Modifier.testTag(PaneTags.findNext(paneIndex)), enabled = matches.isNotEmpty(), key = "F3", size = MikeDimens.buttonSmall,
        )
        IconButton(
            MikeIcons.close, s.closeFind, { actions.closeFind(pane) },
            Modifier.testTag(PaneTags.findClose(paneIndex)), key = "Esc", size = MikeDimens.buttonSmall,
        )
    }
}

/** Mockup `.find`: radius 10 (the token of that radius is the attachment chip's). */
private val FIND_RADIUS = MikeDimens.findBarRadius

/** Mockup `.find`: the text 180 wide, plus the search icon of 16 and its gap. Not a theme token yet ("Wanted in shared code"). */
private val FIELD_WIDTH = MikeDimens.findField
