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

import dev.androidagent.problems.ProblemKind
import dev.androidagent.problems.ProblemLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RunProblemsTest {
    @get:Rule val temp = TemporaryFolder()
    private val log by lazy { ProblemLog(temp.root, "1.0") }
    private fun failed(run: String, text: String) = RunState(RunPhase.ERROR, "chat", text, runId = run)

    @Test fun aFailedRunIsKeptOnceAndItsTextStaysOutOfTheReport() {
        val problems = RunProblems(log)
        val end = failed("r1", "stream disconnected before completion: canary-7")
        repeat(3) { problems.ended(end, EngineKind.CODEX) }
        val entry = log.entries().single()
        assertEquals(1, entry.times)
        assertEquals("Codex", entry.engine)
        assertEquals(ProblemKind.NETWORK, entry.kind)
        assertFalse(log.report(emptyList()).contains("canary-7"))
    }

    @Test fun anUnknownOutcomeIsAFactOfTheReport() {
        RunProblems(log).ended(failed("r1", "The engine stopped").copy(outcomeUnknown = true), EngineKind.CLAUDE)
        assertTrue(log.report(emptyList()).contains("the outcome of the last step is unknown"))
    }

    @Test fun aRunThatDidNotFailAndAUsageLimitAreNotProblems() {
        val problems = RunProblems(log)
        problems.ended(RunState(RunPhase.IDLE, "chat", "Stopped", runId = "r1"), EngineKind.CODEX)
        problems.ended(failed("r2", "You've hit your usage limit"), EngineKind.CODEX)
        assertEquals(emptyList<Any>(), log.entries())
    }
}
