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
package dev.androidagent.core

/**
 * A prompt that names files at its end, for an engine that takes only pictures as such: the
 * [words] the user typed, and the [files] by the paths the agent reads them at.
 */
data class PromptFiles(val words: String, val files: List<String>) {
    companion object {
        /** What stands between the words and the files, up to where the files are. */
        const val MARK = "\n\nAttached files "
        private val places = listOf("on this computer:", "in this session:")

        fun write(words: String, files: List<String>, onComputer: Boolean): String =
            if (files.isEmpty()) words else words + MARK + (if (onComputer) places[0] else places[1]) + "\n" + files.joinToString("\n")

        /** The parts of a stored [prompt]. Anything not written by [write] is all words. */
        fun read(prompt: String): PromptFiles {
            val at = prompt.lastIndexOf(MARK)
            val lines = if (at < 0) emptyList() else prompt.substring(at + MARK.length).lines()
            if (lines.size < 2 || lines[0] !in places || lines.any { it.isBlank() }) return PromptFiles(prompt, emptyList())
            return PromptFiles(prompt.substring(0, at), lines.drop(1))
        }
    }
}
