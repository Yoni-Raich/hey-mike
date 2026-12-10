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
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.ChatContext
import dev.androidagent.core.EngineKind
import dev.androidagent.core.ToolDefinition
import dev.androidagent.node.Delivery
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameChat
import dev.androidagent.node.SetPermission
import dev.androidagent.node.SkillView
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** I1 of the review: an engine that does not answer holds no intent behind it in the gate. */
@OptIn(ExperimentalCoroutinesApi::class)
class SlowEngineTest : SubmitNodeTest() {
    /** Codex, but its skill list and its opening of a thread never answer while [hangs] is true. */
    private class Hanging(private val fake: FakeAgentEngine) : AgentEngine by fake {
        @Volatile var hangs = false

        override suspend fun skillCatalog(workspace: File, forceReload: Boolean): List<AgentSkill> {
            if (hangs) awaitCancellation()
            return fake.skillCatalog(workspace, forceReload)
        }

        override suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
            if (hangs) awaitCancellation()
            return fake.openSession(chat, workspace, threadId, model, tools)
        }
    }

    @Test
    fun `a skill list that never comes refuses the message with a sentence, and the next intent runs`() = runTest {
        var codex: Hanging? = null
        val h = harness(wrap = { fake -> if (fake.kind == EngineKind.CODEX) Hanging(fake).also { codex = it } else fake })
        val chatId = h.chatOn(EngineKind.CODEX, "skills")
        h.node.core.engineIntents.skills.value = mapOf(chatId to listOf(SkillView("deploy", "Deploy", "Deploy the app")))
        codex!!.hangs = true
        val refused = h.refused(Submit(id(), chatId, "Deploy", Delivery.SEND, skill = "deploy"))
        assertEquals(RefusalCode.NOT_READY, refused.code)
        assertEquals(SubmitIntents.SKILLS_TOO_SLOW, refused.message)
        assertTrue(h.node.perform(RenameChat(id(), chatId, "Next")) is IntentResult.Accepted)
    }

    @Test
    fun `a level change whose reopen never ends is answered at once, and the next intent runs`() = runTest {
        var codex: Hanging? = null
        val h = harness(wrap = { fake -> if (fake.kind == EngineKind.CODEX) Hanging(fake).also { codex = it } else fake })
        val chatId = h.chatOn(EngineKind.CODEX, "level")
        h.script(chatId, ScriptedRun.build { reply("Hi") })
        h.accepted(Submit(id(), chatId, "Hello", Delivery.SEND))
        h.quiet()
        codex!!.hangs = true
        assertEquals(IntentResult.Accepted("p"), h.node.perform(SetPermission("p", chatId, PermissionLevel.FULL)))
        assertEquals(PermissionLevel.FULL, h.chat(chatId).permission)
        assertTrue(h.node.perform(RenameChat(id(), chatId, "Next")) is IntentResult.Accepted)
        h.quiet()
    }
}
