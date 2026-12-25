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

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.DialogKind
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.OverlayEntryEffect
import dev.androidagent.desktop.components.OverlayKind
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.dialogKeys
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.FileRef

private val MIN_WIDTH = 360.dp
private val MIN_HEIGHT = 120.dp

/** [width] x [height] pixels, smaller in the same shape where that is needed to stay inside [maxWidth] x [maxHeight]. */
internal fun fitted(width: Int, height: Int, maxWidth: Int, maxHeight: Int): IntSize {
    val by = minOf(1f, maxWidth.toFloat() / width, maxHeight.toFloat() / height).coerceAtLeast(0f)
    return IntSize((width * by).toInt().coerceAtLeast(1), (height * by).toInt().coerceAtLeast(1))
}

/** A picture of [chatId], large. */
data class PictureDialog(override val chatId: String, val file: FileRef) : DialogKind

/**
 * One picture of a message over the window, the phone's full-screen picture: as large as the
 * window lets it be and never larger than it is, its name, `Show in folder` and `Close`. Esc and
 * Enter close it. Mike draws it itself and never hands the file to another program: the file may
 * come from anywhere, so what it is called says nothing about what opening it would do.
 */
@Composable
internal fun PictureView(kind: PictureDialog, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val words = LocalStrings.current.messages
    val colors = LocalMikeColors.current
    fun close() {
        if ((ui.surface as? Surface.Dialog)?.kind == kind) ui.closeSurface()
    }
    OverlayEntryEffect(OverlayKind.DIALOG, anchor = { null }, onDismiss = ::close) {
        var picture by remember(kind) { mutableStateOf<ImageBitmap?>(null) }
        var failed by remember(kind) { mutableStateOf(false) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        LaunchedEffect(kind) {
            picture = Thumbnails.picture(client, kind.file)
            failed = picture == null
        }
        // Room for the picture: the window less the margin, the padding and the row under it.
        val window = LocalWindowInfo.current.containerSize
        val frame = with(LocalDensity.current) { (MikeDimens.space24 + MikeDimens.space16).roundToPx() * 2 }
        val under = with(LocalDensity.current) { (MikeDimens.space12 + MikeDimens.button).roundToPx() }
        val shown = picture?.let { fitted(it.width, it.height, window.width - frame, window.height - frame - under) }
        val width = with(LocalDensity.current) { (shown?.width ?: 0).toDp() }.coerceAtLeast(MIN_WIDTH)
        Column(
            Modifier
                .padding(MikeDimens.space24)
                .width(width + MikeDimens.space16 * 2)
                .testTag(MessagesTags.picture)
                .semantics { dialog(); paneTitle = kind.file.name }
                .raisedSurface(RoundedCornerShape(MikeDimens.radius16))
                .dialogKeys(::close, ::close)
                .padding(MikeDimens.space16),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space12),
        ) {
            Box(Modifier.fillMaxWidth().weight(1f, fill = false).defaultMinSize(minHeight = MIN_HEIGHT), contentAlignment = Alignment.Center) {
                val image = picture
                if (image != null && shown != null) {
                    val size = with(LocalDensity.current) { DpSize(shown.width.toDp(), shown.height.toDp()) }
                    Image(image, contentDescription = kind.file.name, filterQuality = FilterQuality.Medium, modifier = Modifier.size(size).testTag(MessagesTags.pictureImage))
                } else if (failed) {
                    Text(words.pictureFailed, style = MikeType.body, color = colors.text2)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                Text(Bidi.auto(kind.file.name), style = MikeType.body, color = colors.text2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                SecondaryButton(words.showInFolder, { client.localFile(kind.file)?.let { env.platform.showInFolder(it.absolutePath) } }, Modifier.testTag(MessagesTags.pictureFolder))
                PrimaryButton(words.closePicture, ::close, Modifier.focusRequester(focus).testTag(MessagesTags.pictureClose))
            }
        }
    }
}
