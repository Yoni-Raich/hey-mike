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

package dev.androidagent.uilogic

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.FAILED_RUN
import dev.androidagent.core.FAILED_STEP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunFailuresTest {
    private fun row(id: String, role: String, text: String = id, state: String = "complete", files: List<String> = emptyList()) =
        ChatMessage(id, "s", role, text, 0L, state = state, attachmentPaths = files)
    private val asked = row("u", "user", "Book a table")
    private val broke = row("e", "system", "The engine stopped", FAILED_RUN)

    @Test fun theLastFailureStandsUntilSomethingIsSentAfterIt() {
        assertEquals(broke, currentFailure(listOf(asked, broke), running = false))
        assertEquals("a later note does not hide it", broke, currentFailure(listOf(asked, broke, row("n", "system")), running = false))
        assertNull(currentFailure(listOf(asked, broke), running = true))
        assertNull(currentFailure(listOf(asked, broke, row("u2", "user")), running = false))
        assertNull(currentFailure(emptyList(), running = false))
    }

    @Test fun aStepThatFailedAndAUsageLimitGetNoCard() {
        assertNull(currentFailure(listOf(asked, row("s", "system", "x", FAILED_STEP)), running = false))
        assertNull(currentFailure(listOf(asked, row("l", "system", "You've hit your usage limit", FAILED_RUN)), running = false))
    }

    @Test fun onlyAMessageThatCanBePutBackWholeIsOffered() {
        assertEquals("Book a table", failedPrompt(listOf(asked, row("a", "assistant"), broke), broke))
        assertNull(failedPrompt(listOf(row("u", "user", "See this", files = listOf("/a.png")), broke), broke))
        assertNull(failedPrompt(listOf(broke), broke))
    }

    @Test fun theBannerSaysAReadableLineAndKeepsTheRawTextApart() {
        val raw = "java.net.UnknownHostException: Unable to resolve host \"chatgpt.com\""
        val banner = bannerText(raw)
        assertFalse(banner.headline, banner.headline.contains("Exception"))
        assertTrue(banner.canPrepare)
        assertEquals(raw, banner.detail)
        val own = bannerText("Choose a folder first.")
        assertEquals("Choose a folder first.", own.headline)
        assertNull(own.detail)
        assertFalse(own.canPrepare)
    }
}
