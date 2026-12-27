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

enum class HoldMove { LOCK, CANCEL }

/** How far a hold has moved towards each end, from 0 to 1. Only one of them is above 0. */
data class HoldProgress(val lock: Float = 0f, val cancel: Float = 0f) {
    val move: HoldMove? get() = if (lock >= 1f) HoldMove.LOCK else if (cancel >= 1f) HoldMove.CANCEL else null
}

/**
 * The finger that holds the voice button: up locks the recording, sideways over
 * the field deletes it. [x] and [y] are in dp from where the finger went down.
 * The button is at the end of the row, so sideways is left, or right when the
 * page runs from [rtl].
 */
fun holdProgress(x: Float, y: Float, rtl: Boolean): HoldProgress {
    val up = 0f - y
    val aside = if (rtl) x else 0f - x
    // The clearer direction wins, so a finger that goes up in an arc does not delete.
    return if (up >= aside) HoldProgress(lock = ((up - LOCK_FROM_DP) / (LOCK_DP - LOCK_FROM_DP)).coerceIn(0f, 1f)) else HoldProgress(cancel = (aside / CANCEL_DP).coerceIn(0f, 1f))
}

/** A finger that rests moves a little; the way up starts here. */
const val LOCK_FROM_DP = 24f
const val LOCK_DP = 120f
const val CANCEL_DP = 110f
