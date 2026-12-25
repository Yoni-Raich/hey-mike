/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeProtocol
import dev.androidagent.core.PeerDeviceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PeerGrantStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    private fun newStore(localId: String, maxPeers: Int = Int.MAX_VALUE): PeerGrantStore =
        PeerGrantStore(SealedLinkFile(File(tmp.root, "$localId-grants.bin"), plainBox), localId, maxPeers = maxPeers)

    @Test
    fun unreadablePermissionsGrantNothingAndAreKeptBeforeTheNextWrite() {
        newStore("desk").recordSyncOnlyPairing("phone", "Mobile", PeerDeviceKind.PHONE)
        val file = File(tmp.root, "desk-grants.bin")
        val whole = file.readBytes()
        var failures = 1
        val flaky = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = if (failures-- > 0) error("Keystore is not ready") else sealed
        }
        fun open() = PeerGrantStore(SealedLinkFile(file, flaky), "desk")
        // One failure is tried again.
        assertEquals("phone", open().peers().single().peerDeviceId)
        failures = 99
        val blind = open()
        assertTrue(blind.unreadable && blind.peers().isEmpty())
        blind.recordSyncOnlyPairing("other", "Other", PeerDeviceKind.PHONE)
        assertFalse(blind.unreadable)
        assertTrue(whole.contentEquals(dev.androidagent.core.DamagedFiles.copiesOf(file).single().readBytes()))
    }

    @Test
    fun syncOnlyPairingCannotOpenLiveControlAndThirdDeviceIsRejected() {
        val desktopId = "desk-1111"
        val phone1 = "phone-1111"
        val phone2 = "phone-2222"
        val syncKey = ChatLink.token()

        val desktop = newStore(desktopId, maxPeers = 1)
        val paired = desktop.recordSyncOnlyPairing(phone1, "Mobile", PeerDeviceKind.PHONE, syncKey = syncKey)
        assertFalse(paired.confirmed)
        assertFalse(paired.liveEnabled)
        assertTrue(paired.grants.isEmpty())

        // Sync-only key is strictly rejected.
        val syncAttempt = desktop.authorizeInboundHandshake(phone1, syncKey, NodeProtocol.VERSION)
        assertFalse(syncAttempt.allowed)
        assertEquals(GrantDenialReason.SYNC_KEY_ONLY, syncAttempt.reason)

        // Confirming with the sync key itself must fail.
        assertThrows(IllegalArgumentException::class.java) {
            desktop.confirmInboundControl(phone1, setOf(NodeGrant.READ_DEVICE_STATUS), token = syncKey)
        }

        // Third device is rejected both on pairing and on handshake.
        assertThrows(IllegalStateException::class.java) {
            desktop.recordSyncOnlyPairing(phone2, "Second Phone", PeerDeviceKind.PHONE, syncKey = ChatLink.token())
        }
        val thirdHandshake = desktop.authorizeInboundHandshake(phone2, ChatLink.token(), NodeProtocol.VERSION)
        assertFalse(thirdHandshake.allowed)
        assertEquals(GrantDenialReason.THIRD_DEVICE_REJECTED, thirdHandshake.reason)
    }

    @Test
    fun enforcesDirectionalTokensProjectScopeWideAccessAndRevocationEvents() {
        val desktopId = "desk-2222"
        val phoneId = "phone-3333"
        val allowedDir = tmp.newFolder("allowed-project")
        val insideSubdir = File(allowedDir, "sub/dir").apply { mkdirs() }
        val outsideDir = tmp.newFolder("secret-project")
        val syncKey = ChatLink.token()
        val inboundToken = ChatLink.token()
        val outboundToken = ChatLink.token()

        val desktop = newStore(desktopId, maxPeers = 1)
        desktop.recordSyncOnlyPairing(phoneId, "Mobile", PeerDeviceKind.PHONE, syncKey = syncKey)
        desktop.confirmInboundControl(
            peerDeviceId = phoneId,
            grants = setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.START_RUNS, NodeGrant.RUN_COMMANDS),
            allowedProjects = setOf(allowedDir.path),
            allowEngineWideAccess = false,
            token = inboundToken,
        )
        // Outbound token must differ from inbound token.
        assertThrows(IllegalArgumentException::class.java) {
            desktop.bindOutboundControl(phoneId, inboundToken)
        }
        desktop.bindOutboundControl(phoneId, outboundToken, setOf(NodeGrant.READ_DEVICE_STATUS))

        assertTrue(desktop.authorizeInboundHandshake(phoneId, inboundToken, NodeProtocol.VERSION).allowed)
        assertEquals(
            GrantDenialReason.PROTOCOL_MISMATCH,
            desktop.authorizeInboundHandshake(phoneId, inboundToken, NodeProtocol.VERSION + 1).reason,
        )

        // Target ID and canonical path checks.
        assertEquals(
            GrantDenialReason.WRONG_TARGET,
            desktop.authorizeInboundOperation(phoneId, "other-device", NodeGrant.READ_DEVICE_STATUS).reason,
        )
        assertTrue(desktop.authorizeInboundOperation(phoneId, desktopId, NodeGrant.START_RUNS, insideSubdir.path).allowed)
        assertEquals(
            GrantDenialReason.PROJECT_NOT_ALLOWED,
            desktop.authorizeInboundOperation(phoneId, desktopId, NodeGrant.START_RUNS, outsideDir.path).reason,
        )
        val traversal = File(allowedDir, "../secret-project").path
        assertEquals(
            GrantDenialReason.PROJECT_NOT_ALLOWED,
            desktop.authorizeInboundOperation(phoneId, desktopId, NodeGrant.RUN_COMMANDS, traversal).reason,
        )
        assertEquals(
            GrantDenialReason.WIDE_ACCESS_REQUIRED,
            desktop.authorizeInboundOperation(
                phoneId, desktopId, NodeGrant.START_RUNS, allowedDir.path, requiresWideAccess = true,
            ).reason,
        )

        // Revoking a grant notifies immediately and persists across store reload.
        val events = mutableListOf<AccessChangeEvent>()
        desktop.addAccessChangeListener { events += it }
        desktop.updateGrants(phoneId, setOf(NodeGrant.READ_DEVICE_STATUS))
        assertEquals(1, events.size)
        assertEquals(setOf(NodeGrant.START_RUNS, NodeGrant.RUN_COMMANDS), events.single().revokedGrants)
        assertEquals(
            GrantDenialReason.MISSING_GRANT,
            desktop.authorizeInboundOperation(phoneId, desktopId, NodeGrant.START_RUNS, allowedDir.path).reason,
        )

        val reloaded = newStore(desktopId, maxPeers = 1)
        assertEquals(setOf(NodeGrant.READ_DEVICE_STATUS), reloaded.peer(phoneId)?.grants)

        // Global kill-switch disables live access without erasing pairing.
        reloaded.setLiveChannelEnabled(false)
        assertEquals(
            GrantDenialReason.LIVE_DISABLED,
            reloaded.authorizeInboundOperation(phoneId, desktopId, NodeGrant.READ_DEVICE_STATUS).reason,
        )
        assertTrue(reloaded.peer(phoneId) != null)
    }
}
