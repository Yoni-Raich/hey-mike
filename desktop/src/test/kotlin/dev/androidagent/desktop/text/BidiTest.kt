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

package dev.androidagent.desktop.text

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import dev.androidagent.desktop.testing.keepPicture
import dev.androidagent.desktop.testing.Picture
import dev.androidagent.desktop.testing.picture
import dev.androidagent.desktop.testing.renderToPng
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.desktop.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Direction, checked on the laid-out text and on the picture. What the sources of Compose 1.8.2
 * say (ui-text, skikoMain): a paragraph's direction is its first strong letter outside any
 * isolate (`CharHelpers.skiko.kt`, `firstStrongDirectionType`); with none, `TextDirection.Content`
 * falls back to the layout direction (`TextStyle.kt`, `resolveTextDirection`). The isolates
 * themselves are resolved by Skia's paragraph through ICU.
 */
class BidiTest {
    private val style = MikeType.body.copy(fontSize = 20.sp, lineHeight = 28.sp)

    @Test
    fun `a path inside a Hebrew line keeps its order`() {
        val path = "C:\\Users\\me\\a b\\x.kt"
        val text = "קובץ " + Bidi.ltr(path, rtl = true) + " נשמר"
        val layout = measure(text, LayoutDirection.Rtl)

        val saved = layout.box(text.indexOf("קובץ"), 4)
        val keptWord = layout.box(text.indexOf("נשמר"), 4)
        val drive = layout.box(text.indexOf("C:"), 2)
        val file = layout.box(text.indexOf("x.kt"), 4)
        val a = layout.box(text.indexOf("a b"), 1)
        val b = layout.box(text.indexOf("a b") + 2, 1)

        assertTrue("C: $drive is not left of x.kt $file", drive.right <= file.left)
        assertTrue("a $a is not left of b $b", a.right <= b.left)
        assertTrue("the path is not left of the first Hebrew word", file.right <= saved.left)
        assertTrue("the path is not right of the last Hebrew word", keptWord.right <= drive.left)

        val png = renderToPng(600, 60) { Line(text, Language.HEBREW) }
        keepPicture("bidi-path-in-hebrew", png)
        val ink = picture(png).inkBounds(MikeColors.Light.canvas.toArgb())!!
        assertTrue("a Hebrew line starts at the right edge: $ink", ink.right > 580 && ink.left > 100)
    }

    @Test
    fun `a trailing neutral stays with its code`() {
        // Without the embedding, the two dots resolve to the Hebrew direction and jump to the
        // other side of `cd`.
        val text = "הרצתי " + Bidi.ltr("cd ..", rtl = true) + " בתיקייה"
        val layout = measure(text, LayoutDirection.Rtl)

        val cd = layout.box(text.indexOf("cd"), 2)
        val dots = layout.box(text.indexOf(".."), 2)
        assertTrue("`..` $dots is not right of `cd` $cd", cd.right <= dots.left)
    }

    @Test
    fun `a full stop after code at the end of a Hebrew line sits at the line's left end`() {
        val text = "את השינויים שלחתי עם " + Bidi.ltr("git push", rtl = true) + "."
        val layout = measure(text, LayoutDirection.Rtl)

        val hebrew = layout.box(text.indexOf("עם"), 2)
        val git = layout.box(text.indexOf("git"), 3)
        val push = layout.box(text.indexOf("push"), 4)
        val stop = layout.box(text.lastIndexOf('.'), 1)

        assertTrue("the code reads left to right: git $git, push $push", git.right <= push.left)
        assertTrue("the code $push is not left of the Hebrew $hebrew", push.right <= hebrew.left)
        assertTrue("the full stop $stop is not left of the code $git", stop.right <= git.left)
        val leftmost = (0 until text.length).map { layout.getBoundingBox(it) }.filter { it.width > 0f }.minOf { it.left }
        assertEquals("the full stop is not at the line's left end", leftmost, stop.left, 0.5f)
    }

