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

import dev.androidagent.core.EngineKind
import dev.androidagent.node.ChatState
import dev.androidagent.node.Delivery
import dev.androidagent.node.MessageRole
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.NodeHarness
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.test.TestScope
import org.junit.AssumptionViolatedException
import org.junit.rules.TemporaryFolder
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import java.io.File

/**
 * The harness of task 11's conformance tests: [LocalNodeHarness] on a folder whose name has a
 * space and Hebrew letters, with the terms accepted in the node's settings file before it starts
 * (the suites never send `AcceptConsent`).
 */
internal fun consentedHarness(scope: TestScope, temp: TemporaryFolder): NodeHarness {
    val root = temp.newFolder("צומת של מייק")
    val data = File(root, "צומת data").apply { mkdirs() }
    File(data, "settings.json").writeText("""{"consentVersion":1,"consentAt":0}""", Charsets.UTF_8)
    return LocalNodeHarness(scope, root)
}

/**
 * Reports a suite test that fails only on an intent another task has not built yet (the node
 * answers it "Not built yet.") as skipped, not passed: task 16 lists them.
 */
internal fun waitsForOtherTasks(): TestRule = TestRule { base, _ ->
    object : Statement() {
        override fun evaluate() {
            try {
                base.evaluate()
            } catch (e: AssertionError) {
                if (e.message?.contains(NOT_BUILT) == true) throw AssumptionViolatedException("Needs an intent of another task: ${e.message}")
                throw e
            }
        }
    }
}

/** What the tests of task 11 share, on top of task 10's: start a run, queue a turn, read a chat's replies. */
abstract class RunNodeTest : SubmitNodeTest() {
    /** A turn that thinks for a minute of virtual time, then replies "Finished". */
    protected fun slow(): ScriptedRun = ScriptedRun.build { thinking(60_000); reply("Finished") }

    /**
     * A chat on [kind], made without moving time on, so the other chats' runs stay where they
     * are (task 10's `chatOn` goes quiet). The node's start-up has run first: it removes the
     * blank chats it finds.
     */
    internal suspend fun LocalNodeHarness.newChat(kind: EngineKind, chatId: String): String {
        advance(0)
        node.settled()
        // Through the platform's store, which waits on this thread: a wait on the store's own threads would let virtual time run on.
        platform.sessions.createSession(kind, chatId)
        advance(0)
        node.settled()
        return chatId
    }

    /** A chat on [kind] whose turn [text] plays [run]; it has started when this returns, and no other run moved on. */
    internal suspend fun LocalNodeHarness.running(kind: EngineKind, chatId: String, run: ScriptedRun = slow(), text: String = "Go"): String {
        newChat(kind, chatId)
        script(chatId, run)
        accepted(Submit(id(), chatId, text, Delivery.SEND))
        advance(1_000)
        return chatId
    }

    internal suspend fun LocalNodeHarness.queue(chatId: String, text: String): QueuedItem {
        accepted(Submit(id(), chatId, text, Delivery.QUEUE))
        return chat(chatId).queued.last { it.text == text }
    }

    protected fun ChatState.replied(text: String): Boolean = messages.any { it.role == MessageRole.ASSISTANT && it.text == text }
}
