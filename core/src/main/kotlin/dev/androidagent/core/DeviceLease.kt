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

import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * The phone's screen and tools, held by one run at a time.
 *
 * Several chats can think at once; only one can drive the phone. A run takes
 * the lease at its first tool call. It keeps it while it works on the screen,
 * so another chat's taps never land between its own, and gives it up when
 * another chat waits and it has left the screen alone for a while. Waiters are
 * served in order.
 */
class DeviceLease {
    private val mutex = Mutex()

    @Volatile
    var holder: Any? = null
        private set

    /** The last run that read or acted on the screen. What any other run read before is out of date. */
    @Volatile
    var screenUser: Any? = null

    fun isHeldBy(owner: Any): Boolean = holder === owner

    /** Wait for the phone. Holding it already is not an error. */
    suspend fun acquire(owner: Any) {
        if (holder === owner) return
        mutex.lock(owner)
        holder = owner
    }

    fun tryAcquire(owner: Any): Boolean {
        if (holder === owner) return true
        if (!mutex.tryLock(owner)) return false
        holder = owner
        return true
    }

    /** Hand the phone back. Only its holder can. */
    fun release(owner: Any) {
        if (holder !== owner) return
        holder = null
        mutex.unlock(owner)
    }
}

/** Which calls were planned on a screen the run has read, and which only read it or open one. */
internal object ScreenPlans {
    private val ON_SCREEN = setOf("tap", "tap_node", "type_text", "set_text", "swipe", "scroll_node", "key", "act_and_observe", "act_plan")
    private val OPENS = setOf("open_app", "open_intent")
    private val SHELL_INPUT = Regex("\\b(input|sendevent|monkey)\\b")

    /** True for a call that would land in another app's screen if the screen changed since it was read. */
    fun needsFreshScreen(name: String, arguments: JsonObject): Boolean = when (name) {
        "act_and_observe" -> arguments["action"].word() !in OPENS
        "act_plan" -> ((arguments["steps"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("action").word() !in OPENS
        "shell" -> SHELL_INPUT.containsMatchIn(arguments.toString())
        else -> name in ON_SCREEN
    }

    private fun JsonElement?.word(): String? = (this as? JsonPrimitive)?.contentOrNull?.trim()
}

/**
 * How one coordinator shares the phone with the others in [AgentRuns].
 * The default is a coordinator on its own, which behaves as it always did.
 */
class PhoneShare(
    val lease: DeviceLease = DeviceLease(),
    /** [AgentRuns] delivers engine events, rather than the coordinator collecting them itself. */
    val routed: Boolean = false,
    /** Another chat is running, so a stop must not close the engine they share. */
    val othersActive: () -> Boolean = { false },
)
