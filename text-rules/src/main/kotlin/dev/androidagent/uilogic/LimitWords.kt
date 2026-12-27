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

package dev.androidagent.uilogic

/** The words of a chat's limit plan and of the ways on from a usage limit, on the phone and the desktop. */
object LimitWords {
    const val TITLE = "When this chat hits a usage limit"
    const val NOTHING_TWICE = "Mike picks the task up where it stopped. Nothing that already ran is run again."
    const val MOVE_TO = "Move to, in this order"
    const val NOWHERE = "Add another Codex account or set up Claude in Settings to have somewhere to move to."
    const val HAS_USAGE = "Has usage"
    const val WAIT = "Continue when usage resets"
    const val WAIT_AFTER = "If none of the above has usage, waits for the first reset and goes on by itself."
    const val TOLD_FIRST = "Moving to another provider tells it what was said in this chat first."
    const val TURN_OFF = "Turn off"
    const val TRY_NOW = "Try again now"
    const val CONTINUE_NOW = "Continue now"

    /** Opens the plan from a chat that stands at a limit. */
    fun openPlan(active: Boolean): String = if (active) "Edit plan" else "Set up for next time"
}
