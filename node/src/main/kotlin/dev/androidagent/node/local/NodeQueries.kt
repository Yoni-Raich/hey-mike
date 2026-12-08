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

import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefusalCode

/**
 * The node's answers to `MikeNode.ask` (task 14 fills `Files`, `MemoryProfile` and
 * `SearchChats`). A query changes nothing and does not go through the gate.
 */
internal class NodeQueries(private val core: NodeCore) {
    suspend fun answer(query: Query): QueryResult = when (query) {
        is Query.Outcome -> QueryResult.Outcome(core.outcomeOf(query.intentId))
        is Query.Files, Query.MemoryProfile, is Query.SearchChats -> QueryResult.Failed(RefusalCode.UNSUPPORTED, NOT_BUILT)
    }
}
