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

package dev.androidagent.node

import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The one rule for a path relative to a chat's root, as [FileRef] and [Query.Files] hold it. */
class RelativePathTest {
    private fun fileRef(path: String) = FileRef(chatId = "c", root = FileRoot.PROJECT, path = path, name = "a.txt", sizeBytes = 1)
    private fun files(folder: String) = Query.Files(chatId = "c", root = FileRoot.PROJECT, folder = folder)

    /** Both types refuse [path]. */
    private fun assertRefused(path: String) {
        assertThrows(path, IllegalArgumentException::class.java) { requireRelativePath(path) }
        assertThrows(path, IllegalArgumentException::class.java) { fileRef(path) }
        assertThrows(path, IllegalArgumentException::class.java) { files(path) }
    }

    @Test fun aLeadingSlashIsRefused() = assertRefused("/etc/passwd")

    /** `\` and `:` are legal in file names on a phone, macOS and Linux; the node resolves the path itself. */
    @Test fun aBackslashAColonAndADriveLikeSegmentAreAllowed() {
        assertEquals("Screenshot 12:30.png", fileRef("Screenshot 12:30.png").path)
        assertEquals("src/a:b.txt", fileRef("src/a:b.txt").path)
        assertEquals("src\\a.txt", fileRef("src\\a.txt").path)
        assertEquals("C:/Windows/win.ini", fileRef("C:/Windows/win.ini").path)
        assertEquals("a:b/c", files("a:b/c").folder)
    }

    @Test fun aChatStateWithAColonInAFileNameIsReadable() {
        val file = fileRef("shots/Screenshot 12:30.png")
        val state = ChatState(chatId = "c", staged = listOf(file))
        assertEquals(state, ContractJson.decodeFromString<ChatState>(ContractJson.encodeToString(ChatState.serializer(), state)))
    }

    @Test fun aNulIsRefused() = assertRefused("src/a\u0000.txt")

    @Test fun anEmptySegmentIsRefused() {
        assertRefused("src//a.txt")
        assertRefused("src/")
    }

    @Test fun aDotSegmentIsRefused() = assertRefused("src/./a.txt")

    @Test fun aParentSegmentIsRefused() {
        assertRefused("src/../../a.txt")
        assertRefused("..")
    }

    @Test fun ordinaryPathsAreAllowed() {
        assertEquals("src/..a.txt", fileRef("src/..a.txt").path)
        assertEquals("..a.txt", fileRef("..a.txt").path)
        assertEquals("a/b", files("a/b").folder)
    }

    @Test fun theEmptyPathIsTheRootForAFolderButNeverAFile() {
        requireRelativePath("")
        assertEquals("", files("").folder)
        assertThrows(IllegalArgumentException::class.java) { fileRef("") }
    }

    @Test fun decodingABadPathThrows() {
        assertThrows(IllegalArgumentException::class.java) {
            ContractJson.decodeFromString<FileRef>("""{"chatId":"c","root":"CHAT","path":"../x","name":"x","sizeBytes":1}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ContractJson.decodeFromString<Query>("""{"type":"files","chatId":"c","root":"CHAT","folder":"../x"}""")
        }
    }
}
