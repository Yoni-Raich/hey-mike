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

package dev.androidagent.desktop.rules

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onNodeWithTag
import dev.androidagent.desktop.chips.ChipsTags
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.list.ListTags
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.status.StatusTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.bringIntoView
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.Engine
import dev.androidagent.node.NodePhase
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.SignIn
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Review Focus 2: a value this build does not know draws as something neutral and offers nothing.
 *
 * - Every chat of `SampleNodes.edgeCases()` opens in a pane in both languages without an exception.
 * - A table of the contract enums the whole app reads, one row each: the enum, where it is set,
 *   the tag of its neutral drawing. After a row's value is set, the neutral drawing is on the
 *   screen and nothing in the pane offers more than the chat's composer state allows (Stop only
 *   when the composer can stop; the delivery switch only for the deliveries it offers).
 *   The enums of the dock cards (approval kind and choice, limit stage, queue hold reason) are
 *   covered in `DockUnknownTest`, on the same fake node.
 * - A role string and a state string this build does not know are drawn as plain text.
 */
class UnknownValuesTest {
    private fun AppTest.open(chatId: String) {
        ui.openChat(chatId)
        advance(0)
        advance(500)
    }

    private fun walkEdgeChats(language: Language) = appTest(edgeNode, language = language) {
        val ids = node.state.value.chats.map { it.id }
        assertTrue("the edge node has chats", ids.size > 10)
        for (id in ids) {
            open(id)
            assertEquals("$id opens in the first pane", id, ui.panes.firstOrNull()?.chatId)
            assertTrue("$id: the pane is drawn", exists(PaneTags.header(0)))
        }
    }

    @Test
    fun `every chat of the edge cases opens in a pane without an exception, in English`() = walkEdgeChats(Language.ENGLISH)

    @Test
    fun `every chat of the edge cases opens in a pane without an exception, in Hebrew`() = walkEdgeChats(Language.HEBREW)

    private class Row(
        val enum: String,
        val where: String,
        val chatId: String,
        /** The tag of the neutral drawing, from the pane's first index. */
        val neutral: String,
        val set: AppTest.() -> Unit,
        val text: ((MikeStrings) -> String)? = null,
    )

    private fun AppTest.chatOf(chatId: String, change: (dev.androidagent.node.ChatState) -> dev.androidagent.node.ChatState) = node.setChat(chatId, change)

    private val rows: List<Row> = listOf(
        Row("ChatStatus.UNKNOWN", "summary.status", SampleIds.IDLE, ListTags.chatRow(SampleIds.IDLE), {
            chatOf(SampleIds.IDLE) { it.copy(summary = it.summary!!.copy(status = ChatStatus.UNKNOWN)) }
        }),
        Row("RunStage.UNKNOWN", "run.stage", SampleIds.IDLE, PaneTags.pill(0), {
            chatOf(SampleIds.IDLE) { it.copy(run = it.run.copy(stage = RunStage.UNKNOWN)) }
        }),
        Row("RunResult.UNKNOWN", "run.result", SampleIds.DONE, MessagesTags.list(0), {
            chatOf(SampleIds.DONE) { it.copy(run = it.run.copy(result = RunResult.UNKNOWN)) }
        }),
        Row("Engine.UNKNOWN", "summary.engine and selection.engine", SampleIds.IDLE, PaneTags.place(0), {
            chatOf(SampleIds.IDLE) { it.copy(summary = it.summary!!.copy(engine = Engine.UNKNOWN), selection = it.selection.copy(engine = Engine.UNKNOWN)) }
        }),
        Row("PermissionLevel.UNKNOWN", "permission", SampleIds.IDLE, ChipsTags.permissionChip(0), {
            chatOf(SampleIds.IDLE) { it.copy(permission = PermissionLevel.UNKNOWN) }
        }, text = { it.chips.permissionUnknown }),
        Row("ComposerBlock.UNKNOWN", "composer.blocked", SampleIds.IDLE, ComposerTags.blocked(0), {
            chatOf(SampleIds.IDLE) { it.copy(composer = it.composer.copy(canSubmit = false, blocked = ComposerBlock.UNKNOWN)) }
        }, text = { it.composer.cannotSendNow }),
        Row("Delivery.UNKNOWN", "composer.delivery and choices", SampleIds.WORKING, ComposerTags.field(0), {
            chatOf(SampleIds.WORKING) { it.copy(composer = it.composer.copy(delivery = Delivery.UNKNOWN, choices = setOf(Delivery.UNKNOWN, Delivery.QUEUE))) }
        }),
        Row("DeliveryForce.UNKNOWN", "composer.forced", SampleIds.WORKING, ComposerTags.field(0), {
            chatOf(SampleIds.WORKING) { it.copy(composer = it.composer.copy(forced = DeliveryForce.UNKNOWN)) }
        }),
        Row("RuntimeStage.UNKNOWN", "node engines runtime stage", SampleIds.IDLE, StatusTags.engineNotice(SampleIds.IDLE), {
            node.setState { s -> s.copy(engines = s.engines.map { e -> if (e.kind == Engine.CODEX) e.copy(runtime = e.runtime.copy(stage = RuntimeStage.UNKNOWN)) else e }) }
        }),
        Row("SignIn.Unknown", "node engines signIn", SampleIds.IDLE, StatusTags.engineNotice(SampleIds.IDLE), {
            node.setState { s -> s.copy(engines = s.engines.map { e -> if (e.kind == Engine.CODEX) e.copy(signIn = SignIn.Unknown) else e }) }
        }),
    )

