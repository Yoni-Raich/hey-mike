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

package dev.androidagent.problems

/** Why two linked devices could not sync, as far as this device can tell. */
enum class SyncProblem {
    /** No answer: off, asleep, another network, or Mike is closed there. */
    OFFLINE,

    /** It answered, and does not know this device's key any more. */
    REFUSED,

    /** Something answered with another identity than the one that was paired. */
    IDENTITY,

    /** The saved computer this link goes through was changed or removed. */
    ROUTE,

    /** One side could not read what the other sent. */
    VERSION,

    /** This device could not read or write its own chats. */
    SAVE_HERE,

    /** The other device could not save what it was sent. */
    SAVE_THERE,

    OTHER,
    ;

    /** What failed, about the device named [peer]. */
    fun what(peer: String): String = when (this) {
        OFFLINE -> "$peer did not answer."
        REFUSED -> "$peer no longer accepts this device."
        IDENTITY -> "The device that answered is not the $peer you paired."
        ROUTE -> "The saved connection to $peer changed."
        VERSION -> "Mike here and Mike on $peer could not read each other's data."
        SAVE_HERE -> "This device could not read or save its synced chats."
        SAVE_THERE -> "$peer could not save the chats it was sent."
        OTHER -> "Sync with $peer failed."
    }

    /** What the user can do. Nothing is lost in any of these cases: the sender keeps what was not confirmed. */
    fun next(peer: String): String = when (this) {
        OFFLINE -> "Open Mike on $peer and check that both devices are connected. Mike keeps trying. If you unpaired this device there, pair again."
        REFUSED -> "Pair the two devices again."
        IDENTITY -> "If Mike was installed again on $peer, pair again. If not, check your network before you pair."
        ROUTE -> "Open Manage sync and choose how to reach $peer."
        VERSION -> "Update Mike on both devices."
        SAVE_HERE -> "Free some space on this device. Mike tries again by itself."
        SAVE_THERE -> "Free some space on $peer. Mike tries again by itself."
        OTHER -> "Mike tries again by itself. If it stays, share the report from Problems."
    }
}

/** A sync that failed for a reason the code already knows. */
class SyncFailure(val problem: SyncProblem, cause: Throwable? = null) : java.io.IOException("Sync failed: $problem", cause)

/**
 * How sync with one linked device is doing. [lastSuccess] is a wall clock time, 0 for never; it moves in whole
 * minutes so a healthy link does not redraw a page every few seconds. [waiting] counts messages not confirmed there.
 */
data class SyncHealth(val lastSuccess: Long = 0, val waiting: Int = 0, val problem: SyncProblem? = null) {
    fun succeeded(now: Long, waiting: Int): SyncHealth =
        SyncHealth(if (problem == null && now - lastSuccess in 0 until STEP) lastSuccess else now, waiting)

    /** When it last worked, and what waits. */
    fun summary(now: Long): String = buildString {
        append(if (lastSuccess <= 0) "Not synced yet" else "Last synced ${ago(now - lastSuccess)}")
        if (waiting > 0) append(if (waiting == 1) " · 1 message waits" else " · $waiting messages wait")
    }

    private companion object {
        const val STEP = 60_000L

        fun ago(ms: Long): String {
            val minutes = ms / 60_000
            return when {
                minutes < 2 -> "just now"
                minutes < 60 -> "$minutes minutes ago"
                minutes < 120 -> "an hour ago"
                minutes < 48 * 60 -> "${minutes / 60} hours ago"
                else -> "${minutes / (24 * 60)} days ago"
            }
        }
    }
}