    @Test
    fun `a percentage and a number in a Hebrew line keep the Hebrew word order`() {
        val text = "הורדו 42% מתוך 3 קבצים"
        val layout = measure(text, LayoutDirection.Rtl)

        val downloaded = layout.box(text.indexOf("הורדו"), 5)
        val four = layout.box(text.indexOf("4"), 1)
        val two = layout.box(text.indexOf("2"), 1)
        val percent = layout.box(text.indexOf("%"), 1)
        val outOf = layout.box(text.indexOf("מתוך"), 4)
        val three = layout.box(text.indexOf("3"), 1)
        val files = layout.box(text.indexOf("קבצים"), 5)

        // `42%` is one unit: the digits left to right, the sign on the number's right.
        assertTrue("4 $four is not left of 2 $two", four.right <= two.left)
        assertTrue("% $percent is not right of 42 $two", two.right <= percent.left)
        // The words in the Hebrew order, from the right.
        assertTrue("42% is not left of the first word", percent.right <= downloaded.left)
        assertTrue("מתוך is not left of 42%", outOf.right <= four.left)
        assertTrue("3 is not left of מתוך", three.right <= outOf.left)
        assertTrue("קבצים is not left of 3", files.right <= three.left)
    }

    @Test
    fun `an English title in a Hebrew window starts at the right edge but reads left to right`() {
        val title = Bidi.auto("Release v0.9.0", rtl = true)

        uiTest(400, 60) {
            var layout: TextLayoutResult? = null
            setContent {
                MikeTheme(ThemeMode.LIGHT, Language.HEBREW) {
                    BasicText(
                        title,
                        style = style.copy(color = LocalMikeColors.current.text),
                        modifier = Modifier.fillMaxWidth().background(LocalMikeColors.current.canvas),
                        onTextLayout = { layout = it },
                    )
                }
            }
            val r = layout!!.box(title.indexOf("R"), 1)
            val zero = layout!!.box(title.lastIndexOf("0"), 1)
            assertTrue("reads left to right: R $r, last 0 $zero", r.right <= zero.left)

            val png = png()
            keepPicture("bidi-english-title-in-hebrew", png)
            val ink = picture(png).inkBounds(MikeColors.Light.canvas.toArgb())!!
            assertTrue("starts at the right edge: $ink", ink.right > 380 && ink.left > 150)
        }
    }

    @Test
    fun `a Hebrew paragraph and an English paragraph in one column align to opposite edges`() {
        for (window in Language.entries) uiTest(400, 120) {
            setContent {
                MikeTheme(ThemeMode.LIGHT, window) {
                    val colors = LocalMikeColors.current
                    Column(Modifier.fillMaxSize().background(colors.canvas)) {
                        BasicText("שלום עולם", Modifier.fillMaxWidth().testTag("he"), style.copy(color = colors.text))
                        BasicText("Hello world", Modifier.fillMaxWidth().testTag("en"), style.copy(color = colors.text))
                    }
                }
            }
            val png = png()
            keepPicture("bidi-two-paragraphs-${window.name.lowercase()}", png)
            val pic = picture(png)
            val he = compose.onNodeWithTag("he").getBoundsInRoot()
            val en = compose.onNodeWithTag("en").getBoundsInRoot()
            val heInk = inkInRows(pic, he.top.value.toInt(), he.bottom.value.toInt())
            val enInk = inkInRows(pic, en.top.value.toInt(), en.bottom.value.toInt())
            assertTrue("$window: Hebrew $heInk is not at the right", heInk.first > 200 && heInk.second > 380)
            assertTrue("$window: English $enInk is not at the left", enInk.first < 20 && enInk.second < 200)
        }
    }

    @Test
    fun `isolate marks draw nothing`() {
        fun draw(text: String) = picture(renderToPng(300, 40) { Line(text, Language.ENGLISH) }).argb
        assertTrue(draw("abc").contentEquals(draw("\u2066abc\u2069")))
        assertTrue(draw("abc").contentEquals(draw("\u2068abc\u2069")))
    }

