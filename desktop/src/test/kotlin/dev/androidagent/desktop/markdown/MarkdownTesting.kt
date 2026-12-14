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

package dev.androidagent.desktop.markdown

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.components.setShell
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.ThemeMode
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable

/** The width the tests give a reply, in pixels (density 1). */
const val REPLY_WIDTH = 600

/** [content] in the theme of [language], in a [REPLY_WIDTH] wide column, with [clipboard] as the clipboard. */
fun UiTest.showReply(
    language: Language = Language.ENGLISH,
    clipboard: Clipboard = RecordingClipboard(),
    mode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit,
) {
    setShell(language, mode) {
        CompositionLocalProvider(LocalClipboard provides clipboard) {
            Box(Modifier.width(REPLY_WIDTH.dp)) { content() }
        }
    }
}

/** The text layout of the text node tagged [tag]. */
fun ComposeUiTest.layoutOf(tag: String): TextLayoutResult {
    val node = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    val results = mutableListOf<TextLayoutResult>()
    node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
    return results.first()
}

/** The bounds of the node tagged [tag], in the root. */
fun ComposeUiTest.boundsOf(tag: String): Rect = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

/** Every node whose tag is one of this group's. */
val isMarkdownNode = SemanticsMatcher("has a markdown tag") {
    it.config.getOrElseNullable(SemanticsProperties.TestTag) { null }?.startsWith("markdown:") == true
}

/** A clipboard that remembers the text written to it. */
class RecordingClipboard : Clipboard {
    val texts = mutableListOf<String>()

    override suspend fun getClipEntry(): ClipEntry? = null

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val transfer = clipEntry?.nativeClipEntry as? Transferable ?: return
        texts += transfer.getTransferData(DataFlavor.stringFlavor) as String
    }

    override val nativeClipboard: NativeClipboard get() = this
}

/** The direction marks and no-break spaces copied text must never hold. */
val INVISIBLE = Regex("[\u200E\u200F\u061C\u202A-\u202E\u2066-\u2069\u00A0\u2060]")
