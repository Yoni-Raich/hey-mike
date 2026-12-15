/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app

import dev.androidagent.app.ui.ConnectedPeerUiState
import dev.androidagent.app.ui.formatGrants
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.PeerRouteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectedDeviceSettingsTest {
    @Test
    fun formatsGrantsInStableReadableEnglishOrder() {
        val formatted = formatGrants(
            setOf(
                NodeGrant.PORT_FORWARDING,
                NodeGrant.VIEW_CHATS,
                NodeGrant.READ_DEVICE_STATUS,
            ),
        )
        assertEquals("Live chats, Device status, Preview tunnel", formatted)

        val peer = ConnectedPeerUiState(
            peerDeviceId = "pc-1",
            displayName = "Pc",
            route = PeerRouteKind.DIRECT,
            reachable = true,
            statusLabel = "Connected",
            liveEnabled = true,
            sharedByThisDevice = setOf(NodeGrant.READ_DEVICE_STATUS),
            usableOnPeer = setOf(NodeGrant.VIEW_CHATS, NodeGrant.START_RUNS),
        )
        assertTrue(peer.liveEnabled)
        assertFalse(peer.sharedByThisDevice.contains(NodeGrant.SCREEN_CONTROL))
    }
}
