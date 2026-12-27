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
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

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
        // A voice message is its words; the recording was only how they were given.
        val spoken = row("u", "user", "Book a table", files = listOf("/x/voice-0f8fad5b-d9cb-469f-a165-70867728950e.m4a"))
        assertEquals("Book a table", failedPrompt(listOf(spoken, broke), broke))
        assertNull(failedPrompt(listOf(broke), broke))
    }

    @Test fun aVoiceMessageNobodyWroteDownIsOfferedAsItsRecording() {
        val path = "/x/voice-0f8fad5b-d9cb-469f-a165-70867728950e.m4a"
        val heard = row("u", "user", "", files = listOf(path))
        assertNull(failedPrompt(listOf(heard, broke), broke))
        assertEquals(path, failedRecording(listOf(heard, broke), broke))
        assertNull("its words are enough", failedRecording(listOf(heard.copy(text = "Book a table"), broke), broke))
        assertNull(failedRecording(listOf(row("p", "user", "", files = listOf("/a.png")), broke), broke))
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

    @Test fun aUsageLimitIsOneShortLineAndItsTime() {
        val zone = ZoneId.of("Asia/Jerusalem")
        fun at(text: String) = ZonedDateTime.of(LocalDateTime.parse(text), zone).toInstant().toEpochMilli()
        val now = at("2026-12-27T00:19:00")
        val said = "You’ve hit your usage limit. Upgrade to Pro (https://chatgpt.com/explore/pro), visit https://chatgpt.com/settings/usage to purchase more credits or try again at "
        val banner = bannerText(said + "Dec 27th, 2026 1:58 AM.", now, zone)
        assertTrue(banner.limit)
        assertEquals("Usage limit reached", banner.headline)
        assertNull("no addresses and no raw text", banner.detail)
        assertEquals(at("2026-12-27T01:58:00"), banner.resetsAt)
        assertEquals(at("2026-12-27T13:05:00"), bannerText(said + "1:05 PM.", now, zone).resetsAt)
        assertNull(bannerText("You've hit your usage limit.", now, zone).resetsAt)
        assertNull(bannerText(said + "Dec 41st, 2026 1:58 AM.", now, zone).resetsAt)
    }
}
