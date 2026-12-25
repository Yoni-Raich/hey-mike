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

package dev.androidagent.app.ui

import dev.androidagent.core.ChatMessage
import org.commonmark.node.OrderedList
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, manifest = Config.NONE)
class ParsedRepliesTest {
    /** Drawing a list counts its start number up inside the parsed page. */
    @Test fun aListStartsAtItsOwnNumberEachTimeItIsDrawn() {
        val renderer = chatMarkdown(RuntimeEnvironment.getApplication(), 0, 1f)
        val text = "3. Read the file\n4. Changed one line\n5. Ran the test"
        val reply = ChatMessage("reply", "chat", "assistant", text, 0)
        repeat(3) {
            ParsedReplies.warm(listOf(reply))
            repeat(2) {
                val page = ParsedReplies.of(text)
                assertEquals(3, (page.firstChild as OrderedList).startNumber)
                renderer.render(page)
            }
        }
    }
}
