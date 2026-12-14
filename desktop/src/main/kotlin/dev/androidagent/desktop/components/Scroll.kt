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

package dev.androidagent.desktop.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeMotion

/**
 * A scrolling column with the thin scrollbar on the end edge (right in English, left in
 * Hebrew), drawn over the content, 2 in from the edge: `line-strong`, `line-focus` under the
 * pointer, 6 wide. The design gives no scrollbar; this is the nearest quiet one. [state] is the
 * caller's (`remember` is fine for a scroll position, ruling 4). The bar shows only when the
 * content is taller.
 */
@Composable
fun ScrollArea(
    modifier: Modifier = Modifier,
    state: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier) {
        // The scroller takes the focus (the keys scroll it), so it shows the focus ring too (DESIGN §12).
        Column(Modifier.focusRing(RoundedCornerShape(MikeDimens.radius8)).verticalScroll(state), content = content)
        // In a box of the area's own size, so the bar never makes the area taller than its content.
        Box(Modifier.matchParentSize()) {
            VerticalScrollbar(
                rememberScrollbarAdapter(state),
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(MikeDimens.scrollbarInset),
                style = mikeScrollbarStyle(),
            )
        }
    }
}

/** A lazy column with the same scrollbar as [ScrollArea], for long lists (chats, messages). */
@Composable
fun LazyScrollArea(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(),
    reverseLayout: Boolean = false,
    content: LazyListScope.() -> Unit,
) {
    Box(modifier) {
        LazyColumn(Modifier.focusRing(RoundedCornerShape(MikeDimens.radius8)), state = state, contentPadding = contentPadding, reverseLayout = reverseLayout, content = content)
        Box(Modifier.matchParentSize()) {
            VerticalScrollbar(
                rememberScrollbarAdapter(state),
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(MikeDimens.scrollbarInset),
                reverseLayout = reverseLayout,
                style = mikeScrollbarStyle(),
            )
        }
    }
}

@Composable
private fun mikeScrollbarStyle(): ScrollbarStyle {
    val colors = LocalMikeColors.current
    return ScrollbarStyle(
        minimalHeight = MikeDimens.scrollbarMinThumb,
        thickness = MikeDimens.scrollbar,
        shape = RoundedCornerShape(MikeDimens.scrollbar / 2),
        hoverDurationMillis = MikeMotion.duration(MikeMotion.hover, LocalReducedMotion.current),
        unhoverColor = colors.lineStrong,
        hoverColor = colors.lineFocus,
    )
}
