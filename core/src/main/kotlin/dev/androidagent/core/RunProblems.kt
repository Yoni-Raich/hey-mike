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
import dev.androidagent.problems.Problems

/** Keeps every run that failed in the [log], once. A usage limit is not a problem of Mike's and has its own card. */
class RunProblems(private val log: ProblemLog) {
    private val seen = LinkedHashSet<String>()

    @Synchronized
    fun ended(state: RunState, engine: EngineKind?) {
        if (state.phase != RunPhase.ERROR || state.limit != null) return
        val run = state.runId ?: return
        if (!seen.add(run)) return
        if (seen.size > REMEMBERED) seen.remove(seen.first())
        val kind = Problems.kindOf(state.status)
        if (kind == ProblemKind.LIMIT) return
        log.record(
            kind, "run", engine?.label,
            facts = listOfNotNull("the outcome of the last step is unknown".takeIf { state.outcomeUnknown }),
            detail = state.status,
        )
    }

    private companion object { const val REMEMBERED = 200 }
}
