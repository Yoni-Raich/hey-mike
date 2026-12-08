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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType
import kotlinx.coroutines.delay

/**
 * Shows [text] (and [key], as a [KeyCap]) in a tooltip below this node, centred on it and kept
 * inside the window, when the pointer rests on it for `MikeMotion.tooltipDelay`; a press or
 * leaving hides it. [shown] forces it on (`true`) or off (`false`), for a picture or a state of
 * the app; null leaves it to the pointer.
 *
 * Use it for the full text of a cut title, the reason a control is disabled, a key. The text is
 * not the control's accessible name: give the control its own name. Outside an [OverlayHost]
 * there is no tooltip. The design draws no tooltip; its look is the nearest specified one: a
 * small `raised` surface, radius 6, 12/16 text.
 */
@Composable
fun Modifier.tooltip(text: String, key: String? = null, shown: Boolean? = null): Modifier {
    LocalOverlay.current ?: return this
    var bounds by remember { mutableStateOf<Rect?>(null) }
    var hovered by remember { mutableStateOf(false) }
    var rested by remember { mutableStateOf(false) }
    LaunchedEffect(hovered) {
        rested = false
        if (hovered) {
            delay(MikeMotion.tooltipDelay.toLong())
            rested = true
        }
    }
    if (shown ?: (hovered && rested)) {
        OverlayEntryEffect(OverlayKind.TOOLTIP, anchor = { bounds }, onDismiss = {}) { TooltipSurface(text, key) }
    }
    return this
        .onGloballyPositioned { bounds = it.boundsInRoot() }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    when (event.type) {
                        PointerEventType.Enter -> hovered = true
                        PointerEventType.Exit, PointerEventType.Press -> hovered = false
                    }
                }
            }
        }
}

/** [content] with a [tooltip] of [text]; see [Modifier.tooltip]. */
@Composable
fun Tooltip(
    text: String,
    modifier: Modifier = Modifier,
    key: String? = null,
    shown: Boolean? = null,
    content: @Composable () -> Unit,
) {
    Box(modifier.tooltip(text, key, shown)) { content() }
}

@Composable
private fun TooltipSurface(text: String, key: String?) {
    val colors = LocalMikeColors.current
    Row(
        Modifier
            .testTag(ComponentTags.tooltip)
            .widthIn(max = MikeDimens.tooltipMaxWidth)
            .raisedSurface(RoundedCornerShape(MikeDimens.radius6))
            .padding(horizontal = MikeDimens.tooltipPaddingHorizontal, vertical = MikeDimens.tooltipPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
    ) {
        Text(text, style = MikeType.caption, color = colors.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (key != null) KeyCap(key)
    }
}
