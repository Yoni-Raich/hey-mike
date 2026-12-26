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

import org.junit.Assert.assertEquals
import org.junit.Test

class PromptFilesTest {
    @Test fun aPromptGivesItsWordsAndFilesBack() {
        for (computer in listOf(true, false)) {
            val files = listOf("C:/in/plan 2.pdf", "/data/a.txt")
            assertEquals(PromptFiles("Read\n\nthese", files), PromptFiles.read(PromptFiles.write("Read\n\nthese", files, computer)))
        }
        assertEquals("Hi", PromptFiles.write("Hi", emptyList(), onComputer = true))
    }

    @Test fun wordsThatOnlyLookLikeItStayWords() {
        for (text in listOf("Hi", "A\n\nAttached files on this computer:", "A\n\nAttached files are missing:\n/a", "A\n\nAttached files in this session:\n/a\n\nand more"))
            assertEquals(PromptFiles(text, emptyList()), PromptFiles.read(text))
    }
}
