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

package dev.androidagent.voice

/**
 * What the realtime service said about the camera track we offered.
 *
 * Experiment (exp/gpt-live-1-2): the app-server forwards our SDP offer to the
 * service unchanged, so the answer's video section is the only evidence of
 * whether the service takes live video on this account and model.
 */
enum class RealtimeVideoAnswer(val note: String) {
    /** The answer has no video section at all. */
    MISSING("the answer has no video section"),

    /** Port 0: the service rejected the video section. */
    REJECTED("the service rejected video (port 0)"),

    /** The section exists but the service will not receive it. */
    INACTIVE("the service declined to receive video"),

    /** The service will receive our camera (recvonly or sendrecv). */
    ACCEPTED("the service accepted video");

    companion object {
        /** Read the first video media section of an SDP answer. Never keeps the SDP. */
        fun of(sdp: String): RealtimeVideoAnswer {
            val lines = sdp.lineSequence().map { it.trim() }.toList()
            val start = lines.indexOfFirst { it.startsWith("m=video ") }
            if (start < 0) return MISSING
            val port = lines[start].split(' ').getOrNull(1)
            if (port == "0") return REJECTED
            val section = lines.drop(start + 1).takeWhile { !it.startsWith("m=") }
            return when {
                section.any { it == "a=recvonly" || it == "a=sendrecv" } -> ACCEPTED
                section.any { it == "a=inactive" || it == "a=sendonly" } -> INACTIVE
                // No direction attribute means sendrecv (RFC 4566).
                else -> ACCEPTED
            }
        }
    }
}
