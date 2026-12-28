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

import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import dev.androidagent.desktop.text.Bidi
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable

/*
 * Text a person can select and copy (task W, A1 and A2). The rules every group follows:
 * - Selectable text sits in one [SelectableArea], never in a bare `SelectionContainer`.
 * - No text inside it holds an isolate mark (U+2066..U+2069): Compose 1.8.2 throws on a click or
 *   a drag there. Interface text gets its direction from `Bidi.ltr` / `Bidi.auto`, which write
 *   embeddings; text from a chat or the node that is drawn as it is goes through `Bidi.safe`.
 * - What is copied has no invisible direction mark ([CleanCopy]).
 * - A text field draws a pasted isolate as an embedding ([clickSafe]); `MikeTextField` does it.
 * - A text that offers its own selection (the Markdown renderer) does not open a second container
 *   inside an area ([LocalInSelectableArea]), so one selection runs across all of it.
 */

/** True inside a [SelectableArea]: a text below must not open a selection container of its own. */
val LocalInSelectableArea: ProvidableCompositionLocal<Boolean> = staticCompositionLocalOf { false }

/** True while Tab moves the focus: what takes it only for the pointer or for F6 is then no stop. */
val LocalTabbing: ProvidableCompositionLocal<() -> Boolean> = staticCompositionLocalOf { { false } }

/**
 * [content] as one selectable area: a selection runs across all its texts, and Ctrl+C (or the
 * context menu's copy) puts the selected text on the clipboard without direction marks. The area has the
 * focus after a selection with the pointer, for Ctrl+C; Tab goes past it, to the controls in it.
 */
@Composable
fun SelectableArea(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val tabbing = LocalTabbing.current
    CleanCopy {
        SelectionContainer(modifier.focusProperties { canFocus = !tabbing() }) {
            CompositionLocalProvider(LocalInSelectableArea provides true, content = content)
        }
    }
}

/**
 * [content] with a clipboard that takes the direction marks out of what is copied (the marks of
 * `Bidi`, the Markdown renderer's embeddings, the phone's right-to-left marks) and writes
 * no-break spaces as spaces. [SelectableArea] puts it around its container.
 */
@Composable
fun CleanCopy(content: @Composable () -> Unit) {
    val outer = LocalClipboard.current
    val clean = remember(outer) { CleanClipboard(outer) }
    CompositionLocalProvider(LocalClipboard provides clean, content = content)
}

/** A clipboard that writes [Bidi.clean] text through [outer]. */
internal class CleanClipboard(private val outer: Clipboard) : Clipboard {
    override suspend fun getClipEntry(): ClipEntry? = outer.getClipEntry()

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        outer.setClipEntry(clipEntry?.let(::cleaned))
    }

    override val nativeClipboard: NativeClipboard get() = outer.nativeClipboard

    private fun cleaned(entry: ClipEntry): ClipEntry {
        val transfer = entry.nativeClipEntry as? Transferable ?: return entry
        if (!transfer.isDataFlavorSupported(DataFlavor.stringFlavor)) return entry
        val text = try {
            transfer.getTransferData(DataFlavor.stringFlavor) as? String
        } catch (e: Exception) {
            null
        } ?: return entry
        return ClipEntry(StringSelection(Bidi.clean(text)))
    }
}

/**
 * [inner], then any isolate mark in the field's text drawn as the embedding of the same direction
 * (`Bidi.safe`, same length, so the offsets do not move). What was typed or pasted is kept as it
 * is; only its drawing changes, so a click in a field that holds a pasted isolate cannot throw.
 */
fun clickSafe(inner: VisualTransformation = VisualTransformation.None): VisualTransformation = VisualTransformation { text ->
    val shown = inner.filter(text)
    val safe = Bidi.safe(shown.text.text)
    if (safe == shown.text.text) {
        shown
    } else {
        TransformedText(AnnotatedString(safe, shown.text.spanStyles, shown.text.paragraphStyles), shown.offsetMapping)
    }
}
