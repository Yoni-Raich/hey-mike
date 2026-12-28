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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.tooltip
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.FileRef
import dev.androidagent.node.LocalNode

/** The longest file name a chip shows before it is shortened in the middle. */
private const val NAME_MAX = 36

/**
 * The files attached to a message (DESIGN §5.8): one chip each, wrapping, at the end edge of the
 * column like the bubble they belong to.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AttachmentChips(files: List<FileRef>, client: NodeClient, env: AppEnvironment, modifier: Modifier = Modifier, onPicture: (FileRef) -> Unit) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
    ) {
        for (file in files) AttachmentChip(file, client, env, onPicture = onPicture)
    }
}

/**
 * One attached file (mockup `.att`): 32 high, radius 10, `bubble` fill, the file icon (or the
 * image's 32 thumbnail, when there is one), the name shortened in the middle, the size in
 * `text-3`. On a local node a click shows a picture large ([onPicture]) and any other file in its
 * folder; elsewhere the chip only names it.
 */
@Composable
internal fun AttachmentChip(file: FileRef, client: NodeClient, env: AppEnvironment, modifier: Modifier = Modifier, onPicture: (FileRef) -> Unit) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val size = Formats(env.zone).size(file.sizeBytes)
    val thumbnail by rememberThumbnail(client, file)
    val local = client.node is LocalNode
    val shape = RoundedCornerShape(MikeDimens.attachmentChipRadius)
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val name = Bidi.middle(file.name, NAME_MAX)
    val open = Modifier
        .tooltip(if (thumbnail != null) strings.messages.showPicture else strings.messages.showInFolder)
        .focusRing(shape)
        .clickable(source, indication = null, role = Role.Button) {
            if (thumbnail != null) onPicture(file) else client.localFile(file)?.let { env.platform.showInFolder(it.absolutePath) }
        }
    Row(
        modifier
            .testTag(MessagesTags.attachment(file.path))
            .height(MikeDimens.attachmentChip)
            .then(if (local) open else Modifier.hoverable(source))
            .semantics { contentDescription = "${file.name}, $size" }
            .clip(shape)
            .background(colors.bubble)
            .background(if (hovered && local) colors.tint else Color.Transparent)
            .padding(end = MikeDimens.space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val image = thumbnail
        if (image != null) {
            Image(
                image, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.size(MikeDimens.attachmentChip).testTag(MessagesTags.thumbnail(file.path)),
            )
            Spacer(Modifier.width(MikeDimens.space8))
        } else {
            Spacer(Modifier.width(MikeDimens.space8))
            MikeIcon(MikeIcons.file, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconRow))
            Spacer(Modifier.width(MikeDimens.gapIconText))
        }
        Text(
            Bidi.auto(name), style = MikeType.labelSm, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clearAndSetSemantics { },
        )
        Spacer(Modifier.width(MikeDimens.gapIconText))
        Text(Bidi.ltr(size), style = MikeType.caption, color = colors.text3, maxLines = 1, modifier = Modifier.heightIn(max = MikeDimens.attachmentChip).clearAndSetSemantics { })
    }
}
