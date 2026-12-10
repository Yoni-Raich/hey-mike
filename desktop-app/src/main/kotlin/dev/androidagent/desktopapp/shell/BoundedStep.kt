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

package dev.androidagent.desktopapp.shell

import java.util.logging.Level

/**
 * A shutdown step that may take long (the node's close) run on its own thread and waited for at most [millis], so the
 * steps after it (the window's place, the preferences) still run inside the lifecycle's cap. The step goes on in the
 * background when it is not done in time; the cap's halt ends it. [wait] is the join, a parameter for tests.
 */
internal class BoundedStep(
    private val name: String,
    private val millis: Long = 3_500,
    private val wait: (Thread, Long) -> Unit = { thread, ms -> thread.join(ms) },
) {
    fun run(step: () -> Unit) {
        val thread = Thread({
            try {
                step()
            } catch (e: Exception) {
                log.log(Level.WARNING, "Stop step $name failed", e)
            }
        }, "mike-stop-$name")
        thread.isDaemon = true
        thread.start()
        wait(thread, millis)
        if (thread.isAlive) log.warning("Stop step $name is not done after $millis ms; the next steps run")
    }

    private companion object {
        val log = MikeLog.logger("mike.lifecycle")
    }
}