    @Test
    fun `ltr and auto write an embedding closed with the line's mark, never an isolate`() {
        assertEquals("\u200F\u202AC:\\x\u202C\u200F", Bidi.ltr("C:\\x", rtl = true))
        assertEquals("\u200E\u202AC:\\x\u202C\u200E", Bidi.ltr("C:\\x", Language.ENGLISH))
        assertEquals("\u200F\u202ARelease\u202C\u200F", Bidi.auto("Release", Language.HEBREW))
        assertEquals("\u200E\u202Bשלום?\u202C\u200E", Bidi.auto("שלום?", rtl = false))
        assertEquals("a \u202Ab\u202C", Bidi.safe("a \u2066b\u2069"))
        assertEquals("a b", Bidi.clean("\u200Fa\u00A0\u2066b\u2069\u202C"))
    }

    @Test
    fun `a path inside a Hebrew sentence is not turned around (task W, A6)`() {
        // The first-run note of the Codex card: `~/.codex` was drawn `codex./~`.
        val text = "\u200Fהכניסה שלך ל-" + Bidi.ltr("Codex CLI", rtl = true) + " בתיקייה " + Bidi.ltr("~/.codex", rtl = true) + " לא משתנה."
        val layout = measure(text, LayoutDirection.Rtl)

        val tilde = layout.box(text.indexOf("~"), 1)
        val slash = layout.box(text.indexOf("/"), 1)
        val codex = layout.box(text.indexOf(".codex") + 1, 5)
        val folder = layout.box(text.indexOf("בתיקייה"), 7)
        val stays = layout.box(text.indexOf("לא"), 2)
        assertTrue("~ $tilde is not left of / $slash", tilde.right <= slash.left)
        assertTrue("/ $slash is not left of codex $codex", slash.right <= codex.left)
        assertTrue("the path is not left of the word before it", codex.right <= folder.left)
        assertTrue("the path is not right of the word after it", stays.right <= tilde.left)
    }

