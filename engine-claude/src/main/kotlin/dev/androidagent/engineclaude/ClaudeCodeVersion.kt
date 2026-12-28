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
package dev.androidagent.engineclaude

/** The Claude Code version this engine needs, and how two versions compare. */
object ClaudeCodeVersion {
    /** The Claude Code version this engine's protocol was written for. */
    const val PINNED: String = ClaudeProtocol.PINNED_VERSION

    /**
     * Compares dotted numbers ("2.1.293" < "2.1.1000" < "2.2.0"); text that is not three dotted numbers counts as
     * older than anything.
     */
    fun isAtLeast(version: String, floor: String = PINNED): Boolean {
        val have = parts(version) ?: return false
        val need = parts(floor) ?: return false
        for (i in 0 until 3) {
            if (have[i] != need[i]) return have[i] > need[i]
        }
        return true
    }

    private val THREE_NUMBERS = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")

    /** The three numbers of [version], or null when it is not three dotted numbers. */
    private fun parts(version: String): List<Long>? {
        if (!THREE_NUMBERS.matches(version)) return null
        return version.split('.').map { it.toLongOrNull() ?: return null }
    }
}
