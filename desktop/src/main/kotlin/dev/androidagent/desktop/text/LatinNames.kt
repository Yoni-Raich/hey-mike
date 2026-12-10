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

/**
 * The product and technical names written in Latin letters in both languages (the ruling of task
 * A7). Inside a Hebrew sentence such a name needs no wrapping when it is plain letters; a value
 * that comes from data (a model's label, a file name, a path, a command) is always passed through
 * `Bidi`, whatever it is. `StringsTest` lets these names through in Hebrew text and nothing else
 * in Latin letters.
 *
 * A screen task adds a name only by adding one line, under its own group's comment, so the
 * thirteen tasks merge with no conflict.
 */
object LatinNames {
    val all: List<String> = listOf(
        "Mike",
        "Codex",
        "Claude",
        "Claude Code",
        "ChatGPT",
        "GPT",
        "Windows",
        "SSH",
        "Git",
        "GitHub",
        "Markdown",
        "PATH",
        // list (B1)
        // status (B2)
        // markdown (B3)
        // pane (B4)
        // messages (B5)
        // dock (B6)
        // composer (B7)
        // chips (B8)
        "Antigravity",
        // side (B9)
        // firstrun (B10)
        // settings (B11)
        "OpenAI",
        "Anthropic",
        // overlays (B12)
        // attention (B13)
    )
}
