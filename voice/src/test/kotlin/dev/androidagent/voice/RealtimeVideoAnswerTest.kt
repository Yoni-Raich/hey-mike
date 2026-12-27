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

import org.junit.Assert.assertEquals
import org.junit.Test

class RealtimeVideoAnswerTest {
    private fun answer(video: String?): String = buildString {
        append("v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\ns=-\r\nt=0 0\r\n")
        append("m=audio 9 UDP/TLS/RTP/SAVPF 111\r\na=mid:0\r\na=sendrecv\r\n")
        if (video != null) append(video)
        append("m=application 9 UDP/DTLS/SCTP webrtc-datachannel\r\na=mid:2\r\n")
    }

    @Test
    fun noVideoSectionIsMissing() {
        assertEquals(RealtimeVideoAnswer.MISSING, RealtimeVideoAnswer.of(answer(null)))
    }

    @Test
    fun portZeroIsRejected() {
        assertEquals(RealtimeVideoAnswer.REJECTED, RealtimeVideoAnswer.of(answer("m=video 0 UDP/TLS/RTP/SAVPF 96\r\na=mid:1\r\na=inactive\r\n")))
    }

    @Test
    fun recvonlyIsAccepted() {
        assertEquals(RealtimeVideoAnswer.ACCEPTED, RealtimeVideoAnswer.of(answer("m=video 9 UDP/TLS/RTP/SAVPF 96\r\na=mid:1\r\na=recvonly\r\n")))
    }

    @Test
    fun inactiveIsDeclined() {
        assertEquals(RealtimeVideoAnswer.INACTIVE, RealtimeVideoAnswer.of(answer("m=video 9 UDP/TLS/RTP/SAVPF 96\r\na=mid:1\r\na=inactive\r\n")))
    }

    @Test
    fun directionOfALaterSectionDoesNotCount() {
        // The audio section's sendrecv comes before video; the data channel after it has none.
        assertEquals(RealtimeVideoAnswer.INACTIVE, RealtimeVideoAnswer.of(answer("m=video 9 UDP/TLS/RTP/SAVPF 96\r\na=mid:1\r\na=sendonly\r\n")))
    }
}
