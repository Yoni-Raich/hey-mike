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

package dev.androidagent.a11y

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Whether the window the user is in is one of ours, which an observation leaves out. */
internal fun ownWindowInFront(windows: List<A11yWindow>, ownPackage: String): Boolean =
    windows.any { it.active && it.root?.packageName == ownPackage }

/**
 * Wait for the screen to answer an action that has just landed.
 *
 * A screen that has been still for a while looks settled in the moment before
 * it reacts, so a reading taken then shows the screen from before the action.
 * An action may also change nothing, so this gives up after [REACTION_MS].
 *
 * An action is never meant for our own page, which the observation leaves out.
 * While that page is still in front, the app the action leads to gets
 * [LEAVE_MS] to arrive.
 */
internal suspend fun awaitReaction(changed: () -> Boolean, ownFront: () -> Boolean) {
    withTimeoutOrNull(REACTION_MS) { while (!changed()) delay(POLL_MS) }
    withTimeoutOrNull(LEAVE_MS) { while (ownFront()) delay(POLL_MS) }
}

internal const val REACTION_MS = 400L
internal const val LEAVE_MS = 1_000L
private const val POLL_MS = 25L
