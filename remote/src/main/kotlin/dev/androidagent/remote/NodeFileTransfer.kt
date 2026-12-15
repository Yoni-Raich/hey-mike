/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerIdentity
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Allowed file reference scopes over `mike-node/1`. Never exposes arbitrary local paths. */
enum class NodeFileScope {
    PROJECT,
    CHAT_PRIVATE,
    SELECTED,
}

/** Result of a scoped file transfer with SHA-256 verification. */
data class NodeFileTransferResult(
    val ok: Boolean,
    val sha256: String = "",
    val errorCode: String? = null,
    val message: String = "",
)

/**
 * Target-side handler for scoped, bounded, integrity-checked file transfers over `mike-node/1`.
 *
 * Guarantees:
 * - Enforces `targetDeviceId`, `NodeGrant.FILE_TRANSFER`, and scope root boundaries (`PROJECT`
 *   inside `allowedProjects`, `CHAT_PRIVATE` inside chat roots, `SELECTED` inside approved roots).
 * - Rejects path traversal (`..`, absolute paths, symlinks escaping the scope root).
 * - Enforces hard byte cap (`maxTransferBytes`), explicit `overwriteConsent` when destination
 *   already exists, streaming SHA-256 verification, and post-transfer grant re-check before atomic move.
 */
class NodeFileTransferEndpoint(
    private val localIdentity: () -> PeerIdentity,
    private val grantStore: PeerGrantStore,
    private val allowedChatRoots: () -> Set<String> = { emptySet() },
    private val allowedSelectedRoots: () -> Set<String> = { emptySet() },
    private val maxTransferBytes: Long = MAX_TRANSFER_BYTES,
) : AutoCloseable {
    private class ActiveReceive(
        val transferId: String,
        val peerDeviceId: String,
        val scope: NodeFileScope,
        val scopeRoot: File,
        val destination: File,
        val tempFile: File,
        val output: FileOutputStream,
        val expectedBytes: Long,
        val expectedSha256: String,
        val overwriteConsent: Boolean,
        val digest: MessageDigest = MessageDigest.getInstance("SHA-256"),
        var receivedBytes: Long = 0L,
        @Volatile var aborted: Boolean = false,
    )

    private val active = ConcurrentHashMap<String, ActiveReceive>()
    private val unsubscribe = grantStore.addAccessChangeListener(::onAccessChanged)

    fun handleMessage(session: NodeMuxSession, envelope: NodeWireEnvelope) {
        when (val msg = envelope.message) {
            is NodeWireMessage.FileTransferInit -> handleInit(session, envelope, msg)
            is NodeWireMessage.FileChunk -> if (ownedBy(session, msg.transferId)) handleChunk(msg)
            is NodeWireMessage.FileTransferDone -> if (ownedBy(session, msg.transferId)) {
                handleDone(session, envelope, msg)
            } else {
                session.reply(
                    envelope,
                    NodeWireMessage.FileTransferDone(
                        requestId = msg.requestId,
                        transferId = msg.transferId,
                        ok = false,
                        errorCode = "UNKNOWN_TRANSFER",
                        message = "Transfer was cancelled or not found.",
                    ),
                )
            }
            else -> Unit
        }
    }

    /** Chunks and commits are accepted only from the peer that started the transfer. */
    private fun ownedBy(session: NodeMuxSession, transferId: String): Boolean =
        active[transferId]?.peerDeviceId?.let { it == session.peerIdentity.deviceId } ?: false

    fun onSessionClosed(peerDeviceId: String) {
        for ((id, item) in active.entries) {
            if (item.peerDeviceId == peerDeviceId && active.remove(id, item)) {
                abortAndCleanup(item)
            }
        }
    }

    private fun handleInit(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        req: NodeWireMessage.FileTransferInit,
    ) {
        val peerId = session.peerIdentity.deviceId
        val scope = runCatching { NodeFileScope.valueOf(req.scope) }.getOrNull()
        if (scope == null) {
            rejectInit(session, envelope, req.requestId, "INVALID_SCOPE", "Unsupported file scope: ${req.scope}")
            return
        }
        val auth = authorizeTransfer(peerId, req.targetDeviceId, scope, req.scopeRoot)
        if (!auth.allowed) {
            rejectInit(session, envelope, req.requestId, auth.reason?.name ?: "DENIED", auth.detail)
            return
        }
        if (req.totalBytes !in 0L..maxTransferBytes) {
            rejectInit(
                session,
                envelope,
                req.requestId,
                "FILE_TOO_LARGE",
                "File size ${req.totalBytes} exceeds limit of $maxTransferBytes bytes.",
            )
            return
        }
        if (active.values.count { it.peerDeviceId == peerId } >= MAX_ACTIVE_PER_PEER) {
            rejectInit(session, envelope, req.requestId, "TOO_MANY_TRANSFERS", "Wait for a running transfer to finish.")
            return
        }
        val resolved = resolveScopedTarget(req.scopeRoot, req.relativePath)
        if (resolved == null) {
            rejectInit(session, envelope, req.requestId, "INVALID_PATH", "Target path escapes the allowed scope.")
            return
        }
        val (canonicalRoot, destFile) = resolved
        if (destFile.exists() && !req.overwriteConsent) {
            rejectInit(
                session,
                envelope,
                req.requestId,
                "OVERWRITE_REQUIRED",
                "Destination file already exists. Explicit overwrite consent is required.",
            )
            return
        }
        val parent = destFile.parentFile ?: canonicalRoot
        if (!parent.exists()) parent.mkdirs()
        val tempFile = File.createTempFile("mike-xfer-", ".part", parent)
        val transferId = "xfer-${UUID.randomUUID()}"
        val receive = ActiveReceive(
            transferId = transferId,
            peerDeviceId = peerId,
            scope = scope,
            scopeRoot = canonicalRoot,
            destination = destFile,
            tempFile = tempFile,
            output = FileOutputStream(tempFile),
            expectedBytes = req.totalBytes,
            expectedSha256 = req.sha256.lowercase(),
            overwriteConsent = req.overwriteConsent,
        )
        active[transferId] = receive
        session.reply(
            envelope,
            NodeWireMessage.FileTransferReady(
                requestId = req.requestId,
                transferId = transferId,
                accepted = true,
            ),
        )
    }

    private fun handleChunk(chunk: NodeWireMessage.FileChunk) {
        val receive = active[chunk.transferId] ?: return
        if (receive.aborted) return
        synchronized(receive) {
            if (receive.aborted) return
            val bytes = runCatching { Base64.getDecoder().decode(chunk.dataBase64) }.getOrNull()
            if (bytes == null) {
                receive.aborted = true
                return
            }
            if (receive.receivedBytes + bytes.size > maxTransferBytes || receive.receivedBytes + bytes.size > receive.expectedBytes) {
                receive.aborted = true
                return
            }
            runCatching {
                receive.output.write(bytes)
                receive.digest.update(bytes)
                receive.receivedBytes += bytes.size
            }.onFailure {
                receive.aborted = true
            }
        }
    }

    private fun handleDone(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        req: NodeWireMessage.FileTransferDone,
    ) {
        val receive = active.remove(req.transferId)
        if (receive == null) {
            session.reply(
                envelope,
                NodeWireMessage.FileTransferDone(
                    requestId = req.requestId,
                    transferId = req.transferId,
                    ok = false,
                    errorCode = "UNKNOWN_TRANSFER",
                    message = "Transfer was cancelled or not found.",
                ),
            )
            return
        }
        synchronized(receive) {
            runCatching { receive.output.flush() }
            runCatching { receive.output.close() }
            if (receive.aborted) {
                receive.tempFile.delete()
                session.reply(
                    envelope,
                    NodeWireMessage.FileTransferDone(
                        requestId = req.requestId,
                        transferId = req.transferId,
                        ok = false,
                        errorCode = "TRANSFER_ABORTED",
                        message = "Transfer aborted due to revocation or invalid chunk.",
                    ),
                )
                return
            }

            // Re-check grant + scope BEFORE committing the file!
            val postAuth = authorizeTransfer(
                receive.peerDeviceId,
                localIdentity().deviceId,
                receive.scope,
                receive.scopeRoot.path,
            )
            if (!postAuth.allowed) {
                receive.tempFile.delete()
                session.reply(
                    envelope,
                    NodeWireMessage.FileTransferDone(
                        requestId = req.requestId,
                        transferId = req.transferId,
                        ok = false,
                        errorCode = postAuth.reason?.name ?: "DENIED",
                        message = postAuth.detail.ifBlank { "File transfer grant was revoked." },
                    ),
                )
                return
            }

            val actualHash = hexDigest(receive.digest.digest())
            if (receive.receivedBytes != receive.expectedBytes || actualHash != receive.expectedSha256) {
                receive.tempFile.delete()
                session.reply(
                    envelope,
                    NodeWireMessage.FileTransferDone(
                        requestId = req.requestId,
                        transferId = req.transferId,
                        ok = false,
                        sha256 = actualHash,
                        errorCode = "CHECKSUM_MISMATCH",
                        message = "File integrity verification failed.",
                    ),
                )
                return
            }

            if (receive.destination.exists() && !receive.overwriteConsent) {
                receive.tempFile.delete()
                session.reply(
                    envelope,
                    NodeWireMessage.FileTransferDone(
                        requestId = req.requestId,
                        transferId = req.transferId,
                        ok = false,
                        errorCode = "OVERWRITE_REQUIRED",
                        message = "Destination appeared before commit without overwrite consent.",
                    ),
                )
                return
            }

            val committed = moveAtomically(receive.tempFile, receive.destination)
            if (!committed) {
                receive.tempFile.delete()
                session.reply(
                    envelope,
                    NodeWireMessage.FileTransferDone(
                        requestId = req.requestId,
                        transferId = req.transferId,
                        ok = false,
                        errorCode = "COMMIT_FAILED",
                        message = "Could not move verified file into place.",
                    ),
                )
                return
            }
            session.reply(
                envelope,
                NodeWireMessage.FileTransferDone(
                    requestId = req.requestId,
                    transferId = req.transferId,
                    ok = true,
                    sha256 = actualHash,
                ),
            )
        }
    }

    private fun authorizeTransfer(
        peerId: String,
        targetDeviceId: String,
        scope: NodeFileScope,
        scopeRoot: String,
    ): dev.androidagent.core.GrantDecision {
        val projectCheckPath = if (scope == NodeFileScope.PROJECT) scopeRoot else null
        val base = grantStore.authorizeInboundOperation(
            peerDeviceId = peerId,
            targetDeviceId = targetDeviceId,
            grant = NodeGrant.FILE_TRANSFER,
            projectPath = projectCheckPath,
        )
        if (!base.allowed) return base
        return when (scope) {
            NodeFileScope.PROJECT -> base
            NodeFileScope.CHAT_PRIVATE -> {
                if (PeerGrantStore.isPathWithinAllowedProjects(scopeRoot, allowedChatRoots())) {
                    base
                } else {
                    dev.androidagent.core.GrantDecision.deny(
                        GrantDenialReason.PROJECT_NOT_ALLOWED,
                        "Chat folder is outside allowed chat-private roots.",
                    )
                }
            }
            NodeFileScope.SELECTED -> {
                if (PeerGrantStore.isPathWithinAllowedProjects(scopeRoot, allowedSelectedRoots())) {
                    base
                } else {
                    dev.androidagent.core.GrantDecision.deny(
                        GrantDenialReason.PROJECT_NOT_ALLOWED,
                        "Selected folder is not authorized for file transfer.",
                    )
                }
            }
        }
    }

    private fun resolveScopedTarget(scopeRoot: String, relativePath: String): Pair<File, File>? {
        val trimmed = relativePath.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("/") || trimmed.startsWith("\\") || trimmed.contains(":")) {
            return null
        }
        val segments = trimmed.replace('\\', '/').split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        val canonicalRoot = runCatching { File(scopeRoot).canonicalFile }.getOrNull() ?: return null
        val dest = runCatching { File(canonicalRoot, segments.joinToString(File.separator)).canonicalFile }.getOrNull()
            ?: return null
        if (!PeerGrantStore.isSameOrDescendant(dest, canonicalRoot) || dest == canonicalRoot) return null
        return canonicalRoot to dest
    }

    private fun onAccessChanged(event: AccessChangeEvent) {
        val revoke = event.liveDisabled || event.unpaired ||
            NodeGrant.FILE_TRANSFER in event.revokedGrants ||
            event.revokedProjects.isNotEmpty()
        if (!revoke) return
        for ((id, item) in active.entries) {
            if (event.peerDeviceId == null || item.peerDeviceId == event.peerDeviceId) {
                item.aborted = true
                if (active.remove(id, item)) abortAndCleanup(item)
            }
        }
    }

    private fun abortAndCleanup(item: ActiveReceive) {
        synchronized(item) {
            item.aborted = true
            runCatching { item.output.close() }
            runCatching { item.tempFile.delete() }
        }
    }

    private fun rejectInit(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        requestId: String,
        code: String,
        message: String,
    ) {
        session.reply(
            envelope,
            NodeWireMessage.FileTransferReady(
                requestId = requestId,
                transferId = "",
                accepted = false,
                errorCode = code,
                message = message,
            ),
            NodeFramePriority.CONTROL,
        )
    }

    private fun moveAtomically(src: File, dest: File): Boolean {
        if (dest.exists() && !dest.delete()) return false
        if (src.renameTo(dest)) return true
        return runCatching {
            src.inputStream().use { input -> dest.outputStream().use { output -> input.copyTo(output) } }
            src.delete()
            true
        }.getOrDefault(false)
    }

    override fun close() {
        unsubscribe()
        active.values.forEach(::abortAndCleanup)
        active.clear()
    }

    companion object {
        const val MAX_TRANSFER_BYTES = 16L * 1024L * 1024L
        const val CHUNK_BYTES = 64 * 1024
        const val MAX_ACTIVE_PER_PEER = 4

        fun sha256File(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(16 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read < 0) break
                    digest.update(buf, 0, read)
                }
            }
            return hexDigest(digest.digest())
        }

        private fun hexDigest(raw: ByteArray): String {
            val hex = "0123456789abcdef"
            val sb = StringBuilder(raw.size * 2)
            for (b in raw) {
                sb.append(hex[(b.toInt() ushr 4) and 0xF])
                sb.append(hex[b.toInt() and 0xF])
            }
            return sb.toString()
        }
    }
}

