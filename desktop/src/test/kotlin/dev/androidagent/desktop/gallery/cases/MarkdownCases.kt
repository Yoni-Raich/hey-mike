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


package dev.androidagent.desktop.gallery.cases

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.markdown.MarkdownText
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.desktop.theme.MikeDimens

/**
 * The pictures of Markdown replies and code blocks (task B3): the reply body of P09 and P14, alone,
 * in the reply column's widths (760, and 448 for a narrow pane). Every case is a part: what is
 * around a reply is the messages group's.
 */
object MarkdownCases : CaseList {
    private fun part(wideHeight: Int, narrowHeight: Int = wideHeight) =
        Frame.Part(DpSize(760.dp, wideHeight.dp), DpSize(448.dp, narrowHeight.dp))

    @Composable
    private fun Reply(text: String, streaming: Boolean = false, highlights: List<IntRange> = emptyList(), current: Int = -1) {
        Box(Modifier.padding(MikeDimens.space16)) {
            MarkdownText(text, streaming = streaming, highlights = highlights, currentHighlight = current)
        }
    }

    private val english = """
        # Fixing the sign-up form

        The form crashed when the **age field** was empty. I changed *one* function in `AgeField.kt` and added a test; ~~the old check~~ is gone. See the [Kotlin guide](https://kotlinlang.org/docs/null-safety.html).

        ## What changed

        - Parse the age with `toIntOrNull()`
        - Show a message when it is missing
          - in the field itself
          - and in the summary
        - [x] Unit test for an empty field
        - [ ] Check the layout in Hebrew

        1. Pull the branch
        2. Run the tests
        3. Open the form

        > Ask before deleting anything outside the project folder.

        ### Results

        | Test | Time | Result |
        |:-----|-----:|:------:|
        | emptyAge | 12 ms | pass |
        | validAge | 9 ms | pass |

        ---

        #### The new function

        ```kotlin
        fun parseAge(text: String): Int? = text.trim().toIntOrNull() // null when empty
        ```

        Raw HTML stays text: <b>bold</b>. An image is never loaded: ![screenshot of the form](https://example.com/form.png)
    """.trimIndent()

    private val hebrew = """
        # תיקון טופס ההרשמה

        הטופס קרס כששדה **הגיל** היה ריק. שיניתי פונקציה *אחת* ב-`AgeField.kt` והוספתי בדיקה; ~~הבדיקה הישנה~~ הוסרה. פרטים ב[מדריך של Kotlin](https://kotlinlang.org/docs/null-safety.html).

        ## מה השתנה

        - קריאת הגיל עם `toIntOrNull()`
        - הודעה כשהגיל חסר
          - בשדה עצמו
          - ובסיכום
        - [x] בדיקה לשדה ריק
        - [ ] בדיקת הפריסה באנגלית

        1. למשוך את הענף
        2. להריץ את הבדיקות
        3. לפתוח את הטופס

        > לשאול לפני מחיקה של כל דבר מחוץ לתיקיית הפרויקט.

        ### תוצאות

        | בדיקה | זמן | תוצאה |
        |:-----|-----:|:------:|
        | emptyAge | 12 ms | עברה |
        | validAge | 9 ms | עברה |

        ---

        #### הפונקציה החדשה

        ```kotlin
        fun parseAge(text: String): Int? = text.trim().toIntOrNull() // null כשהשדה ריק
        ```

        HTML נשאר טקסט: <b>מודגש</b>. תמונה לא נטענת: ![צילום של הטופס](https://example.com/form.png)
    """.trimIndent()

