/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app

import dev.androidagent.core.ChatHostBindingStore
import dev.androidagent.core.EngineKind
import dev.androidagent.core.NodeActiveChatWire
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.PeerRouteKind
import dev.androidagent.core.RequestLedger
import dev.androidagent.core.RunPhase
import dev.androidagent.remote.NodeMuxSession
import dev.androidagent.remote.RemoteNodeClient
import dev.androidagent.remote.RemoteSubmitResult
import dev.androidagent.uilogic.summary
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The computer's runs on the phone, over a real session in memory; the computer here only answers as told. */
class PcLiveRunsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val phone = PeerIdentity("phone", "Mobile", PeerDeviceKind.PHONE, "1")
    private val pc = PeerIdentity("pc", "Studio", PeerDeviceKind.DESKTOP, "1")

    private val laptop = PeerIdentity("other", "Laptop", PeerDeviceKind.DESKTOP, "1")

    private inner class Rig(scope: CoroutineScope) {
        val got = CopyOnWriteArrayList<NodeWireMessage>()
        @Volatile var active = listOf(NodeActiveChatWire("chat", "WORKING", "Reading", 5L))
        @Volatile var status = "WORKING"
        @Volatile var writing: String? = "Half a"
        @Volatile var question: String? = null
        val links = MutableStateFlow<Map<String, PeerLinkState>>(emptyMap())
        val open = MutableStateFlow<String?>(null)
        @Volatile var link: NodeMuxSession? = null
        @Volatile var computer: NodeMuxSession? = null
        @Volatile var otherLink: NodeMuxSession? = null
        @Volatile var otherHost: NodeMuxSession? = null
        @Volatile var otherActive = false
        val client = RemoteNodeClient("phone", RequestLedger(tmp.newFile()), ChatHostBindingStore(tmp.newFile(), "phone"))
        val runs: PcLiveRuns = PcLiveRuns(
            client, { peer -> (if (peer == "pc") link else otherLink)?.takeUnless { it.isClosed } }, links,
            { peer ->
                val other = peer == "other"
                val live = if (other) listOf(NodeActiveChatWire("chat", "WORKING")).filter { otherActive } else active
                NodeWireMessage.StatusResponse(requestId = "s", identity = if (other) laptop else pc, activeChats = live)
            },
            open, scope, pollMs = 50, retryMs = 200,
        )

        fun snapshot(request: String) = NodeWireMessage.ChatSnapshot(
            requestId = request, hostDeviceId = "pc", chatId = "chat", title = "Chat", engine = EngineKind.CODEX, runId = "run-1", runStatus = status, runSeq = got.size + 1L,
            messages = emptyList(), streamingText = writing, runDetail = question,
        )

        private suspend fun answer(at: NodeMuxSession, envelope: NodeWireEnvelope) {
            val message = envelope.message
            got += message
            when (message) {
                is NodeWireMessage.WatchChat -> at.reply(envelope, snapshot(message.requestId))
                is NodeWireMessage.SubmitTurn -> at.reply(envelope, NodeWireMessage.SubmitAccepted(message.requestId, "pc", "chat", "run-1"))
                is NodeWireMessage.StopRun -> { active = emptyList(); at.reply(envelope, NodeWireMessage.StopReply(message.requestId, "pc", "chat", "run-1", confirmed = true, state = "STOPPED")) }
                else -> Unit
            }
        }

        fun connect() {
            val toPc = PipedInputStream(1 shl 16); val fromPhone = PipedOutputStream(toPc)
            val toPhone = PipedInputStream(1 shl 16); val fromPc = PipedOutputStream(toPhone)
            val close = Closeable { listOf(toPc, fromPhone, toPhone, fromPc).forEach { runCatching { it.close() } } }
            computer = session(pc, phone, toPc, fromPc, close) { s, e -> answer(s, e) }
            link = session(phone, pc, toPhone, fromPhone, close) { s, e -> runs.onMessage(s, e) }
            links.value = mapOf("pc" to PeerLinkState(connected = true))
        }

        fun connectLaptop() {
            val toPc = PipedInputStream(1 shl 16); val fromPhone = PipedOutputStream(toPc)
            val toPhone = PipedInputStream(1 shl 16); val fromPc = PipedOutputStream(toPhone)
            val close = Closeable { listOf(toPc, fromPhone, toPhone, fromPc).forEach { runCatching { it.close() } } }
            otherHost = session(laptop, phone, toPc, fromPc, close) { at, envelope ->
                val request = envelope.message
                if (request is NodeWireMessage.WatchChat) at.reply(envelope, snapshot(request.requestId).copy(
                    hostDeviceId = "other", runId = "run-2", runStatus = if (otherActive) "WORKING" else "IDLE",
                ))
            }
            otherLink = session(phone, laptop, toPhone, fromPhone, close) { s, e -> runs.onMessage(s, e) }
            links.value = links.value + ("other" to PeerLinkState(connected = true))
        }

        fun drop() {
            link?.close(); computer?.close(); otherLink?.close(); otherHost?.close()
            links.value = emptyMap()
        }

        suspend fun until(what: (PcRun?) -> Boolean): PcRun? = withTimeout(8_000) { runs.runs.first { what(it["chat"]) }["chat"] }
    }

    private fun session(
        me: PeerIdentity, other: PeerIdentity, input: PipedInputStream, output: PipedOutputStream, close: Closeable,
        onMessage: suspend (NodeMuxSession, NodeWireEnvelope) -> Unit,
    ) = NodeMuxSession(
        localIdentity = me, peerIdentity = other, route = PeerRouteKind.DIRECT, callerAuthorizedOnPeer = true, peerAuthorizedLocally = true,
        initialPeerGrants = setOf(NodeGrant.VIEW_CHATS), initialPeerAllowedProjects = emptySet(),
        input = DataInputStream(input), output = DataOutputStream(output), closeUnderlying = close, onMessage = onMessage,
    ).also { it.start() }

    private fun rig(block: suspend Rig.() -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val rig = Rig(scope)
        try { rig.connect(); rig.block() } finally { scope.cancel(); rig.drop(); rig.client.close() }
    }

    @Test(timeout = 20_000) fun aRunOnTheComputerIsListedWithoutOpeningItsChat() = rig {
        val run = until { it != null }!!
        assertEquals("Studio", run.hostName)
        assertEquals(RunPhase.THINKING, run.state.phase)
        assertEquals("Working on Studio", run.state.status)
        assertEquals(5L, run.state.startedAt)
        assertNull("Nobody looks at it", runs.view.value)
        active = emptyList()
        until { it == null }
    }

    @Test(timeout = 20_000) fun theOpenChatIsSeenWordByWordJoinedQueuedAndStopped() = rig {
        open.value = "chat"
        val live = withTimeout(8_000) { runs.view.first { it?.streamingText == "Half a" } }!!
        assertTrue(live.active)
        val run = until { it?.runId == "run-1" }!!

        assertTrue(runs.send(run, "Also this") is RemoteSubmitResult.Accepted)
        assertTrue(runs.send(run, "And then", queue = true) is RemoteSubmitResult.Accepted)
        assertEquals(listOf("Also this" to false, "And then" to true), got.filterIsInstance<NodeWireMessage.SubmitTurn>().map { it.prompt to it.queue })

        assertEquals(listOf("run-1", "run-1"), got.filterIsInstance<NodeWireMessage.SubmitTurn>().map { it.expectedRunId })
        assertTrue(runs.stop(run).confirmed)
        assertEquals("run-1", got.filterIsInstance<NodeWireMessage.StopRun>().single().runId)
    }

    @Test(timeout = 20_000) fun aSecondComputerStartingTheSameChatTakesOverTheWatch() = rig {
        status = "IDLE"
        active = emptyList()
        connectLaptop()
        open.value = "chat"
        withTimeout(5_000) { runs.view.first { it?.hostDeviceId == "pc" && !it.active } }
        otherActive = true
        assertEquals("other", until { it?.runId == "run-2" }?.peerId)
        withTimeout(5_000) { while (got.none { it is NodeWireMessage.UnwatchChat }) delay(20) }
        // A late push from the old watch must not take over the new one.
        computer!!.send(snapshot("late").copy(runSeq = 100))
        delay(150)
        assertEquals("run-2", runs.of("chat")?.runId)
    }

    @Test(timeout = 20_000) fun losingViewAccessClearsTheRunWithoutDroppingTheLink() = rig {
        open.value = "chat"
        until { it?.runId == "run-1" }
        active = emptyList()
        computer!!.send(NodeWireMessage.GrantsChanged(emptySet()))
        withTimeout(5_000) { runs.view.first { it == null } }
        until { it == null }
        assertFalse(link!!.isClosed)
        computer!!.send(NodeWireMessage.GrantsChanged(setOf(NodeGrant.VIEW_CHATS)))
        until { it?.runId == "run-1" }
    }

    @Test(timeout = 20_000) fun aDroppedLinkShowsNoRunAndTheNextLinkPicksItUp() = rig {
        open.value = "chat"
        until { it?.runId == "run-1" }
        drop()
        until { it == null }
        withTimeout(8_000) { runs.view.first { it == null } }
        writing = "Half a sentence"
        connect()
        withTimeout(8_000) { runs.view.first { it?.streamingText == "Half a sentence" } }
        assertTrue("Nothing is sent again by itself", got.none { it is NodeWireMessage.SubmitTurn })
    }

    @Test(timeout = 20_000) fun closingTheChatEndsItsWatchButNotItsPlaceInTheList() = rig {
        open.value = "chat"
        until { it?.runId == "run-1" }
        open.value = null
        withTimeout(8_000) { while (got.none { it is NodeWireMessage.UnwatchChat }) delay(20) }
        assertNull(withTimeout(8_000) { runs.view.first { it == null } })
        assertFalse(until { it != null } == null)
    }

    @Test(timeout = 20_000) fun aQuestionOnTheComputerIsAQuestionHere() = rig {
        status = "NEEDS_ANSWER"; question = "Which one?\n1. A\n2. B"
        open.value = "chat"
        val run = until { it?.state?.question != null && it.runId == "run-1" }!!
        assertEquals("Which one?\n1. A\n2. B", run.state.question?.question)
        assertTrue(run.state.waitingForUser)
    }

    @Test fun statusesOfTheComputerBecomeThePhasesOfAnOwnRun() {
        fun phase(status: String) = runStateOf("chat", "Studio", status, null, "r", null).phase
        assertEquals(RunPhase.STARTING, phase("STARTING"))
        assertEquals(RunPhase.STOPPING, phase("STOPPING"))
        assertEquals(RunPhase.THINKING, phase("NEEDS_PANEL"))
        listOf("DONE", "IDLE", "STOPPED", "something new").forEach { assertEquals(it, RunPhase.IDLE, phase(it)) }
    }

    @Test fun anApprovalSaysWhatTheComputerAsks() {
        val card = dev.androidagent.core.EngineEvent.Approval(
            "paired-computer:1", dev.androidagent.uilogic.PAIRED_COMPUTER_APPROVAL,
            kotlinx.serialization.json.buildJsonObject {
                put("title", kotlinx.serialization.json.JsonPrimitive("Run a command?")); put("detail", kotlinx.serialization.json.JsonPrimitive("rm build"))
            },
        ).summary()
        assertEquals("Run a command?", card.headline)
        assertEquals(listOf("Details" to "rm build"), card.lines)
    }
}
