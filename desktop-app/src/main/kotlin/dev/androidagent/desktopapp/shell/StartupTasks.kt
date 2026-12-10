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

import dev.androidagent.node.Engine
import dev.androidagent.node.Intent
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RuntimeStage

/** What the product does by itself once the node is up. [onState] may be called from any thread; [done] is guarded by `this`. */
class StartupTasks(private val perform: (Intent) -> Unit, private val newId: () -> String) {
    private var done = false

    /** Ruling 6: at the first READY state with the consent accepted, PrepareEngine for each engine of CODEX and CLAUDE whose runtime is MISSING; once per start. */
    fun onState(state: NodeState) {
        if (state.phase != NodePhase.READY) return
        // Ruling 21: nothing goes to the network before the user's consent; `done` stays false until then.
        if (!state.consent.accepted) return
        val missing = synchronized(this) {
            if (done) return
            done = true
            PREPARED.filter { engine -> state.engines.firstOrNull { it.kind == engine }?.runtime?.stage == RuntimeStage.MISSING }
        }
        // Outside the lock: perform may call back into the node.
        for (engine in missing) perform(PrepareEngine(newId(), engine))
    }

    private companion object {
        val PREPARED = listOf(Engine.CODEX, Engine.CLAUDE)
    }
}

/** Ruling 17 and 21: the update schedule runs only while the consent is accepted. [onState] is called on the UI thread. */
class UpdateGate(private val start: () -> Unit, private val stop: () -> Unit) {
    fun onState(state: NodeState) {
        if (state.phase != NodePhase.READY) return
        if (state.consent.accepted) start() else stop()
    }
}
