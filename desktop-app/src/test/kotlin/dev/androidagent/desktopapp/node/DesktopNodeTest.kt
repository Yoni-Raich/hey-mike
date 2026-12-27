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

package dev.androidagent.desktopapp.node

import dev.androidagent.core.EngineKind
import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.engineclaude.ClaudeComputer
import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameNode
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.local.NodeInstructions
import dev.androidagent.node.local.NodeUpdater
import dev.androidagent.runtime.desktop.DesktopPaths
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.FileTime
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DesktopNodeTest {
    private val base: File = Files.createTempDirectory("mike-e8").toFile()
    private val root = File(base, "צומת mike").apply { mkdirs() }
    private val paths = DesktopPaths(root.absoluteFile)
    private val ready = { name: String -> RuntimeStatus(RuntimePhase.READY, name) }
    private val account = FakeRuntimeHost(paths.codexScratch).apply { status.value = ready("Codex 1") }
    private val chat = FakeRuntimeHost(paths.codexScratch).apply { status.value = ready("Codex 1") }
    private val claudeHost = FakeClaudeHost(paths.claudeScratch).apply { status.value = ready("Claude Code 2") }
    private val forgotten = CopyOnWriteArrayList<String>()

    private fun hosts(codexChat: RuntimeHost = chat) = DesktopHosts(
        paths = paths,
        codexAccount = account,
        codexChat = codexChat,
        claude = claudeHost,
        claudeStartChat = { _, _, _, _, _ -> throw IllegalStateException("no process in tests") },
        claudeForget = { forgotten += it },
    )

    private val engines = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val codex = FakeAgentEngine(EngineKind.CODEX, engines)
    private val claude = FakeAgentEngine(EngineKind.CLAUDE, engines)
    private val codexNames = CopyOnWriteArrayList<String>()
    private val computers = CopyOnWriteArrayList<ClaudeComputer>()

    /** Codex is the fake itself; Claude goes through the real DesktopEngines.claude, recording its computer. */
    private companion object {
        /** The node's own sentences (`FolderSentences`, internal to `:node`). */
        const val IN_ENGINE_SETTINGS = "This folder is part of Codex's or Claude's own settings. Choose a folder outside them."
        const val HOLDS_ENGINE_SETTINGS =
            "This folder holds Codex's or Claude's own settings. Choose a folder that does not, for example a folder inside it."
    }

    /** The user's home in these tests: a temporary folder, never the real one. */
    private val home = File(base, "בית user").apply { mkdirs() }

    private val factory = DesktopNodeFactory(
        codex = { _, _, name -> codexNames += name; codex },
        claude = { h, m, n ->
            DesktopEngines.claude(h, DesktopNode.PARTS, m, n) { _, computer, _ -> computers += computer; claude }
        },
        environment = { emptyMap() },
        userHome = { home.path },
    )
    private val version = AppVersion("0.17.0-test", 1232, "0.17.1232")
    private val opened = mutableListOf<DesktopNode>()
    private val release = CountDownLatch(1)

    private fun start(hosts: DesktopHosts = hosts()): DesktopNode =
        DesktopNode.start(hosts, version, FakeSecretBox(), NodeUpdater.None, "DESK-7 מחשב", factory).also { opened += it }

    @After fun cleanUp() {
        release.countDown()
        opened.forEach { it.close() }
        engines.cancel()
        base.deleteRecursively()
    }

    /** The first value of [flow] that passes [test], waiting at most 10 s. */
    private fun <T> await(flow: Flow<T>, what: String, test: (T) -> Boolean): T = runBlocking {
        withTimeoutOrNull(10_000) { flow.first(test) }
    } ?: throw AssertionError("timed out waiting for $what")

    private fun readyState(node: DesktopNode): NodeState = await(node.node.state, "READY") { it.phase == NodePhase.READY }

    private fun perform(node: DesktopNode, intent: dev.androidagent.node.Intent): IntentResult = runBlocking { node.node.perform(intent) }

    /** Sends as a person can: the window offers Send only once the engine's sign-in was read and the composer is free. */
    private fun submit(node: DesktopNode, id: String, chatId: String, text: String): IntentResult {
        await(node.node.chat(chatId), "a composer that can send") { it.composer.canSubmit }
        return perform(node, Submit(id, chatId, text))
    }

    @Test fun `a fresh root becomes READY with no chat`() {
        val node = start()
        val state = readyState(node)
        assertEquals(emptyList<Any>(), state.chats)
        assertTrue(File(paths.node, "mike.lock").isFile)
        assertEquals(setOf(EngineKind.CODEX, EngineKind.CLAUDE), node.desktop.platform.engines.keys)
        assertEquals(paths.node, node.desktop.platform.storeRoot)
    }

    @Test fun `info is DESKTOP with a stable id across two starts`() {
        val first = start()
        val id = first.node.info.id
        assertEquals(NodeKind.DESKTOP, first.node.info.kind)
        assertEquals(id, UUID.fromString(id).toString())
        readyState(first)
        first.close()
        val second = start()
        assertEquals(id, second.node.info.id)
        assertEquals(NodeKind.DESKTOP, second.node.info.kind)
    }

    @Test fun `a chat is created, a turn gets the fake reply, and after close and start again the chat and its messages are there`() {
        val first = start()
        readyState(first)
        assertEquals(IntentResult.Accepted("c1"), perform(first, AcceptConsent("c1", textVersion = 1)))
        val created = perform(first, CreateChat("n1", engine = Engine.CODEX)) as IntentResult.Accepted
        val chatId = created.value ?: throw AssertionError("CreateChat gave no chat id")
        assertTrue(submit(first, "s1", chatId, "שלום Mike") is IntentResult.Accepted)
        await(first.node.chat(chatId), "the reply") { state ->
            state.messages.any { it.role == MessageRole.ASSISTANT && it.text == "ok" && it.state == MessageState.COMPLETE }
        }
        assertTrue(codex.turns.single().prompt.contains("שלום Mike"))
        assertEquals(emptyList<Any>(), claude.turns)
        first.close()

        val second = start()
        readyState(second)
        await(second.node.state, "the chat after a restart") { state -> state.chats.any { it.id == chatId } }
        val messages = await(second.node.chat(chatId), "the saved messages") { !it.loading && it.messages.size >= 2 }.messages
        assertTrue(messages.any { it.role == MessageRole.USER && it.text == "שלום Mike" })
        assertTrue(messages.any { it.role == MessageRole.ASSISTANT && it.text == "ok" })
    }

    @Test fun `close stops the hosts and frees the store a second start on the same root succeeds`() {
        val first = start()
        readyState(first)
        first.close()
        assertEquals(1, account.stops.get())
        assertEquals(1, chat.stops.get())
        assertEquals(1, claudeHost.stopAlls.get())
        // Idempotent: a second close asks nothing again and does not throw.
        first.close()
        assertEquals(1, chat.stops.get())
        assertEquals(1, claudeHost.stopAlls.get())

        val second = start()
        readyState(second)
    }

    @Test(timeout = 10_000) fun `a start while another node holds the root fails at once with an exception, not a hang`() {
        val first = start()
        try {
            start()
            fail("a second node on the same root")
        } catch (_: IllegalStateException) {
        }
        // The first node is untouched by the refused start.
        readyState(first)
        assertEquals(0, chat.stops.get())
    }

    @Test fun `the node name in settings is the computer name`() {
        val node = start()
        assertEquals("DESK-7 מחשב", readyState(node).settings.nodeName)
        assertEquals("DESK-7 מחשב", codexNames.single())
        assertEquals(NodeInstructions.claude("DESK-7 מחשב"), computers.single().instructions)
    }

    @Test fun `a rename reaches the Claude computer's instructions`() {
        val node = start()
        readyState(node)
        assertTrue(perform(node, RenameNode("r1", "Studio מייק")) is IntentResult.Accepted)
        await(node.node.state, "the new name") { it.settings.nodeName == "Studio מייק" }
        assertEquals(NodeInstructions.claude("Studio מייק"), computers.single().instructions)
    }

    @Test fun `a renamed node gives Codex the new name at the next start`() {
        val first = start()
        readyState(first)
        assertTrue(perform(first, RenameNode("r1", "Studio מייק")) is IntentResult.Accepted)
        await(first.node.state, "the new name") { it.settings.nodeName == "Studio מייק" }
        first.close()
        val second = start()
        assertEquals("Studio מייק", readyState(second).settings.nodeName)
        assertEquals(listOf("DESK-7 מחשב", "Studio מייק"), codexNames.toList())
    }

    @Test fun `the start sweeps a chat folder that has no chat, and keeps a live chat's`() {
        val first = start()
        readyState(first)
        perform(first, AcceptConsent("c1", textVersion = 1))
        val live = (perform(first, CreateChat("n1", engine = Engine.CLAUDE)) as IntentResult.Accepted).value!!
        // A chat with nothing sent is dropped at the next start; this one is a real chat.
        assertTrue(submit(first, "s1", live, "hello") is IntentResult.Accepted)
        await(first.node.chat(live), "the reply") { state -> state.messages.any { it.role == MessageRole.ASSISTANT && it.text == "ok" } }
        first.close()
        val liveFolder = File(File(paths.node, "chats"), live).apply { mkdirs() }
        val stray = UUID.randomUUID().toString()
        val strayFolder = File(File(paths.node, "claude-chats"), stray).apply { mkdirs() }
        File(strayFolder, "CLAUDE.md").writeText("left over")
        val longAgo = FileTime.fromMillis(System.currentTimeMillis() - 3_600_000)
        Files.setLastModifiedTime(strayFolder.toPath(), longAgo)
        Files.setLastModifiedTime(liveFolder.toPath(), longAgo)

        val second = start()
        assertFalse(strayFolder.exists())
        assertTrue(liveFolder.isDirectory)
        assertEquals(listOf(stray), forgotten.toList())
        readyState(second)
        await(second.node.state, "the live chat after a restart") { state -> state.chats.any { it.id == live } }
    }

    @Test fun `a chat in the home folder or in Mike's Codex home is refused with the node's sentence`() {
        val node = start()
        readyState(node)
        assertEquals(
            IntentResult.Refused("h1", RefusalCode.INVALID, HOLDS_ENGINE_SETTINGS),
            perform(node, CreateChat("h1", engine = Engine.CLAUDE, folder = home.path)),
        )
        val codexHome = paths.codexHome.apply { mkdirs() }
        assertEquals(
            IntentResult.Refused("h2", RefusalCode.INVALID, IN_ENGINE_SETTINGS),
            perform(node, CreateChat("h2", engine = Engine.CODEX, folder = codexHome.path)),
        )
        // A folder inside the home that holds no settings is a fine project folder.
        val project = File(home, "project שלום").apply { mkdirs() }
        assertTrue(perform(node, CreateChat("h3", engine = Engine.CODEX, folder = project.path)) is IntentResult.Accepted)
    }

    @Test fun `the product's stop waits long enough for close, and close fits in the stop's cap`() {
        // The node's four bounded waits, then the hosts, then the store.
        assertEquals(4_300L, DesktopNode.CLOSE_BOUND_MILLIS)
        assertTrue(
            DesktopNode.NODE_CLOSE_WAITS * DesktopNode.CLOSE_WAIT_MILLIS + DesktopNode.STOP_WAIT_MILLIS <
                DesktopNode.CLOSE_BOUND_MILLIS,
        )
        assertTrue(DesktopNode.CLOSE_BOUND_MILLIS <= 5_000L - 500L)
    }

    @Test(timeout = 10_000) fun `close is bounded when a host does not stop`() {
        val stuck = object : RuntimeHost {
            override val status = MutableStateFlow(ready("Codex 1"))
            override val homeDirectory: File = paths.codexScratch
            override suspend fun prepare() = Unit
            override suspend fun startAppServer(): Process = throw IllegalStateException("no process in tests")
            // Does not answer a cancellation: only the bound gets close past it.
            override suspend fun stop() {
                release.await(30, TimeUnit.SECONDS)
            }
        }
        val node = start(hosts(codexChat = stuck))
        node.stopWaitMillis = 200
        readyState(node)
        node.close()
        // The store was freed even so.
        val second = start()
        readyState(second)
    }
}
