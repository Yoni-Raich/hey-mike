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

package dev.androidagent.desktop.wiring

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.sp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.setShell
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.markdown.MarkdownTags
import dev.androidagent.desktop.markdown.RecordingClipboard
import dev.androidagent.desktop.markdown.boundsOf
import dev.androidagent.desktop.markdown.layoutOf
import dev.androidagent.desktop.messages.MessageList
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.testEnvironment
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The text of the messages list (task W): one selection runs across messages and copies clean
 * text in reading order (A2), and the message text size of the settings reaches the user bubble
 * and the Markdown renderer (A11).
 */
class MessageTextTest {
    private val chat = SampleIds.IDLE
    private val invisible = Regex("[\\u200E\\u200F\\u061C\\u202A-\\u202E\\u2066-\\u2069\\u2060\\u00A0]")

    private fun msg(n: Int, role: String, text: String) = ChatMessageView("$chat-m$n", role, text, SampleNodes.NOW - (10 - n) * 60_000L)

    /** The messages list of a chat holding [messages], alone, with [clipboard] and the message text size [size]. */
    private fun UiTest.showMessages(messages: List<ChatMessageView>, language: Language = Language.ENGLISH, clipboard: RecordingClipboard = RecordingClipboard(), size: Int = 15) {
        val node = SampleNodes.busy()
        node.setChat(chat) { it.copy(messages = messages) }
        val env = testEnvironment(clock = { SampleNodes.NOW })
        val ui = AppState(UiPrefs(language = language, messageTextSize = size))
        ui.openChat(chat)
        setShell(language) {
            val scope = rememberCoroutineScope()
            val client = remember { NodeClient(node, scope, env) }
            val state by remember { client.chat(chat) }.collectAsState()
            val ready = state ?: return@setShell
            CompositionLocalProvider(LocalClipboard provides clipboard) {
                MessageList(ready, ui.panes[0], 0, client, ui, env, Modifier.fillMaxSize())
            }
        }
        advance(0)
    }

    @Test
    fun `a selection across two messages copies their text in reading order with no marks`() {
        val clipboard = RecordingClipboard()
        uiTest(900, 600) {
            showMessages(
                listOf(
                    msg(1, MessageRole.USER, "איפה נשמרת ההגדרה של Codex?"),
                    msg(2, MessageRole.ASSISTANT, "It is in `~/.codex/config.toml`, line 3."),
                ),
                clipboard = clipboard,
            )
            val bubble = compose.boundsOf(MessagesTags.bubble("$chat-m1"))
            val reply = compose.boundsOf(MarkdownTags.block("0"))
            // From the start of the question to the end of the reply's line. The question is Hebrew (with an RLM in front,
            // the phone's rule), so it starts at its right end.
            compose.onRoot().performMouseInput {
                moveTo(Offset(bubble.right - 18f, bubble.center.y)); press()
                moveTo(Offset(reply.center.x, reply.top + 4f))
                moveTo(Offset(reply.right - 2f, reply.bottom - 4f)); release()
            }
            advance(0)
            compose.onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
            advance(0)
        }
        val copied = clipboard.texts.lastOrNull()
        assertTrue("nothing was copied", copied != null)
        assertFalse("invisible marks in ${copied!!.map { "%04x".format(it.code) }}", invisible.containsMatchIn(copied))
        val question = copied.indexOf("איפה נשמרת ההגדרה של Codex?")
        val answer = copied.indexOf("~/.codex/config.toml, line 3.")
        assertTrue("the question is in the copy: $copied", question >= 0)
        assertTrue("the reply is in the copy: $copied", answer >= 0)
        assertTrue("the question comes first: $copied", question < answer)
    }

    @Test
    fun `the message text size reaches the bubble and the reply`() {
        for (size in listOf(14, 17)) uiTest(900, 600) {
            showMessages(
                listOf(msg(1, MessageRole.USER, "A question"), msg(2, MessageRole.ASSISTANT, "An answer with `code`.")),
                size = size,
            )
            assertEquals(size.sp, compose.layoutOf(MessagesTags.bubble("$chat-m1")).layoutInput.style.fontSize)
            assertEquals(size.sp, compose.layoutOf(MarkdownTags.block("0")).layoutInput.style.fontSize)
        }
    }
}
