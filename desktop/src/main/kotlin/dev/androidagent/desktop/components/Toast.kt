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

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType
import kotlinx.coroutines.delay

/**
 * One in-app toast (DESIGN §4.8): [text], and an [action] word that runs something (`Undo`
 * where the contract allows it). [id] tells two toasts with the same words apart. Both texts are
 * plain: the toast isolates each in its own direction. [onAction] is what the action runs, when
 * the toast carries it (the window's stacks call it before they remove the toast).
 */
class ToastModel(val id: String, val text: String, val action: String? = null, val onAction: (() -> Unit)? = null)

/**
 * The in-app toasts of a region (DESIGN §4.8, mockup `.toastin`): each 40 high, `raised`,
 * radius 12, 13/18 text and the action in `accent` SemiBold, at most `MikeDimens.toastMaxWidth`
 * wide, stacked at the bottom centre of the place this composable takes, 20 above its bottom
 * edge, the newest at the bottom; bottom centre in both directions (DESIGN §4.8, §5.10). They
 * are drawn above everything through the [OverlayHost]; this composable itself draws nothing,
 * so give it the region's size (`Modifier.matchParentSize()` in the pane's box). The stack fades
 * in with its first toast and out with its last.
 *
 * [onAction] runs when a toast's action is clicked. [onExpire], when given, is called exactly
 * `MikeMotion.toast` (5 s, DESIGN §4.8) after a toast first shows, never before; remove the toast
 * there. The design gives no pause under the pointer, so there is none. The list is the
 * caller's state: this keeps none. A screen reader hears a new toast politely. Tags: [tag],
 * `ComponentTags.toastStack(tag)`, `ComponentTags.toast(i, tag)`, `ComponentTags.toastAction(i, tag)`.
 */
@Composable
fun ToastStack(
    toasts: List<ToastModel>,
    onAction: (ToastModel) -> Unit,
    modifier: Modifier = Modifier,
    onExpire: ((ToastModel) -> Unit)? = null,
    tag: String = ComponentTags.toasts,
) {
    var region by remember { mutableStateOf<Rect?>(null) }
    Box(modifier.onGloballyPositioned { region = it.boundsInRoot() })
    if (toasts.isEmpty()) return
    val expire by rememberUpdatedState(onExpire)
    OverlayEntryEffect(OverlayKind.TOAST, anchor = { region }, onDismiss = {}) {
        Column(
            Modifier.testTag(ComponentTags.toastStack(tag)),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            toasts.forEachIndexed { index, toast ->
                key(toast.id) {
                    LaunchedEffect(Unit) {
                        val call = expire ?: return@LaunchedEffect
                        delay(MikeMotion.toast.toLong())
                        call(toast)
                    }
                    Toast(toast, index, tag, onAction)
                }
            }
        }
    }
}

@Composable
private fun Toast(toast: ToastModel, index: Int, tag: String, onAction: (ToastModel) -> Unit) {
    val colors = LocalMikeColors.current
    Row(
        Modifier
            .testTag(ComponentTags.toast(index, tag))
            .semantics(mergeDescendants = false) { liveRegion = LiveRegionMode.Polite }
            .height(MikeDimens.toast)
            .widthIn(max = MikeDimens.toastMaxWidth)
            .raisedSurface(RoundedCornerShape(MikeDimens.toastRadius))
            .padding(start = MikeDimens.toastPaddingStart, end = if (toast.action == null) MikeDimens.toastPaddingStart else MikeDimens.toastPaddingEnd),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
    ) {
        Label(toast.text, MikeType.toast, colors.text)
        if (toast.action != null) {
            val source = remember { MutableInteractionSource() }
            val shape = RoundedCornerShape(MikeDimens.buttonRadius)
            Box(
                Modifier
                    .testTag(ComponentTags.toastAction(index, tag))
                    .height(MikeDimens.buttonSmall)
                    .control(shape, true, Modifier.clickable(source, indication = null, role = Role.Button) { onAction(toast) })
                    .padding(horizontal = MikeDimens.space8),
                contentAlignment = Alignment.Center,
            ) {
                Label(toast.action, MikeType.toastAction, colors.accent)
            }
        }
    }
}
