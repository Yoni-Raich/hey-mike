/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeProtocol
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.PeerRouteKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Raised when a framed outbound message cannot be queued because the link is full or closed. */
class NodeLinkQueueFullException(message: String) : IOException(message)

/**
 * Full-duplex framed `mike-node/1` session with two-priority scheduling
 * ([NodeFramePriority.CONTROL] always overtakes [NodeFramePriority.DATA]),
 * bounded frame sizes, bounded queue depth, and safe malformed-frame teardown.
 */
class NodeMuxSession(
    val localIdentity: PeerIdentity,
    val peerIdentity: PeerIdentity,
    val route: PeerRouteKind,
    /** Whether the remote peer accepted our credentials for requests we send to it. */
    val callerAuthorizedOnPeer: Boolean,
    /** Whether the remote peer authenticated with a valid inbound credential for THIS device. */
    val peerAuthorizedLocally: Boolean,
    initialPeerGrants: Set<NodeGrant>,
    initialPeerAllowedProjects: Set<String>,
    private val input: DataInputStream,
    private val output: DataOutputStream,
    private val closeUnderlying: Closeable,
    val maxFrameBytes: Int = NodeProtocol.MAX_FRAME_BYTES,
    val maxQueueDepth: Int = NodeProtocol.MAX_QUEUE_DEPTH,
    private val onMessage: suspend (NodeMuxSession, NodeWireEnvelope) -> Unit = { _, _ -> },
    private val onClosed: (NodeMuxSession, String) -> Unit = { _, _ -> },
) : AutoCloseable {
    private val queueLock = Object()
    private val controlQueue = ArrayDeque<ByteArray>()
    private val dataQueue = ArrayDeque<ByteArray>()
    private val seq = AtomicLong(0L)
    private val closed = AtomicBoolean(false)
    private val closedLatch = CountDownLatch(1)
    private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<NodeWireMessage>>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * File and preview streams depend on frame order (chunks before their commit, bytes in sequence). Those
     * frames go through one ordered lane; everything else is still handled concurrently so Stop and approvals
     * never wait behind a transfer. The bounded lane holds the reader back when a handler falls behind.
     */
    private val orderedLane = Channel<NodeWireEnvelope>(ORDERED_LANE_CAPACITY)
    private val orderedWorker = scope.launch {
        for (envelope in orderedLane) dispatch(envelope)
    }

    private val mutablePeerGrants = MutableStateFlow(initialPeerGrants)
    val peerGrants: StateFlow<Set<NodeGrant>> = mutablePeerGrants.asStateFlow()

    private val mutablePeerAllowedProjects = MutableStateFlow(initialPeerAllowedProjects)
    val peerAllowedProjects: StateFlow<Set<String>> = mutablePeerAllowedProjects.asStateFlow()

    @Volatile
    private var writerPaused: Boolean = false

    val isClosed: Boolean get() = closed.get()

    private val writerThread = Thread(::writeLoop, "mike-node-writer-${peerIdentity.deviceId.take(8)}").apply {
        isDaemon = true
    }

    private val readerThread = Thread(::readLoop, "mike-node-reader-${peerIdentity.deviceId.take(8)}").apply {
        isDaemon = true
    }

    fun start(): NodeMuxSession {
        writerThread.start()
        readerThread.start()
        return this
    }

    /** Test hook to hold the writer thread while filling queues to verify CONTROL priority. */
    internal fun setWriterPaused(paused: Boolean) {
        synchronized(queueLock) {
            writerPaused = paused
            if (!paused) queueLock.notifyAll()
        }
    }

    /** Sends a fire-and-forget frame or reply using bounded priority queuing. */
    fun send(
        message: NodeWireMessage,
        correlationId: String = "",
        priority: NodeFramePriority = NodeProtocol.defaultPriority(message),
    ) {
        if (closed.get()) throw IOException("Node session is closed")
        val envelope = NodeWireEnvelope(
            seq = seq.incrementAndGet(),
            correlationId = correlationId,
            priority = priority,
            message = message,
        )
        val encoded = NodeProtocol.encodeEnvelope(envelope, maxFrameBytes)
        synchronized(queueLock) {
            if (closed.get()) throw IOException("Node session is closed")
            val totalQueued = controlQueue.size + dataQueue.size
            if (totalQueued >= maxQueueDepth) {
                if (priority == NodeFramePriority.CONTROL && dataQueue.isNotEmpty()) {
                    // Never let bulk DATA frames block Stop, approvals, or revocation.
                    dataQueue.removeLast()
                } else {
                    throw NodeLinkQueueFullException("Outbound link queue full ($maxQueueDepth frames)")
                }
            }
            if (priority == NodeFramePriority.CONTROL) {
                controlQueue.addLast(encoded)
            } else {
                dataQueue.addLast(encoded)
            }
            queueLock.notifyAll()
        }
    }

    /** Sends a correlated request and awaits its response within [timeoutMs]. */
    suspend fun request(
        message: NodeWireMessage,
        priority: NodeFramePriority = NodeProtocol.defaultPriority(message),
        timeoutMs: Long = NodeProtocol.DEFAULT_REQUEST_TIMEOUT_MS,
    ): NodeWireMessage {
        val correlationId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<NodeWireMessage>()
        pendingRequests[correlationId] = deferred
        try {
            send(message, correlationId = correlationId, priority = priority)
            return withTimeout(timeoutMs) { deferred.await() }
        } finally {
            pendingRequests.remove(correlationId)
        }
    }

    /** Replies directly to an incoming correlated request envelope. */
    fun reply(
        to: NodeWireEnvelope,
        message: NodeWireMessage,
        priority: NodeFramePriority = NodeProtocol.defaultPriority(message),
    ) {
        send(message, correlationId = to.correlationId, priority = priority)
    }

    /** Blocks the calling thread until this session closes. */
    fun awaitClosed(timeoutMs: Long = 0L): Boolean =
        if (timeoutMs <= 0L) {
            closedLatch.await()
            true
        } else {
            closedLatch.await(timeoutMs, TimeUnit.MILLISECONDS)
        }

    override fun close() = close("closed")

    fun close(reason: String) {
        if (!closed.compareAndSet(false, true)) return
        synchronized(queueLock) {
            writerPaused = false
            controlQueue.clear()
            dataQueue.clear()
            queueLock.notifyAll()
        }
        val failure = IOException("Node link closed ($reason)")
        for ((id, deferred) in pendingRequests.entries) {
            if (pendingRequests.remove(id, deferred)) {
                deferred.completeExceptionally(failure)
            }
        }
        runCatching { closeUnderlying.close() }
        orderedLane.close()
        scope.cancel()
        closedLatch.countDown()
        runCatching { onClosed(this, reason) }
    }

    private fun writeLoop() {
        try {
            while (!closed.get()) {
                val frame: ByteArray? = synchronized(queueLock) {
                    while (!closed.get() && (writerPaused || (controlQueue.isEmpty() && dataQueue.isEmpty()))) {
                        queueLock.wait(250L)
                    }
                    if (closed.get()) null
                    else if (controlQueue.isNotEmpty()) controlQueue.removeFirst()
                    else if (dataQueue.isNotEmpty()) dataQueue.removeFirst()
                    else null
                }
                if (frame == null) continue
                output.writeInt(frame.size)
                output.write(frame)
                output.flush()
            }
        } catch (_: Exception) {
            close("write-error")
        }
    }

    private fun readLoop() {
        try {
            while (!closed.get()) {
                val size = input.readInt()
                if (size !in 1..maxFrameBytes) {
                    sendErrorBestEffort("FRAME_TOO_LARGE", "Frame size $size exceeds limit $maxFrameBytes.")
                    close("frame-too-large")
                    return
                }
                val bytes = ByteArray(size)
                input.readFully(bytes)
                val envelope = try {
                    NodeProtocol.decodeEnvelope(bytes, maxFrameBytes)
                } catch (_: Exception) {
                    sendErrorBestEffort("MALFORMED_FRAME", "Malformed wire frame.")
                    close("malformed-frame")
                    return
                }
                handleIncoming(envelope)
            }
        } catch (_: Exception) {
            close("read-eof")
        }
    }

    private fun handleIncoming(envelope: NodeWireEnvelope) {
        val message = envelope.message
        if (message is NodeWireMessage.Ping) {
            runCatching { reply(envelope, NodeWireMessage.Pong(message.sentAtMs), NodeFramePriority.CONTROL) }
            return
        }
        if (message is NodeWireMessage.GrantsChanged) {
            mutablePeerGrants.value = message.grantedToPeer
            mutablePeerAllowedProjects.value = message.allowedProjects
            if (!message.liveEnabled) {
                close("peer-live-disabled")
                return
            }
        }
        if (envelope.correlationId.isNotEmpty()) {
            val waiter = pendingRequests.remove(envelope.correlationId)
            if (waiter != null) {
                waiter.complete(message)
                return
            }
        }
        if (isOrdered(message)) {
            orderedLane.trySendBlocking(envelope)
            return
        }
        scope.launch { dispatch(envelope) }
    }

    private suspend fun dispatch(envelope: NodeWireEnvelope) {
        runCatching { onMessage(this@NodeMuxSession, envelope) }
            .onFailure { err ->
                if (envelope.correlationId.isNotEmpty()) {
                    runCatching {
                        reply(
                            envelope,
                            NodeWireMessage.ErrorFrame(
                                code = "HANDLER_ERROR",
                                message = err.message ?: "Request failed",
                            ),
                            NodeFramePriority.CONTROL,
                        )
                    }
                }
            }
    }

    private fun sendErrorBestEffort(code: String, message: String) {
        runCatching {
            val envelope = NodeWireEnvelope(
                seq = seq.incrementAndGet(),
                priority = NodeFramePriority.CONTROL,
                message = NodeWireMessage.ErrorFrame(code = code, message = message),
            )
            val encoded = NodeProtocol.encodeEnvelope(envelope, maxFrameBytes)
            output.writeInt(encoded.size)
            output.write(encoded)
            output.flush()
        }
    }

    private companion object {
        const val ORDERED_LANE_CAPACITY = 256

        fun isOrdered(message: NodeWireMessage): Boolean = when (message) {
            is NodeWireMessage.FileTransferInit,
            is NodeWireMessage.FileChunk,
            is NodeWireMessage.FileTransferDone,
            is NodeWireMessage.PreviewOpen,
            is NodeWireMessage.PreviewData,
            is NodeWireMessage.PreviewClose,
            -> true
            else -> false
        }
    }
}
