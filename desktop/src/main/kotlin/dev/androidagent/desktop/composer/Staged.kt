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


package dev.androidagent.desktop.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.FileRef
import java.io.File

/** Pasted text larger than this many bytes (UTF-8) becomes a `.txt` file that is staged (DESIGN §5.8). */
const val PASTE_FILE_BYTES = 32 * 1024

/** The name of the file a large paste is written to. */
const val PASTE_FILE_NAME = "pasted-text.txt"

/** The name of the file a pasted picture is written to. */
const val PASTE_PICTURE_NAME = "pasted-image.png"

/** The longest file name a chip shows before it shortens it in the middle. */
private const val CHIP_NAME_MAX = 28

/**
 * The text a change from [old] to [new] put in: what lies between their common start and their
 * common end. Empty when text was only taken away.
 */
fun insertedText(old: String, new: String): String {
    if (new.length <= old.length) return ""
    var start = 0
    val max = old.length
    while (start < max && old[start] == new[start]) start++
    var end = 0
    while (end < max - start && old[old.length - 1 - end] == new[new.length - 1 - end]) end++
    return new.substring(start, new.length - end)
}

/** [text] is a paste the composer turns into a file. */
fun isLargePaste(text: String): Boolean = text.length > PASTE_FILE_BYTES / 4 && text.toByteArray(Charsets.UTF_8).size > PASTE_FILE_BYTES

/**
 * Writes [text] as UTF-8 to [PASTE_FILE_NAME] in a new folder named [id] inside [tempDir], so two
 * pastes never share a file and the chip shows a plain name. Returns the file's absolute path.
 */
fun writePasteFile(tempDir: File, id: String, text: String): String = writePasteFile(tempDir, id, PASTE_FILE_NAME, text.toByteArray(Charsets.UTF_8))

/** The same for [bytes] in a file called [name]. */
fun writePasteFile(tempDir: File, id: String, name: String, bytes: ByteArray): String {
    val folder = File(tempDir, id)
    folder.mkdirs()
    val file = File(folder, name)
    file.writeBytes(bytes)
    return file.absolutePath
}

/**
 * The staged files (mockup `.atts`): one chip each, 6 apart, wrapping. A chip (`.att`) is 32 high,
 * radius 10, on `bubble`: a file icon, the name (shortened in the middle, in its own direction),
 * the size in `text-3`, and a remove button that calls [onRemove].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StagedFiles(files: List<FileRef>, formats: Formats, paneIndex: Int, onRemove: (FileRef) -> Unit, modifier: Modifier = Modifier) {
    if (files.isEmpty()) return
    FlowRow(
        modifier.padding(bottom = MikeDimens.space8),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4 + MikeDimens.space2),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space4 + MikeDimens.space2),
    ) {
        for (file in files) StagedChip(file, formats, paneIndex, onRemove)
    }
}

@Composable
private fun StagedChip(file: FileRef, formats: Formats, paneIndex: Int, onRemove: (FileRef) -> Unit) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current.composer
    val size = formats.size(file.sizeBytes)
    Row(
        Modifier
            .testTag(ComposerTags.staged(paneIndex, file.path))
            .height(MikeDimens.attachmentChip)
            .background(colors.bubble, RoundedCornerShape(MikeDimens.attachmentChipRadius))
            .semantics(mergeDescendants = false) { contentDescription = "${file.name}, $size" }
            .padding(start = MikeDimens.space8, end = MikeDimens.space4 + MikeDimens.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        MikeIcon(MikeIcons.file, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconRow))
        Text(
            Bidi.auto(Bidi.middle(file.name, CHIP_NAME_MAX)), style = MikeType.labelSm.copy(fontWeight = MikeType.body.fontWeight),
            color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        Text(Bidi.ltr(size), style = MikeType.caption, color = colors.text3, maxLines = 1)
        IconButton(
            MikeIcons.close, strings.removeFile(file.name), onClick = { onRemove(file) },
            modifier = Modifier.testTag(ComposerTags.unstage(paneIndex, file.path)), size = MikeDimens.denseTarget,
        )
    }
}
