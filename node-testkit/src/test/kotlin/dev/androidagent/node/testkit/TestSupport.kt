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

package dev.androidagent.node.testkit

import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals

internal suspend fun ScriptedNode.c(chatId: String): ChatState = chat(chatId).first()

internal fun IntentResult.code(): RefusalCode? = (this as? IntentResult.Refused)?.code

/**
 * Check [violations] after every change of this node from now on. The returned list collects
 * what was wrong, each with the state count it was found at; a test asserts it stays empty.
 */
internal fun ScriptedNode.watchViolations(): List<String> {
    val found = mutableListOf<String>()
    var changes = 0
    onChange = {
        changes++
        violations().forEach { found += "after change $changes: $it" }
    }
    return found
}

internal fun ScriptedNode.assertConsistent() {
    assertEquals(emptyList<String>(), violations())
}

/** Give [chatId] a live run with no script, `WORKING` as a node shows it, after [change]. Creates the chat when absent. */
internal fun ScriptedNode.setLive(chatId: String, change: (ChatState) -> ChatState = { it }) {
    setChat(chatId) { chat ->
        val changed = change(chat)
        val running = changed.copy(
            run = RunView(stage = RunStage.THINKING, runId = nextId("run"), status = "Thinking", startedAt = clock()),
            composer = changed.composer.running().copy(canChangeFolder = false),
        )
        withStatus(running, ChatStatus.WORKING)
    }
}
