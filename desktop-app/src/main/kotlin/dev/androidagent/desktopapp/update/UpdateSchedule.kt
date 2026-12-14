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
package dev.androidagent.desktopapp.update

import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.local.NodeUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The update check by itself (plan ruling 17): [firstDelayMillis] after [start], then every [everyMillis]. The
 * caller starts it only after the user's consent (ruling 21). A tick is skipped while an update is READY, so a
 * downloaded and checked installer is not thrown away by the next check; a check that throws does not end it.
 */
class UpdateSchedule(
    private val updater: NodeUpdater,
    private val scope: CoroutineScope,
    private val firstDelayMillis: Long = 30_000,
    private val everyMillis: Long = 86_400_000,
) {
    /** Guarded by `this`. */
    private var job: Job? = null

    /** Starts the schedule; does nothing while it runs. */
    @Synchronized
    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            delay(firstDelayMillis)
            while (true) {
                if (updater.state.value.phase != UpdatePhase.READY) {
                    try {
                        updater.check()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // The updater shows its own failure; the next tick tries again.
                    }
                }
                delay(everyMillis)
            }
        }
    }

    /** Cancels the next check, and a check under way as far as the updater lets it. */
    @Synchronized
    fun stop() {
        job?.cancel()
        job = null
    }
}
