/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RequestLedgerAndBindingTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun ledgerPersistsAcrossRestartDetectsDuplicateAndRejectsChangedPayload() {
        val file = File(tmp.root, "ledger.json")
        val ledger = RequestLedger(file)
        val hash1 = RequestLedger.payloadHash("host-1", "chat-1", "hello")
        val hash2 = RequestLedger.payloadHash("host-1", "chat-1", "different prompt")

        val first = ledger.recordHostAcceptance("req-1", hash1, "phone-1", "host-1", "chat-1", "run-1")
        assertTrue(first is LedgerRecordResult.Recorded)

        val dup = ledger.recordHostAcceptance("req-1", hash1, "phone-1", "host-1", "chat-1", "run-2")
        assertTrue(dup is LedgerRecordResult.Duplicate)
        assertEquals("run-1", (dup as LedgerRecordResult.Duplicate).entry.runId)

        val conflict = ledger.recordHostAcceptance("req-1", hash2, "phone-1", "host-1", "chat-1", "run-3")
        assertTrue(conflict is LedgerRecordResult.Conflict)

        // Reload from disk to verify persistence across host restart.
        val reloaded = RequestLedger(file)
        val loaded = reloaded.find("req-1")
        assertEquals("run-1", loaded?.runId)
        assertEquals(RequestOutcomeState.ACCEPTED, loaded?.state)
    }

    @Test
    fun outboundUnconfirmedRequestsTrackUnknownOutcomeWithoutReplay() {
        val file = File(tmp.root, "client-ledger.json")
        val ledger = RequestLedger(file)
        val hash = RequestLedger.payloadHash("host-1", null, "build app")
        ledger.recordOutboundBeforeSend("req-out-1", hash, "phone-1", "host-1")

        assertEquals(listOf("req-out-1"), ledger.pendingVerification("host-1").map { it.requestId })
        ledger.markOutcomeUnknown("req-out-1")
        assertTrue(ledger.pendingVerification("host-1").isEmpty())
        assertEquals(RequestOutcomeState.OUTCOME_UNKNOWN, ledger.find("req-out-1")?.state)
        assertTrue(ledger.find("req-out-1")?.detail.orEmpty().contains("Outcome unknown"))
    }

    @Test
    fun hostBindingsResolveExplicitlyAndNeverGuessSyncedHistory() {
        val file = File(tmp.root, "bindings.json")
        val store = ChatHostBindingStore(file, localDeviceId = "phone-1")

        // Brand-new local chat resolves locally.
        assertEquals(
            ChatHostResolution.Local("phone-1"),
            store.resolve("local-chat", knownRemoteDeviceIds = setOf("pc-1"), isSyncedHistoryOnly = false),
        )

        // Copied synced history without binding resolves to UnknownHome (never guesses by title/PC name).
        val syncedOnly = store.resolve("synced-chat", knownRemoteDeviceIds = setOf("pc-1"), isSyncedHistoryOnly = true)
        assertTrue(syncedOnly is ChatHostResolution.UnknownHome)

        // Explicitly bound PC chat persists across reload and resolves to Remote while PC is paired.
        store.bind("pc-chat", homeNodeId = "pc-1", homeDisplayName = "Pc", projectPath = "C:\\work\\app")
        val reloaded = ChatHostBindingStore(file, localDeviceId = "phone-1")
        val resolved = reloaded.resolve("pc-chat", knownRemoteDeviceIds = setOf("pc-1"))
        assertTrue(resolved is ChatHostResolution.Remote)
        assertEquals("pc-1", (resolved as ChatHostResolution.Remote).binding.homeNodeId)

        // When PC is no longer paired, returns UnknownHome instead of silently moving host.
        assertTrue(reloaded.resolve("pc-chat", knownRemoteDeviceIds = emptySet()) is ChatHostResolution.UnknownHome)
    }
}
