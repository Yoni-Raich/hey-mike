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

import dev.androidagent.core.LimitStop
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LimitView
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.SaveLimitPlan
import dev.androidagent.node.SwitchAfterLimit
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Model picks and usage limits, rows 29, 30 and 32–37 of facts §1 (task 12).
 *
 * What this group adds to the state lives here, and `ChatStates` already reads it: [stops] is
 * each chat's `ChatFacts.limit` (its status LIMIT_REACHED or WAITING_FOR_RESET); [views] each
 * chat's `ChatState.limit` (a chat with a stop and no view shows `LimitView(stop)`); [failureOf]
 * the sentence `runViewOf` shows for a chat stopped at a limit. The pending pick is
 * `ChatMeta.pendingPick`, which `ChatStates` shows as `selection.pending`.
 */
internal class PickLimitIntents(private val core: NodeCore) {
    /** The usage limit each chat is stopped at. */
    val stops = MutableStateFlow<Map<String, LimitStop>>(emptyMap())

    /** Each chat's plan, stop and options, as `ChatState.limit`. */
    val views = MutableStateFlow<Map<String, LimitView>>(emptyMap())

    /** The limit's own sentence for a chat stopped at [stop]; null lets the run's own words say why it failed. */
    fun failureOf(stop: LimitStop): String? = null

    /** Called once at start-up, after the node fixed the runs Mike closed under, before the first projection. */
    suspend fun start() = Unit

    /** Called once by `LocalMikeNode.close`, before the node's scope ends. */
    suspend fun close() = Unit

    suspend fun perform(intent: Intent, origin: Origin): IntentResult = when (intent) {
        is PickModel, is PickEffort, is SaveLimitPlan, is ContinueAtReset, is CancelLimitWait, is ContinueAfterLimit,
        is SwitchAfterLimit, is DismissLimit -> notBuilt(intent)
        else -> notThisGroup(intent)
    }
}