    @Test
    fun `a state holding UNKNOWN draws a neutral thing and offers no action beyond what the composer allows`() {
        val en = MikeStrings.of(Language.ENGLISH)
        for (row in rows) {
            appTest(busyNode) {
                row.set(this)
                advance(0)
                open(row.chatId)
                val at = "${row.enum} (${row.where})"
                assertTrue("$at: the neutral drawing ${row.neutral} is on the screen", exists(row.neutral))
                row.text?.let { want ->
                    val shown = compose.onNodeWithTag(row.neutral, useUnmergedTree = true).fetchSemanticsNode().texts()
                    assertTrue("$at: says '${want(en)}', shows $shown", shown.any { it.contains(want(en)) })
                }
                // Nothing offers more than the composer state allows.
                val chat = client.chat(row.chatId).value!!
                // A Stop button may be drawn (the run counts as live when its stage is unknown), but it works only when the composer can stop.
                for (stop in listOf(PaneTags.stop(0), ComposerTags.stop(0))) {
                    if (exists(stop) && enabled(stop)) assertTrue("$at: $stop is enabled, the composer cannot stop", chat.composer.canStop)
                }
                if (exists(ComposerTags.steer(0))) assertTrue("$at: Steer is offered", Delivery.STEER in chat.composer.choices)
                if (exists(ComposerTags.queue(0))) assertTrue("$at: Queue is offered", Delivery.QUEUE in chat.composer.choices)
                // An engine notice that does not know the state offers neither sign-in nor a download.
                if (exists(StatusTags.engineNotice(row.chatId))) {
                    assertFalse("$at: no sign-in offered", exists(StatusTags.noticeSignIn(row.chatId)))
                    assertFalse("$at: no download offered", exists(StatusTags.noticeDownload(row.chatId)))
                }
            }
        }
    }

    @Test
    fun `a node phase it does not know draws its own screen with no chat`() = appTest(busyNode) {
        node.setState { it.copy(phase = NodePhase.UNKNOWN) }
        advance(0)
        assertTrue("the phase screen", exists(StatusTags.nodePhaseScreen))
        assertFalse("no pane is drawn", exists(PaneTags.header(0)))
    }

    private fun AppTest.enabled(tag: String): Boolean =
        SemanticsProperties.Disabled !in compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config

    private fun SemanticsNode.texts(): List<String> {
        val own = config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        return listOfNotNull(own) + children.flatMap { it.texts() }
    }

    @Test
    fun `an unknown role and an unknown state draw as plain text`() = appTest(busyNode) {
        val id = SampleIds.WORKING
        val words = "**not bold** and [not a link](https://example.com) # not a heading"
        node.setChat(id) {
            it.copy(
                messages = it.messages + listOf(
                    ChatMessageView("odd-role", "telepath", words, SampleNodes.NOW),
                    ChatMessageView("odd-state", "assistant", words, SampleNodes.NOW, state = "floating"),
                ),
            )
        }
        ui.openChat(id)
        advance(0)
        advance(500)
        for (message in listOf("odd-role", "odd-state")) {
            val tag = MessagesTags.row(message)
            // The row is far down the list: bring it in.
            bringIntoView(compose.onNodeWithTag(tag, useUnmergedTree = true))
            val node = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
            assertNotNull(node)
            // "Plain" is the design's: the words with no Markdown drawn (plainText takes the marks out); nothing formatted.
            assertTrue("$message: the words are there: ${node.texts()}", node.texts().any { it.contains("not bold") && it.contains("not a link") && it.contains("not a heading") })
            assertTrue("$message: no mark of Markdown is left: ${node.texts()}", node.texts().none { it.contains("**") || it.contains("](") })
            val marked = generateSequence(listOf(node)) { level -> level.flatMap { it.children }.takeIf { it.isNotEmpty() } }
                .flatten().mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }.filter { it.startsWith("markdown:") }.toList()
            assertEquals("$message: no markdown block in it", emptyList<String>(), marked)
        }
    }
}