    private val mixed = """
        מצאתי את הבעיה ב-`SessionRunQueue.kt`: הפונקציה `resume()` רצה לפני ש-`pause()` סיימה. הרצתי `./gradlew :core:test --rerun-tasks` ו-12 מתוך 14 בדיקות עברו תוך 3.5 שניות.

        הדוח נשמר ב-C:\Users\dana\Projects\hey-mike\notes.md, לצד ./build/reports/tests/index.html.

        בפרק 2 של המדריך, עונה 1: ההגדרות נמצאות ב-`settings.gradle.kts`.

        - להריץ `npm test` שוב
        - Team Standup at 10:30
        - לבדוק את 3 הקבצים ששונו

        In English: the fix is in `core/src/main/kotlin/dev/androidagent/core/SessionRunQueue.kt`, line 88.
    """.trimIndent()

    private val languages = """
        ```kotlin
        @Test fun parses() { val age = parseAge(" 42 ") /* trims */ ; check(age == 42) }
        ```
        ```java
        public static int twice(int n) { return n * 2; } // doubles
        ```
        ```javascript
        const total = items.reduce((sum, x) => sum + x.price, 0); // `${'$'}{total}`
        ```
        ```typescript
        interface Item { name: string; price: number }
        ```
        ```python
        def greet(name: str) -> str:
            return f"Hello, {name}"  # friendly
        ```
        ```json
        {"name": "hey-mike", "version": 12, "debug": false, "tags": null}
        ```
        ```bash
        ./gradlew :desktop:test --no-daemon | tee "${'$'}HOME/test.log" # run all
        ```
        ```powershell
        Get-ChildItem ${'$'}env:TEMP -Filter *.log | Remove-Item -WhatIf # preview
        ```
        ```html
        <a href="https://example.com" class="link">Example</a> <!-- footer -->
        ```
        ```diff
        @@ -1,3 +1,3 @@
        -val age = text.toInt()
        +val age = text.trim().toIntOrNull()
         return age
        ```
        ```cobol
        DISPLAY 'NO COLOURS FOR A LANGUAGE MIKE DOES NOT KNOW'.
        ```
    """.trimIndent()

    private val wide = """
        The results of every run this week:

        | Run | Started | Duration | Tests | Passed | Failed | Skipped | Machine | Branch |
        |:----|:--------|---------:|------:|-------:|-------:|--------:|:--------|:-------|
        | 1 | Monday 09:12 | 4 m 12 s | 1,204 | 1,198 | 6 | 0 | build-agent-windows-01 | feat/mike-desktop |
        | 2 | Tuesday 14:40 | 3 m 58 s | 1,204 | 1,204 | 0 | 0 | build-agent-windows-02 | feat/mike-desktop-2d |

        ```bash
        ./gradlew :desktop:test :node-contract:test :node-testkit:test :ui-logic:test :ui-logic:animalsnifferMain :app:testDevDebugUnitTest :app:assembleDevDebug --no-daemon
        ```
    """.trimIndent()

    private val streamingText = """
        The cause is in the parser. Here is the fix:

        ```kotlin
        fun parseAge(text: String): Int? {
            val trimmed = text.trim()
            return trim
    """.trimIndent()

    private val find = """
        The **age** field accepts an empty age now: `parseAge("")` returns null, and the form shows "Enter your age".

        - The age is trimmed first
        - A negative age is refused

        ```kotlin
        val age = parseAge(text) ?: return showMissingAge()
        ```
    """.trimIndent()

    private fun matches(text: String, word: String): List<IntRange> =
        Regex(Regex.escape(word), RegexOption.IGNORE_CASE).findAll(text).map { it.range }.toList()

