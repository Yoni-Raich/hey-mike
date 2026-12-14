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

import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.RunStage

/**
 * What the composer may do now (facts §2.5, §4.1; rulings 9 and 10).
 *
 * - Blocked, the first that applies: LOADING, COMPACTING, FOLDER_MISSING, NO_ENGINE_READY.
 * - Not live: SEND only. STARTING: QUEUE only, forced RUN_STARTING. Running: STEER and QUEUE,
 *   STEER by default, forced to QUEUE by ATTACHMENTS or ENGINE_CANNOT_STEER. STOPPING, confirmed
 *   or not: QUEUE only, forced STOPPING. A steer is never offered where the node could not pass it
 *   on, so a turn the user sends then is queued, never dropped.
 * - A queue hold blocks nothing: an idle held chat still offers SEND.
 */
internal fun composerOf(facts: ChatFacts): ComposerState {
    val live = facts.liveRun != null
    val stage = facts.stage
    val blocked = when {
        facts.loading -> ComposerBlock.LOADING
        facts.compactingSince != null -> ComposerBlock.COMPACTING
        facts.folderMissing && facts.meta.folder != null -> ComposerBlock.FOLDER_MISSING
        !facts.engineReady -> ComposerBlock.NO_ENGINE_READY
        else -> null
    }
    val forced = when {
        !live -> null
        stage == RunStage.STARTING -> DeliveryForce.RUN_STARTING
        stage == RunStage.STOPPING -> DeliveryForce.STOPPING
        facts.staged > 0 -> DeliveryForce.ATTACHMENTS
        !facts.engineCanSteer -> DeliveryForce.ENGINE_CANNOT_STEER
        else -> null
    }
    val choices = when {
        !live -> setOf(Delivery.SEND)
        forced != null -> setOf(Delivery.QUEUE)
        else -> setOf(Delivery.STEER, Delivery.QUEUE)
    }
    val cards = facts.waitingCards
    return ComposerState(
        canSubmit = blocked == null,
        blocked = blocked,
        delivery = when {
            !live -> Delivery.SEND
            forced != null -> Delivery.QUEUE
            else -> Delivery.STEER
        },
        choices = choices,
        forced = forced,
        answersRequest = (cards.approval != null || cards.question != null) && facts.staged == 0,
        canStop = live && stage != RunStage.STOPPING,
        canCompact = !live && facts.session.engineThreadId != null && facts.engineCanCompact,
        canPlan = facts.engineCanPlan,
        canRunEngineCommands = !live,
        canChangeFolder = !facts.hasMessages,
    )
}
