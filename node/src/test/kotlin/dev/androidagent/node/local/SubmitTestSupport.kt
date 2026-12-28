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


package dev.androidagent.node.local

import dev.androidagent.core.AgentEngine
import dev.androidagent.core.ChatContext
import dev.androidagent.core.EngineKind
import dev.androidagent.core.ToolDefinition
import dev.androidagent.node.ChatState
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.conformance.FakeAgentEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import org.junit.After
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

/**
 * What the tests of task 10 share: a harness on a temporary folder whose name has a space and
 * Hebrew letters, made with the terms accepted (as `AcceptConsent`, task 14, would leave them),
 * and chats made through the store (as `CreateChat`, task 9, would make them).
 */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class SubmitNodeTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: LocalNodeHarness? = null

    /** The root of the harness: the node's store and data folders are made in it. */
    protected val root: File get() = File(temp.root, "בדיקה של מייק").apply { mkdirs() }

    @After
    fun closeHarness() {
        opened?.close()
    }

    internal fun TestScope.harness(
        consent: Boolean = true,
        wrap: (FakeAgentEngine) -> AgentEngine = { it },
        notifier: NodeNotifier = NodeNotifier.None,
        vault: Boolean = false,
    ): LocalNodeHarness {
        check(opened == null) { "A test opens one harness" }
        if (consent) acceptTerms(root)
        return LocalNodeHarness(this, root, wrap = wrap, notifier = notifier, vault = vault, consent = consent).also { opened = it }
    }

    /** The node's settings file says the user accepted the terms. */
    private fun acceptTerms(root: File) {
        val data = File(root, "צומת data").apply { mkdirs() }
        File(data, "settings.json").writeText("""{"consentVersion":1,"consentAt":0}""", Charsets.UTF_8)
    }

    internal suspend fun LocalNodeHarness.chatOn(kind: EngineKind, id: String): String {
        quiet()
        store.createSession(kind, id)
        quiet()
        return id
    }

    internal suspend fun LocalNodeHarness.chat(chatId: String): ChatState = node.chat(chatId).first()

    internal suspend fun LocalNodeHarness.accepted(intent: Intent, origin: Origin = Origin.Local): IntentResult.Accepted =
        when (val result = node.perform(intent, origin)) {
            is IntentResult.Accepted -> result
            else -> throw AssertionError("$intent was not accepted: $result")
        }

    internal suspend fun LocalNodeHarness.refused(intent: Intent, origin: Origin = Origin.Local): IntentResult.Refused =
        when (val result = node.perform(intent, origin)) {
            is IntentResult.Refused -> result
            else -> throw AssertionError("$intent was not refused: $result")
        }

    internal suspend fun LocalNodeHarness.refusal(intent: Intent, origin: Origin = Origin.Local): RefusalCode = refused(intent, origin).code

    protected fun ChatState.userTexts(): List<String> = messages.filter { it.role == MessageRole.USER }.map { it.text }

    protected fun ChatState.user(text: String) = messages.lastOrNull { it.role == MessageRole.USER && it.text == text }

    /** Every file under [folder], its own and in its folders; empty when it does not exist. */
    protected fun filesUnder(folder: File): List<File> = folder.walkTopDown().filter { it.isFile }.toList()

    protected fun id(): String = UUID.randomUUID().toString()
}

/**
 * A [FakeAgentEngine] whose chats wait in STARTING while [gate] is not complete (opening a thread
 * waits for it), and whose stops stay STOPPING while [interruptGate] is not complete (an
 * interrupt does not answer). Everything else is the fake's.
 */
internal class GatedEngine(
    private val inner: FakeAgentEngine,
    private val interruptGate: () -> CompletableDeferred<Unit>? = { null },
    private val gate: () -> CompletableDeferred<Unit>?,
) : AgentEngine by inner {
    override suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
        gate()?.await()
        return inner.openSession(chat, workspace, threadId, model, tools)
    }

    override suspend fun interrupt(threadId: String, turnId: String) {
        interruptGate()?.await()
        inner.interrupt(threadId, turnId)
    }
}
