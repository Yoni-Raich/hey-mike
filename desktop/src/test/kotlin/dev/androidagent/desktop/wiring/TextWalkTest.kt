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

package dev.androidagent.desktop.wiring

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.setShell
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import dev.androidagent.desktop.gallery.Gallery
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The proof of task W, item A1: Compose 1.8.2 throws `Directionality #22 is not defined` when a
 * click or a selection lands in text holding an isolate mark (U+2066 to U+2069). Every gallery
 * case, in English and in Hebrew, is drawn once; then
 * - no text on the screen may hold an isolate mark (a field's typed value is drawn through `clickSafe`);
 * - every text with a click action is clicked along its lines, and every text is dragged over
 *   from end to end, which selects it when it is selectable. Nothing may throw.
 *
 * One walk serves both tests; it is run once per test class.
 */
class TextWalkTest {
    @Test
    fun `no text of any case holds an isolate mark`() {
        assertEquals("texts with isolate marks (U+2066..U+2069)", emptyList<String>(), walk.isolates)
    }

    @Test
    fun `a click on every clickable text and a drag over every text throw nothing`() {
        assertEquals("cases where a click or a drag threw", emptyList<String>(), walk.failures)
    }

    @Test
    fun `a click along a field holding a pasted isolate throws nothing`() = uiTest(600, 120) {
        var value by mutableStateOf(TextFieldValue("\u05E9\u05DC\u05D5\u05DD \u2066./gradlew build\u2069 \u05E2\u05DB\u05E9\u05D9\u05D5"))
        setShell(Language.HEBREW) {
            MikeTextField(value, { value = it }, "", modifier = Modifier.testTag(FIELD).fillMaxWidth())
        }
        val box = compose.onNodeWithTag(FIELD).fetchSemanticsNode().boundsInRoot
        var x = box.left + 1f
        while (x < box.right) {
            compose.onRoot().performMouseInput { moveTo(Offset(x, box.center.y)); press(); release() }
            advance(0)
            x += 3f
        }
        assertEquals("what was pasted is kept as it is", '\u2066', value.text[5])
    }

    private class Walk(val isolates: List<String>, val failures: List<String>)

    private companion object {
        val walk: Walk by lazy { walkAll() }

        const val FIELD = "textWalk:field"

        /** Pixels between two clicks along a text's middle line. */
        const val STEP = 10

        /** Pixels between two lines of clicks in a text of more than one line. */
        const val LINE = 12

        /** At most this many lines of clicks per text: the first lines of a long reply say enough. */
        const val MAX_LINES = 4

        val hasText = SemanticsMatcher("has text") {
            it.config.getOrNull(SemanticsProperties.Text) != null || it.config.getOrNull(SemanticsProperties.EditableText) != null
        }

        fun textsOf(node: SemanticsNode): List<String> =
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
                listOfNotNull(node.config.getOrNull(SemanticsProperties.EditableText)?.text)

        fun walkAll(): Walk {
            val isolates = mutableListOf<String>()
            val failures = mutableListOf<String>()
            for (case in Gallery.all) {
                for (language in Language.entries) {
                    val mode = if (language.rtl) ThemeMode.LIGHT else ThemeMode.DARK
                    walkOne(case, mode, language, isolates, failures)
                }
            }
            return Walk(isolates, failures)
        }

        fun walkOne(case: ScreenCase, mode: ThemeMode, language: Language, isolates: MutableList<String>, failures: MutableList<String>) {
            val shot = case.shot(mode, language, wide = true)
            val where = "${case.id} ${if (language.rtl) "he" else "en"}"
            try {
                uiTest(shot.widthPx, shot.heightPx) {
                    setContent {
                        MikeTheme(shot.mode, shot.language, reducedMotion = true) {
                            Box(Modifier.fillMaxSize().background(LocalMikeColors.current.canvas)) { case.content(shot) }
                        }
                    }
                    val nodes = compose.onAllNodes(hasText, useUnmergedTree = true).fetchSemanticsNodes()
                    // A field's own value is what was typed or pasted and stays as it is; the field draws it through
                    // `clickSafe`, and the clicks below prove that. Every other text must hold no isolate.
                    for (node in nodes) {
                        for (text in node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }) {
                            if (text.any { it in '\u2066'..'\u2069' }) isolates += "$where: ${visible(text)}"
                        }
                    }
                    // Clickable texts (merged: a button's label is its text) and every text, by its place on the screen.
                    val clickable = compose.onAllNodes(hasText and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick))
                        .fetchSemanticsNodes().map { it.boundsInRoot }
                    val texts = nodes.map { it.boundsInRoot }
                    val root = compose.onRoot()
                    val screen = Rect(0f, 0f, shot.widthPx.toFloat(), shot.heightPx.toFloat())
                    // All of a case's clicks and drags in one batch: they land on the layout of the first frame, whatever a
                    // click opens, so every text of the case is reached. Clicks close together count as double and triple
                    // clicks, which select a word and a line: more of the paths that ask a text for an offset.
                    root.performMouseInput {
                        for (bounds in clickable) {
                            val box = bounds.intersect(screen)
                            if (box.width < 1f || box.height < 1f) continue
                            val y = box.center.y
                            var x = box.left + 1f
                            while (x < box.right) {
                                moveTo(Offset(x, y)); press(); release()
                                x += STEP
                            }
                        }
                        for (bounds in texts) {
                            val box = bounds.intersect(screen)
                            if (box.width < 2f || box.height < 1f) continue
                            for (y in lines(box)) {
                                moveTo(Offset(box.right - 1f, y)); press(); moveTo(Offset(box.left + 1f, y)); release()
                                moveTo(Offset(box.left + 1f, y)); press(); moveTo(Offset(box.right - 1f, y)); release()
                            }
                        }
                    }
                    advance(0)
                }
            } catch (e: Throwable) {
                var cause: Throwable = e
                while (cause.cause != null && cause.cause !== cause) cause = cause.cause!!
                failures += "$where: ${cause.javaClass.simpleName}: ${cause.message}"
            }
        }

        fun lines(box: Rect): List<Float> {
            val count = (box.height / LINE).toInt().coerceIn(1, MAX_LINES)
            return if (count == 1) listOf(box.center.y) else (0 until count).map { box.top + LINE / 2f + it * LINE }
        }

        fun visible(text: String): String = buildString {
            for (c in text.take(80)) if (c in '\u2066'..'\u2069' || c in '\u202A'..'\u202E' || c == '\u200E' || c == '\u200F') append("<%04X>".format(c.code)) else append(c)
        }
    }
}
