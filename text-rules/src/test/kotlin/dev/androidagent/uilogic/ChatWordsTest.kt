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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The words both apps show for the same state of a chat. */
class ChatWordsTest {
    @Test fun theRunLineSaysWhatHappensNow() {
        fun line(status: String, writing: Boolean = false) = runLine(RunMoment.WORKING, status, writing)
        assertEquals("Starting…", runLine(RunMoment.STARTING, "Starting"))
        assertEquals("Stopping…", runLine(RunMoment.STOPPING, "read ui"))
        assertEquals("Thinking…", line("Thinking"))
        assertEquals("Thinking…", line(""))
        assertEquals("Thinking…", line("Ready"))
        assertEquals("Working…", line("Working"))
        // Mike's own tool, by its name.
        assertEquals("Reading the screen", line("read ui"))
        assertEquals("Using remember capability", line("remember capability"))
        // An engine's step, by its title: Codex and Claude Code name the same step differently.
        assertEquals("Running a command", line("Command execution"))
        assertEquals("Running a command", line("Run command"))
        assertEquals("Reading a file", line("Read file"))
        assertEquals("Changing files", line("File change"))
        assertEquals("Searching the web", line("Web search"))
        // A sentence stays as it is.
        assertEquals("Waiting for approval", line("Waiting for approval"))
        assertEquals("Compacting the chat", line("Compacting the chat"))
    }

    @Test fun whileTheReplyIsWrittenTheLineSaysSoUnlessAToolOrACardSaysMore() {
        fun line(status: String) = runLine(RunMoment.WORKING, status, writing = true)
        assertEquals("Writing…", line("Thinking"))
        assertEquals("Writing…", line("Working"))
        assertEquals("Reading the screen", line("read ui"))
        assertEquals("Waiting for approval", line("Waiting for approval"))
    }

    @Test fun aStoredToolStepIsKnownByItsNameAndASentenceIsNot() {
        assertEquals("ask_user", storedToolName("ask_user: core"))
        assertEquals("show_ui", storedToolName("show_ui:"))
        assertEquals("jev", storedToolName("jev: {\"ok\":true}"))
        assertNull(storedToolName("Ran git status\nOn branch main"))
        assertNull(storedToolName("https://example.invalid"))
        assertNull(storedToolName("Error: no such file"))
        assertEquals("Asked you", toolStepLabel("ask_user"))
        assertEquals("Worked with subagents", toolStepLabel("session_agents"))
    }

    @Test fun usingAMessageAgainNeverReplacesWhatIsTyped() {
        assertEquals("Fix the form", intoDraft("", "Fix the form"))
        assertEquals("Fix the form", intoDraft("  \n", "Fix the form"))
        assertEquals("Also this\n\nFix the form", intoDraft("Also this ", "Fix the form"))
        assertEquals("pressing twice adds nothing", "Also this\n\nFix the form", intoDraft("Also this\n\nFix the form", "Fix the form"))
    }

    @Test fun aQuestionSaysHowToAnswerInWords() {
        assertEquals("Type your answer below", ChatWords.answerHint(0))
        assertEquals("Or type your own answer below", ChatWords.answerHint(3))
    }

    @Test fun theClockCountsInMinutesAndThenHours() {
        assertEquals("0:00", runClock(-5))
        assertEquals("0:07", runClock(7_900))
        assertEquals("3:12", runClock(192_000))
        assertEquals("1:03:12", runClock(3_792_000))
    }
}