    @Test
    fun `the first-run vault note draws ~ slash codex in that order in a Hebrew window`() = uiTest(900, 60) {
        val text = dev.androidagent.desktop.firstrun.FirstRunStringsHe.vaultNote
        var layout: TextLayoutResult? = null
        setContent {
            MikeTheme(ThemeMode.LIGHT, Language.HEBREW) {
                androidx.compose.material3.Text(text, style = MikeType.caption, onTextLayout = { layout = it })
            }
        }
        val l = layout!!
        val at = text.indexOf("~/.codex")
        val boxes = (at until at + 8).map { l.getBoundingBox(it).left }
        assertTrue("~/.codex drawn in order: $boxes", boxes.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun `a Hebrew question inside an English line keeps its question mark at its own end (task W, A6)`() {
        // The list's status line: `Asks: ?באיזה חודש…` had the mark on the wrong side.
        val question = "באיזה חודש אתם מתכננים לצאת?"
        val text = "Asks: " + Bidi.auto(question, rtl = false) + " · 3 min"
        val layout = measure(text, LayoutDirection.Ltr)

        val asks = layout.box(text.indexOf("Asks"), 4)
        val first = layout.box(text.indexOf("באיזה"), 5)
        val last = layout.box(text.indexOf("לצאת"), 4)
        val mark = layout.box(text.indexOf('?'), 1)
        val three = layout.box(text.indexOf('3'), 1)
        assertTrue("the question is not right of Asks", asks.right <= mark.left)
        assertTrue("the question's first word $first is not at its right end", last.right <= first.left)
        assertTrue("? $mark is not at the question's left end, after its last word $last", mark.right <= last.left)
        assertTrue("the time $three is not after the question", first.right <= three.left)
    }

    @Test
    fun `middle keeps both ends`() {
        val path = "C:\\Users\\me\\projects\\recipe-box\\src\\main"
        val short = Bidi.middle(path, 24)
        assertTrue(short, short.startsWith("C:\\"))
        assertTrue(short, short.endsWith("main"))
        assertEquals(short, 1, short.count { it == '…' })
        assertTrue(short, short.length <= 24)
        assertEquals(24, short.length)

        assertEquals("C:\\short", Bidi.middle("C:\\short", 24))
        assertEquals(path, Bidi.middle(path, path.length))
    }

    @Test
    fun `middle never throws on a small max`() {
        assertEquals("", Bidi.middle("abc", 0))
        assertEquals("", Bidi.middle("abc", -3))
        assertEquals("", Bidi.middle("", 0))
        assertEquals("a", Bidi.middle("a", 1))
        assertEquals("…", Bidi.middle("ab", 1))
        assertEquals("…", Bidi.middle("😀", 1))
        assertEquals("", Bidi.middle("", 1))
    }

    @Test
    fun `middle never splits a surrogate pair`() {
        val faces = "\uD83D\uDE00".repeat(20) // 20 emoji, 40 chars
        for (max in 2..39) {
            val short = Bidi.middle(faces, max)
            assertTrue("max $max: ${short.length}", short.length <= max)
            assertFalse("max $max split a pair", short.withIndex().any { (i, c) ->
                (c.isHighSurrogate() && (i + 1 >= short.length || !short[i + 1].isLowSurrogate())) ||
                    (c.isLowSurrogate() && (i == 0 || !short[i - 1].isHighSurrogate()))
            })
            assertEquals(1, short.count { it == '…' })
        }
    }

    @Test
    fun `C4 a Hebrew path keeps its folders in order inside a Hebrew line`() {
        val path = "D:\\שולחן העבודה\\טיול לאילת"
        val drawn = Bidi.ltr(Bidi.path(path), rtl = true)
        val layout = measure(drawn, LayoutDirection.Rtl)
        val first = layout.getBoundingBox(drawn.indexOf('ש')).left
        val second = layout.getBoundingBox(drawn.indexOf('ט')).left
        val drive = layout.getBoundingBox(drawn.indexOf('D')).left
        assertTrue("the drive first, at the left: $drive, $first, $second", drive < first && drive < second)
        assertTrue("the first folder before the second, left to right: $first, $second", first < second)
        assertEquals("the marks go when copied", path, Bidi.clean(Bidi.path(path)))
        assertEquals("a Latin path is left as it is", "C:\\Users\\me", Bidi.path("C:\\Users\\me"))
    }

    private fun measure(text: String, direction: LayoutDirection): TextLayoutResult =
        TextMeasurer(createFontFamilyResolver(), Density(1f), direction)
            .measure(text, style, constraints = Constraints(maxWidth = 800))

    /** The box of [count] characters from [start], joined. */
    private fun TextLayoutResult.box(start: Int, count: Int): Rect {
        require(start >= 0)
        return (start until start + count).map { getBoundingBox(it) }.reduce { a, b ->
            Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
        }
    }

    /** The leftmost and rightmost ink column between two rows. */
    private fun inkInRows(pic: Picture, top: Int, bottom: Int): Pair<Int, Int> {
        val ground = MikeColors.Light.canvas.toArgb()
        var left = pic.width
        var right = -1
        for (y in top until minOf(bottom, pic.height)) for (x in 0 until pic.width) {
            if (pic[x, y] != ground) {
                left = minOf(left, x)
                right = maxOf(right, x)
            }
        }
        return left to right
    }

    @androidx.compose.runtime.Composable
    private fun Line(text: String, language: Language) {
        MikeTheme(ThemeMode.LIGHT, language) {
            val colors = LocalMikeColors.current
            BasicText(text, Modifier.fillMaxSize().background(colors.canvas), style.copy(color = colors.text))
        }
    }
}
