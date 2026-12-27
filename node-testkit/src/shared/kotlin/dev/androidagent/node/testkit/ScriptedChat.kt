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


package dev.androidagent.node.testkit

/**
 * The one chat both apps play to be compared side by side: a message whose last line is [PROMPT].
 * This folder is compiled into `:node-testkit` (the desktop's QA engines) and into the phone's
 * debug build (its scripted engine), so the two cannot drift apart. Titles are those the real
 * engines send; nothing here is run.
 */
object ScriptedChat {
    const val PROMPT = "qa:steps"

    /** One step: [title] and [detail] as an engine reports them, shown as running for [millis]. */
    data class Step(val title: String, val detail: String, val millis: Long, val failed: Boolean = false)

    const val THINKING_MILLIS = 1_000L

    val steps = listOf(
        Step("Read file", "src/main/kotlin/signup/AgeField.kt", 800),
        Step("Run command", "./gradlew :signup:test\n\nAgeFieldTest > an empty age FAILED\n12 tests completed, 1 failed", 2_000, failed = true),
        Step("Edit file", "src/main/kotlin/signup/AgeField.kt\n- val age = text.toInt()\n+ val age = text.toIntOrNull()", 800),
        Step("Run command", "./gradlew :signup:test\n\n12 tests completed", 2_000),
    )

    /** English, code and Hebrew with a path in it: what a reply mixes in practice. */
    val reply = """
        The form failed on an **empty age**. `AgeField.kt` now reads it safely, and all 12 tests pass.

        ```kotlin
        val age = text.toIntOrNull()
        ```

        - An empty field shows the normal hint.
        - A number works as before.

        תיקנתי את הקובץ `src/main/kotlin/signup/AgeField.kt`, ושדה ריק כבר לא מפיל את הטופס.
    """.trimIndent()

    const val REPLY_CHUNKS = 12
}