/** Client-side helper to push one scoped file over `mike-node/1` on `DATA` priority with SHA-256 verification. */
object NodeFileTransferClient {
    suspend fun sendFile(
        session: NodeMuxSession,
        targetDeviceId: String,
        sourceFile: File,
        scope: NodeFileScope,
        scopeRoot: String,
        relativePath: String,
        overwriteConsent: Boolean = false,
        chunkSize: Int = NodeFileTransferEndpoint.CHUNK_BYTES,
        onBeforeDone: (suspend () -> Unit)? = null,
    ): NodeFileTransferResult {
        if (!sourceFile.isFile) {
            return NodeFileTransferResult(false, errorCode = "SOURCE_MISSING", message = "Source file does not exist.")
        }
        val totalBytes = sourceFile.length()
        val expectedSha = NodeFileTransferEndpoint.sha256File(sourceFile)
        val initReply = session.request(
            NodeWireMessage.FileTransferInit(
                requestId = UUID.randomUUID().toString(),
                targetDeviceId = targetDeviceId,
                direction = "PUSH",
                scope = scope.name,
                scopeRoot = scopeRoot,
                relativePath = relativePath,
                totalBytes = totalBytes,
                sha256 = expectedSha,
                overwriteConsent = overwriteConsent,
            ),
        )
        if (initReply !is NodeWireMessage.FileTransferReady || !initReply.accepted) {
            val err = initReply as? NodeWireMessage.FileTransferReady
            return NodeFileTransferResult(
                ok = false,
                errorCode = err?.errorCode ?: "REJECTED",
                message = err?.message ?: "Transfer rejected.",
            )
        }
        val transferId = initReply.transferId
        val buffer = ByteArray(chunkSize.coerceIn(1024, 256 * 1024))
        var offset = 0L
        FileInputStream(sourceFile).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                val slice = if (read == buffer.size) buffer else buffer.copyOf(read)
                val encoded = Base64.getEncoder().encodeToString(slice)
                val isLast = offset + read >= totalBytes
                session.send(
                    NodeWireMessage.FileChunk(
                        transferId = transferId,
                        offset = offset,
                        dataBase64 = encoded,
                        eof = isLast,
                    ),
                    priority = NodeFramePriority.DATA,
                )
                offset += read
            }
        }
        onBeforeDone?.invoke()
        val doneReply = session.request(
            NodeWireMessage.FileTransferDone(
                requestId = UUID.randomUUID().toString(),
                transferId = transferId,
                ok = true,
                sha256 = expectedSha,
            ),
        )
        return when (doneReply) {
            is NodeWireMessage.FileTransferDone -> NodeFileTransferResult(
                ok = doneReply.ok && doneReply.sha256.equals(expectedSha, ignoreCase = true),
                sha256 = doneReply.sha256,
                errorCode = doneReply.errorCode,
                message = doneReply.message,
            )
            is NodeWireMessage.ErrorFrame -> NodeFileTransferResult(false, errorCode = doneReply.code, message = doneReply.message)
            else -> throw IOException("Unexpected reply to FileTransferDone")
        }
    }
}