    override val all: List<ScreenCase> = listOf(
        appCase(
            "markdown/blocks", listOf("P09", "P14"),
            listOf(
                "Headings 20, 16, 15 and 14 in 600; paragraphs 15/24 in `text`; 12 between blocks (mockup `.reply p`).",
                "Inline code mono 13 on a `sunken` box with a `line` border, radius 6; the link teal and underlined, its host `kotlinlang.org` after it in `text-3`.",
                "Bullets in a 22 room (•, then ◦ for the nested list), task boxes 14 (done: `accent` with a check), numbers `1.` to `3.`.",
                "The quote: a 3 `line-strong` bar at the start, its text `text-2`.",
                "The table: `line` border, radius 12, the header on `surface` in 600; Time right-aligned, Result centred.",
                "The rule is 1 `line`; the code block is `sunken`, radius 12, a 32 header with `kotlin` and Copy, mono 13/20 with keyword, function, number and comment colours.",
                "Raw HTML is shown as text; the image is `Image: screenshot of the form` as a link, nothing loaded.",
            ),
            frame = part(1250, 1500),
        ) { Reply(english) },
        appCase(
            "markdown/blocks-hebrew", listOf("P09", "P14"),
            listOf(
                "Every Hebrew block reads right to left and aligns right, in the English window too; headings on the right.",
                "List bullets, numbers (`.1`) and task boxes sit on the right of their items; the nested list is indented from the right.",
                "The quote's bar is on the right; the table runs right to left (בדיקה is the right column), Time is still right-aligned as its Markdown says.",
                "Inline code (`AgeField.kt`, `toIntOrNull()`) stays left to right inside the Hebrew line, punctuation on the Hebrew side.",
                "The code block stays left to right and left-aligned, `kotlin` at its left and Copy (העתקה in Hebrew) at its right; the Hebrew comment reads correctly inside it.",
                "The link `מדריך של Kotlin` shows `(kotlinlang.org)` after it, left to right inside the parentheses.",
            ),
            frame = part(1250, 1550),
        ) { Reply(hebrew) },
        appCase(
            "markdown/mixed", listOf("P09", "P14"),
            listOf(
                "A Hebrew reply with an English path, a command and numbers: `./gradlew :core:test --rerun-tasks` reads left to right as one piece.",
                "`12 מתוך 14` and `3.5 שניות` keep their order; `ב-` stays joined to the code after it.",
                "The Windows path and `./build/reports/tests/index.html` read left to right; the comma after the path is on the Hebrew side.",
                "`בפרק 2` and `עונה 1:` never break between the word and its number.",
                "The list with one English item (`Team Standup at 10:30`) is right to left as a whole, bullets on the right.",
                "The last paragraph is English: left-aligned, left to right.",
            ),
            frame = part(560, 760),
        ) { Reply(mixed) },
        appCase(
            "markdown/languages", listOf("P14"),
            listOf(
                "One code block per language: Kotlin, Java, JavaScript, TypeScript, Python, JSON, shell, PowerShell, HTML, diff, and one Mike does not know.",
                "Keywords `kw` (blue), strings `str` (green), comments `com` (grey), function names and variables `fn` (warm), numbers `num` (amber).",
                "Diff: the removed line on `failed-bg`, the added line on `done-bg`, across the whole block; `@@` in `kw`.",
                "The unknown language is plain `text` with its name in the header.",
            ),
            frame = part(1500, 1700),
        ) { Reply(languages) },
        appCase(
            "markdown/wide", listOf("P14"),
            listOf(
                "The nine-column table is wider than the reply: it is cut at the reply's edge and scrolls sideways, with a thin scrollbar under it.",
                "Columns fit their widest cell; Duration to Skipped are right-aligned as their Markdown says.",
                "The long command does not wrap: the code block scrolls sideways, its scrollbar at the bottom.",
            ),
            frame = part(420),
        ) { Reply(wide) },
        appCase(
            "markdown/streaming", listOf("P14"),
            listOf(
                "A reply still arriving, cut inside a code fence: the open fence is drawn as a code block with its header, the last line unfinished.",
                "Nothing jumps: the block looks as it will when the fence closes.",
            ),
            frame = part(300),
        ) { Reply(streamingText, streaming = true) },
        appCase(
            "markdown/find", listOf("P14"),
            listOf(
                "Find `age`: every match on `needs-bg`; the current one (the second) on `needs` with `on-primary` text.",
                "A match inside bold, inside inline code, in a list item and inside the code block is painted there too.",
            ),
            frame = part(380, 460),
        ) {
            val ranges = matches(find, "age")
            Reply(find, highlights = ranges, current = 1)
        },
    )
}
