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

package dev.androidagent.node.local

import dev.androidagent.core.ChatMeta
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.SavedResult
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunViewsTest {
    private val idle = chatFacts()

    @Test
    fun `the result after a restart comes from the saved one`() {
        val saved = idle.copy(meta = ChatMeta(lastResult = SavedResult(RunOutcome.UNKNOWN, 700, "run-9", "Mike closed while this ran.")))
        val view = runViewOf(saved, null)
        assertEquals(RunStage.IDLE, view.stage)
        assertEquals(RunResult.UNCERTAIN, view.result)
        assertEquals("run-9", view.runId)
        assertEquals("Mike closed while this ran.", view.failure)
        assertEquals(RunResult.COMPLETED, runViewOf(idle.copy(meta = ChatMeta(lastResult = SavedResult(RunOutcome.COMPLETED, 700))), null).result)
        assertEquals(true, runViewOf(idle.copy(meta = ChatMeta(lastResult = SavedResult(RunOutcome.STOPPED, 700))), null).stopConfirmed)
        // A run seen since start-up outranks it; a live run has no result at all.
        assertEquals(RunResult.STOPPED, runViewOf(saved.copy(outcome = stopped()), null).result)
        assertNull(runViewOf(saved.copy(run = live(RunPhase.THINKING)), null).result)
        // A chat that never ran has none.
        assertNull(runViewOf(idle, null).result)
    }

    @Test
    fun `an unconfirmed stop has stage STOPPING and stopConfirmed false`() {
        val view = runViewOf(idle.copy(run = live(RunPhase.STOPPING, stopConfirmed = false)), null)
        assertEquals(RunStage.STOPPING, view.stage)
        assertEquals(false, view.stopConfirmed)
        assertNull(view.result)
        assertTrue(view.active)
        // Only while stopping or after a stop.
        assertNull(runViewOf(idle.copy(run = live(RunPhase.THINKING, stopConfirmed = false)), null).stopConfirmed)
        assertNull(runViewOf(idle.copy(outcome = completed()), null).stopConfirmed)
        assertEquals(true, runViewOf(idle.copy(outcome = stopped()), null).stopConfirmed)
        val unconfirmed = stopped().copy(stopConfirmed = false)
        assertEquals(false, runViewOf(idle.copy(outcome = unconfirmed), null).stopConfirmed)
        assertEquals(RunResult.UNCERTAIN, runViewOf(idle.copy(outcome = unconfirmed), null).result)
    }

    @Test
    fun `a limit stop carries its failure sentence`() {
        val facts = idle.copy(outcome = failed("You've hit your usage limit."), limit = limitStop())
        val view = runViewOf(facts, "Codex reached its usage limit. It resets at 14:00.\nRaw: {\"error\":1}")
        assertEquals("Codex reached its usage limit.", view.failure)
        // Without a sentence of the limit's own, the run's says why.
        assertEquals("You've hit your usage limit.", runViewOf(facts, null).failure)
        // A failure is one sentence: no second line, no stack trace.
        val trace = failed("Connection reset by peer. Retrying did not help.\n\tat dev.androidagent.X.run(X.kt:12)")
        assertEquals("Connection reset by peer.", runViewOf(idle.copy(outcome = trace), null).failure)
        assertNull(runViewOf(idle.copy(outcome = completed()), "Codex reached its usage limit.").failure)
        assertNull(runViewOf(idle.copy(run = live(RunPhase.THINKING), limit = limitStop()), "Codex reached its usage limit.").failure)
    }

    /** M6 of the review: an engine's raw failure names no path of the computer, whatever the engine said. */
    @Test
    fun `a failure and an ended run's status name no path of the computer`() {
        val raw = failed("Cannot run program \"C:\\Users\\someone\\AppData\\claude.exe\" (in directory \"\\\\server\\share\\פרויקט\"): error=2")
        val view = runViewOf(idle.copy(outcome = raw), null)
        assertEquals("Cannot run program \"a file on this computer\" (in directory \"a file on this computer\"): error=2", view.failure)
        assertFalse(view.status, view.status.contains("someone") || view.status.contains("server"))
        val unix = failed("ENOENT: no such file, open '/home/someone/.config/x.json'. Try again.")
        assertEquals("ENOENT: no such file, open 'a file on this computer'.", runViewOf(idle.copy(outcome = unix), null).failure)
        // A web address is not a path.
        assertEquals("Could not reach https://api.example.com/v1/chat.", runViewOf(idle.copy(outcome = failed("Could not reach https://api.example.com/v1/chat.")), null).failure)
    }

    @Test
    fun `startedAt is the run's`() {
        val view = runViewOf(idle.copy(run = live(RunPhase.TOOL, startedAt = 4_242, tool = "shell")), null)
        assertEquals(4_242L, view.startedAt)
        assertEquals("run-1", view.runId)
        assertEquals("shell", view.tool)
        assertEquals("Working", view.status)
        val summary = summaryOf(
            idle.copy(run = live(RunPhase.TOOL, startedAt = 4_242)),
            statusOf(idle.copy(run = live(RunPhase.TOOL, startedAt = 4_242)), null),
            TitleView.of(idle.session),
        )
        assertEquals(4_242L, summary.statusSince)
        assertNull(runViewOf(idle.copy(outcome = completed()), null).startedAt)
    }

    @Test
    fun `cards show only while the run is live and not stopping`() {
        val cards = Cards(approval = APPROVAL, question = QUESTION, panel = PANEL)
        val waiting = runViewOf(idle.copy(run = live(RunPhase.THINKING), cards = cards), null)
        assertEquals(APPROVAL, waiting.approval)
        assertEquals(QUESTION, waiting.question)
        assertEquals(PANEL, waiting.panel)
        val stopping = runViewOf(idle.copy(run = live(RunPhase.STOPPING), cards = cards), null)
        assertNull(stopping.approval)
        assertNull(stopping.question)
        assertNull(stopping.panel)
        assertFalse(runViewOf(idle.copy(cards = cards), null).let { it.approval != null || it.question != null || it.panel != null })
    }
}
