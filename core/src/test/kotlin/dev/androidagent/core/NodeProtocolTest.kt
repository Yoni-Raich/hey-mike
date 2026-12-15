/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NodeProtocolTest {
    @Test
    fun roundTripsGrantStateAndWireEnvelopes() {
        val state = PeerGrantState(
            localDeviceId = "11111111-1111-1111-1111-111111111111",
            liveChannelEnabled = true,
            peers = listOf(
                PeerControlRecord(
                    peerDeviceId = "22222222-2222-2222-2222-222222222222",
                    displayName = "Pc",
                    kind = PeerDeviceKind.DESKTOP,
                    tlsPin = "pin",
                    confirmed = true,
                    liveEnabled = true,
                    grants = setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.VIEW_CHATS),
                    allowedProjects = setOf("C:\\work\\proj"),
                ),
            ),
        )
        val decodedState = ConnectedNodesJson.decodeGrantState(ConnectedNodesJson.encodeGrantState(state))
        assertEquals(state, decodedState)

        val envelope = NodeWireEnvelope(
            seq = 7L,
            correlationId = "corr-1",
            priority = NodeFramePriority.CONTROL,
            message = NodeWireMessage.StopRun(
                requestId = "req-stop-1",
                hostDeviceId = "22222222-2222-2222-2222-222222222222",
                chatId = "chat-1",
                runId = "run-9",
            ),
        )
        val decodedEnvelope = NodeProtocol.decodeEnvelope(NodeProtocol.encodeEnvelope(envelope))
        assertEquals(envelope, decodedEnvelope)
    }

    @Test
    fun enforcesFrameCapAndPriorityDefaults() {
        val huge = NodeWireEnvelope(
            seq = 1L,
            message = NodeWireMessage.ChatDelta(
                hostDeviceId = "host-1",
                chatId = "chat-1",
                runSeq = 1L,
                runStatus = "WORKING",
                streamingText = "a".repeat(NodeProtocol.MAX_FRAME_BYTES + 128),
            ),
        )
        assertThrows(IllegalArgumentException::class.java) {
            NodeProtocol.encodeEnvelope(huge)
        }
        assertEquals(
            NodeFramePriority.CONTROL,
            NodeProtocol.defaultPriority(NodeWireMessage.StopRun("r", "h", "c", "run")),
        )
        assertEquals(
            NodeFramePriority.CONTROL,
            NodeProtocol.defaultPriority(NodeWireMessage.ApprovalDecision("r", "h", "c", "run", "a", "hash", true)),
        )
        assertEquals(
            NodeFramePriority.DATA,
            NodeProtocol.defaultPriority(NodeWireMessage.FileChunk("t", 0L, "AQID")),
        )
    }
}
