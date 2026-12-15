/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.security.MessageDigest

/** Lifecycle state of a tracked remote request on either caller or host. */
@Serializable
enum class RequestOutcomeState {
    SENT_UNCONFIRMED,
    ACCEPTED,
    COMPLETED,
    STOPPED,
    FAILED,
    DENIED,
    OUTCOME_UNKNOWN,
}

/** One persisted request record keyed by stable [requestId]. */
@Serializable
data class RequestLedgerEntry(
    val requestId: String,
    val payloadHash: String,
    val peerDeviceId: String,
    val hostDeviceId: String,
    val chatId: String? = null,
    val runId: String? = null,
    val queueId: String? = null,
    val state: RequestOutcomeState,
    val detail: String = "",
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

@Serializable
private data class RequestLedgerFile(
    val entries: List<RequestLedgerEntry> = emptyList(),
)

/** Outcome of recording an inbound host request in [RequestLedger]. */
sealed interface LedgerRecordResult {
    data class Recorded(val entry: RequestLedgerEntry) : LedgerRecordResult
    data class Duplicate(val entry: RequestLedgerEntry) : LedgerRecordResult
    data class Conflict(val existing: RequestLedgerEntry) : LedgerRecordResult
}

/**
 * Durable atomic request ledger surviving restarts on both caller and host.
 *
 * - Callers persist [RequestOutcomeState.SENT_UNCONFIRMED] BEFORE sending over the wire.
 * - Hosts persist [RequestOutcomeState.ACCEPTED] BEFORE dispatching a turn or tool.
 * - Reused request IDs with identical payloads return [LedgerRecordResult.Duplicate];
 *   reused request IDs with changed payloads return [LedgerRecordResult.Conflict].
 * - Lost replies are resolved through `QueryOutcome`; unknown outcomes surface
 *   [RequestOutcomeState.OUTCOME_UNKNOWN] and are never auto-replayed.
 */
class RequestLedger(
    private val file: File,
    private val maxEntries: Int = MAX_ENTRIES,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val entries = LinkedHashMap<String, RequestLedgerEntry>()

    init {
        loadFromDisk()
    }

    fun find(requestId: String): RequestLedgerEntry? = synchronized(lock) { entries[requestId] }

    fun all(): List<RequestLedgerEntry> = synchronized(lock) { entries.values.toList() }

    /** Saves an outbound request BEFORE it crosses the network. */
    fun recordOutboundBeforeSend(
        requestId: String,
        payloadHash: String,
        localPeerId: String,
        hostDeviceId: String,
        chatId: String? = null,
    ): LedgerRecordResult = synchronized(lock) {
        val existing = entries[requestId]
        if (existing != null) {
            return@synchronized if (existing.payloadHash == payloadHash) {
                LedgerRecordResult.Duplicate(existing)
            } else {
                LedgerRecordResult.Conflict(existing)
            }
        }
        val now = clock()
        val entry = RequestLedgerEntry(
            requestId = requestId,
            payloadHash = payloadHash,
            peerDeviceId = localPeerId,
            hostDeviceId = hostDeviceId,
            chatId = chatId,
            state = RequestOutcomeState.SENT_UNCONFIRMED,
            createdAtMs = now,
            updatedAtMs = now,
        )
        putAndPersist(entry)
        LedgerRecordResult.Recorded(entry)
    }

    /** Records host acceptance BEFORE dispatching the run or tool. */
    fun recordHostAcceptance(
        requestId: String,
        payloadHash: String,
        peerDeviceId: String,
        hostDeviceId: String,
        chatId: String,
        runId: String,
        queueId: String? = null,
    ): LedgerRecordResult = synchronized(lock) {
        val existing = entries[requestId]
        if (existing != null) {
            return@synchronized if (existing.payloadHash == payloadHash && existing.peerDeviceId == peerDeviceId) {
                LedgerRecordResult.Duplicate(existing)
            } else {
                LedgerRecordResult.Conflict(existing)
            }
        }
        val now = clock()
        val entry = RequestLedgerEntry(
            requestId = requestId,
            payloadHash = payloadHash,
            peerDeviceId = peerDeviceId,
            hostDeviceId = hostDeviceId,
            chatId = chatId,
            runId = runId,
            queueId = queueId,
            state = RequestOutcomeState.ACCEPTED,
            createdAtMs = now,
            updatedAtMs = now,
        )
        putAndPersist(entry)
        LedgerRecordResult.Recorded(entry)
    }

    fun updateState(
        requestId: String,
        state: RequestOutcomeState,
        chatId: String? = null,
        runId: String? = null,
        queueId: String? = null,
        detail: String? = null,
    ): RequestLedgerEntry? = synchronized(lock) {
        val existing = entries[requestId] ?: return@synchronized null
        val updated = existing.copy(
            chatId = chatId ?: existing.chatId,
            runId = runId ?: existing.runId,
            queueId = queueId ?: existing.queueId,
            state = state,
            detail = detail ?: existing.detail,
            updatedAtMs = clock(),
        )
        putAndPersist(updated)
        updated
    }

    /** Marks an unconfirmed outbound request as unknown so the UI requires a user decision. */
    fun markOutcomeUnknown(
        requestId: String,
        detail: String = "Outcome unknown. Check the host before retrying.",
    ): RequestLedgerEntry? = updateState(
        requestId = requestId,
        state = RequestOutcomeState.OUTCOME_UNKNOWN,
        detail = detail,
    )

    /** Returns outbound requests for [hostDeviceId] whose reply was lost before confirmation. */
    fun pendingVerification(hostDeviceId: String): List<RequestLedgerEntry> = synchronized(lock) {
        entries.values.filter {
            it.hostDeviceId == hostDeviceId && it.state == RequestOutcomeState.SENT_UNCONFIRMED
        }
    }

    private fun putAndPersist(entry: RequestLedgerEntry) {
        entries.remove(entry.requestId)
        entries[entry.requestId] = entry
        while (entries.size > maxEntries) {
            val oldest = entries.keys.iterator().next()
            entries.remove(oldest)
        }
        persistToDisk()
    }

    private fun loadFromDisk() {
        if (!file.isFile) return
        val loaded = runCatching {
            ConnectedNodesJson.json.decodeFromString(
                RequestLedgerFile.serializer(),
                file.readText(Charsets.UTF_8),
            )
        }.getOrNull() ?: return
        entries.clear()
        for (item in loaded.entries) {
            entries[item.requestId] = item
        }
    }

    private fun persistToDisk() {
        val parent = file.absoluteFile.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val temp = File.createTempFile("ledger-", ".tmp", parent)
        try {
            val payload = ConnectedNodesJson.json.encodeToString(RequestLedgerFile(entries.values.toList()))
            temp.writeText(payload, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                file.writeText(payload, Charsets.UTF_8)
                temp.delete()
            }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    companion object {
        const val MAX_ENTRIES = 2_000

        /** Deterministic SHA-256 hex digest over payload fields, safe on Android API 30+. */
        fun payloadHash(vararg parts: String?): String {
            val digest = MessageDigest.getInstance("SHA-256")
            for (part in parts) {
                val bytes = (part ?: "\u0000").toByteArray(Charsets.UTF_8)
                digest.update(bytes)
                digest.update(0.toByte())
            }
            val raw = digest.digest()
            val out = StringBuilder(raw.size * 2)
            for (b in raw) {
                val hi = (b.toInt() ushr 4) and 0xF
                val lo = b.toInt() and 0xF
                out.append(HEX[hi])
                out.append(HEX[lo])
            }
            return out.toString()
        }

        private const val HEX = "0123456789abcdef"
    }
}
