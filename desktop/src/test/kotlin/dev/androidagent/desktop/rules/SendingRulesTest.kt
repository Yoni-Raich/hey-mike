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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.MikeApp
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.chips.ChipsTags
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.composer.REFUSAL_MILLIS
import dev.androidagent.desktop.composer.field
import dev.androidagent.desktop.composer.focusField
import dev.androidagent.desktop.composer.press
import dev.androidagent.desktop.composer.text
import dev.androidagent.desktop.composer.type
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.list.listView
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.FakePlatform
import dev.androidagent.desktop.testing.FakeSystemLook
import dev.androidagent.desktop.testing.MemoryPrefsStore
import dev.androidagent.desktop.testing.RecordingNotifier
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.testing.testEnvironment
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.node.AcknowledgeRequest
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.Draft
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.Submit
import dev.androidagent.node.UiRequest
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import dev.androidagent.node.testkit.violations
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sending and drafts across the whole app (facts section 2.1, rules 1 to 12), on the fake node. */
class SendingRulesTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }

    @Test
    fun `Enter in the composer of an idle chat makes one Submit, the message appears from the state, and the row moves to Working`() = appTest {
        openChat(SampleIds.IDLE)
        assertNotEquals(sectionDump(SampleIds.IDLE), "working", sectionOf(SampleIds.IDLE))
        type("Plan the week")
        press(Key.Enter)
        assertEquals("the field is empty at the press", "", text())
        advance(0)
        val submits = sent().filterIsInstance<Submit>()
        assertEquals("one Submit", 1, submits.size)
        assertEquals("Plan the week", submits.single().text)
        assertEquals(SampleIds.IDLE, submits.single().chatId)
        assertEquals(Delivery.SEND, submits.single().delivery)
        // The message is drawn from the state the node sent back, and the row follows the state.
        assertTrue("the message is in the list", node.chatNow(SampleIds.IDLE).messages.any { it.role == MessageRole.USER && it.text == "Plan the week" })
        assertTrue("the message is drawn", drawnIn(MessagesTags.list(0), "Plan the week"))
        assertTrue("the node says in progress", node.chatNow(SampleIds.IDLE).summary?.inProgress == true)
        advance(500)
        assertEquals(sectionDump(SampleIds.IDLE) + " focused=${ui.list.focusedChatId} hovered=${ui.listView.hovered}", "working", sectionOf(SampleIds.IDLE))
        // The run ends on the node's clock; the row follows that too.
        advance(10_000)
        val after = node.chatNow(SampleIds.IDLE)
        assertNotEquals("row still working: stage=${after.run.stage} inProgress=${after.summary?.inProgress} status=${after.summary?.status} focused=${ui.list.focusedChatId} hovered=${ui.listView.hovered}", "working", sectionOf(SampleIds.IDLE))
        assertEquals(emptyList<String>(), node.violations())
    }

    @Test
    fun `the same with Ctrl+Enter when the preference is set`() = appTest(prefs = UiPrefs(sendWithCtrlEnter = true)) {
        openChat(SampleIds.IDLE)
        type("Plan the week")
        press(Key.Enter)
        advance(0)
        assertTrue("a plain Enter is a new line", sent().none { it is Submit })
        assertEquals("Plan the week\n", text())
        press(Key.Enter, ctrl = true)
        advance(0)
        val submits = sent().filterIsInstance<Submit>()
        assertEquals(1, submits.size)
        assertEquals("Plan the week\n", submits.single().text)
        assertEquals("", text())
        assertTrue(drawnIn(MessagesTags.list(0), "Plan the week"))
        advance(500)
        assertEquals(sectionDump(SampleIds.IDLE), "working", sectionOf(SampleIds.IDLE))
    }

    @Test
    fun `a state change between the key press and the node's answer does not change what was sent`() = appTest(busy) {
        val gate = CompletableDeferred<Unit>()
        node.onIntent { if (it is Submit) { gate.await(); null } else null }
        openChat(SampleIds.WORKING)
        // The chat steers while the press happens.
        assertEquals(Delivery.STEER, node.chatNow(SampleIds.WORKING).composer.delivery)
        type("as pressed")
        press(Key.Enter)
        advance(0)
        // The node's state changes before it answers: what Enter does is now Queue.
        node.setChat(SampleIds.WORKING) { it.copy(composer = it.composer.copy(delivery = Delivery.QUEUE)) }
        advance(0)
        gate.complete(Unit)
        advance(0)
        val submits = sent().filterIsInstance<Submit>()
        assertEquals(1, submits.size)
        assertEquals("as pressed", submits.single().text)
        assertEquals("what the state said at the press", Delivery.STEER, submits.single().delivery)
        assertEquals("", text())
    }

    @Test
    fun `a refusal restores the draft, shows the reason for 6 s, then hides it`() = appTest(busy) {
        node.onIntent { if (it is Submit) IntentResult.Refused(it.id, RefusalCode.BUSY, "The chat is busy.") else null }
        openChat(SampleIds.IDLE)
        type("Try this")
        press(Key.Enter)
        advance(0)
        advance(0)
        assertEquals("the text comes back", "Try this", text())
        node(ComposerTags.refusal(0)).assertTextContains("The chat is busy.", substring = true)
        assertTrue("the composer shows it, so no second message", ui.toasts.isEmpty())
        advance(REFUSAL_MILLIS - 100)
        assertTrue("still shown just before 6 s", exists(ComposerTags.refusal(0)))
        advance(200)
        assertTrue("hidden after 6 s", !exists(ComposerTags.refusal(0)))
        assertEquals("Try this", text())
    }

    @Test
    fun `a refusal after the user typed again leaves the new text alone`() = appTest(busy) {
        val gate = CompletableDeferred<Unit>()
        node.onIntent {
            if (it is Submit) {
                gate.await()
                IntentResult.Refused(it.id, RefusalCode.BUSY, "No.")
            } else {
                null
            }
        }
        openChat(SampleIds.IDLE)
        type("old text")
        press(Key.Enter)
        advance(0)
        type("new")
        gate.complete(Unit)
        advance(0)
        advance(0)
        assertEquals("new", text())
        // The reason is still shown: only the text stays as the user left it.
        assertTrue(exists(ComposerTags.refusal(0)))
    }

    @Test
    fun `typing makes one SaveDraft 150 ms after the last key, and closing and reopening the app state on the same node shows the draft`() =
        restartableAppTest(busy) {
            openChat(SampleIds.IDLE)
            type("half a thou")
            advance(100)
            type("ght")
            advance(149)
            assertTrue("nothing before 150 ms after the last key", sent().none { it is SaveDraft })
            advance(1)
            val saves = sent().filterIsInstance<SaveDraft>()
            assertEquals("one save", 1, saves.size)
            assertEquals("half a thought", saves.single().text)
            assertEquals(SampleIds.IDLE, saves.single().chatId)
            advance(2_000)
            assertEquals("and no more", 1, sent().count { it is SaveDraft })
            // The window closes and opens again on the same node: a new app state.
            restart()
            openChat(SampleIds.IDLE)
            assertEquals("the node's draft is in the field", "half a thought", text())
            assertEquals("showing it saves nothing again", 1, sent().count { it is SaveDraft })
        }

    @Test
    fun `typing then Enter inside 150 ms - Submit is the last intent, no SaveDraft follows`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        type("quick")
        advance(100)
        press(Key.Enter)
        advance(0)
        advance(5_000)
        assertTrue("the Submit was sent", sent().any { it is Submit })
        assertTrue("it is the last intent: ${sent()}", sent().last() is Submit)
        assertTrue(sent().none { it is SaveDraft })
    }

    @Test
    fun `the node seeds a draft - the field shows it and the request is acknowledged`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        node.setChat(SampleIds.IDLE) { it.copy(draft = Draft("Seeded by the node", it.draft.version + 1)) }
        node.request(UiRequest.SeedDraft("seed-1", SampleIds.IDLE, "Seeded by the node"))
        advance(0)
        advance(0)
        assertEquals("Seeded by the node", text())
        assertTrue("the request is taken", ui.seedDrafts.isEmpty())
        assertEquals("seed-1", lastSent<AcknowledgeRequest>().requestId)
        assertTrue("the node's request is closed", node.pendingRequests.none { it.id == "seed-1" })
        // Seeding is not typing: nothing is saved.
        advance(1_000)
        assertTrue(sent().none { it is SaveDraft })
    }

    @Test
    fun `while a question waits, typed text and Enter send Submit and the card goes when the state says so`() = appTest(busy) {
        openChat(SampleIds.QUESTION)
        assertTrue("the card is there", exists(DockTags.questionCard))
        type("The second one")
        press(Key.Enter)
        advance(0)
        assertEquals("The second one", lastSent<Submit>().text)
        assertTrue("typed text answers with Submit, not AnswerQuestion", sent().none { it is AnswerQuestion })
        assertTrue("the card goes with the state", !exists(DockTags.questionCard))
        assertEquals(emptyList<String>(), node.violations())
    }

    @Test
    fun `ten intents fired in one frame arrive in order`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        focusField()
        repeat(10) { i ->
            field().performTextInput("m$i")
            press(Key.Enter)
        }
        advance(0)
        advance(0)
        val submits = sent().filterIsInstance<Submit>()
        assertEquals((0 until 10).map { "m$it" }, submits.map { it.text })
        assertEquals("every id is fresh", 10, submits.map { it.id }.toSet().size)
        assertEquals("the node got them in the order they were sent", submits.map { it.id }, node.performed.filterIsInstance<Submit>().map { it.id })
    }

    @Test
    fun `no control is enabled that the composer state forbids, for every sample chat`() = appTest(edgeNode) {
        val wrong = mutableListOf<String>()
        var drawn = 0
        val ids = node.state.value.chats.map { it.id }
        for (id in ids) {
            openChat(id)
            val chat = node.chatNow(id)
            if (!exists(ComposerTags.field(0))) continue
            drawn++
            val c = chat.composer
            fun check(ok: Boolean, what: String) { if (!ok) wrong += "$id: $what" }
            // Stop: drawn while the chat can stop or is stopping; on only when canStop.
            val stopping = c.forced == DeliveryForce.STOPPING
            check(exists(ComposerTags.stop(0)) == (c.canStop || stopping), "Stop drawn=${exists(ComposerTags.stop(0))} canStop=${c.canStop} forced=${c.forced}")
            if (exists(ComposerTags.stop(0))) check(isEnabled(ComposerTags.stop(0)) == c.canStop, "Stop enabled=${isEnabled(ComposerTags.stop(0))} canStop=${c.canStop}")
            // The switch: both choices, or a forced reason.
            val both = Delivery.STEER in c.choices && Delivery.QUEUE in c.choices
            check(exists(ComposerTags.switch(0)) == (both || c.forced != null), "switch drawn=${exists(ComposerTags.switch(0))} choices=${c.choices} forced=${c.forced}")
            if (exists(ComposerTags.steer(0)) && Delivery.STEER !in c.choices) check(!isEnabled(ComposerTags.steer(0)), "Steer is on without the choice")
            if (exists(ComposerTags.queue(0)) && Delivery.QUEUE !in c.choices) check(!isEnabled(ComposerTags.queue(0)), "Queue is on without the choice")
            // Plan and Skills follow their flags.
            if (exists(ChipsTags.planChip(0))) check(isEnabled(ChipsTags.planChip(0)) == c.canPlan, "Plan chip enabled=${isEnabled(ChipsTags.planChip(0))} canPlan=${c.canPlan}")
            if (exists(ChipsTags.skillsChip(0))) check(isEnabled(ChipsTags.skillsChip(0)) == c.canSubmit, "Skills chip enabled=${isEnabled(ChipsTags.skillsChip(0))} canSubmit=${c.canSubmit}")
            // Send: off with an empty field; with text, on exactly when canSubmit.
            check(exists(ComposerTags.send(0)), "no Send button")
            if (exists(ComposerTags.send(0))) {
                check(!isEnabled(ComposerTags.send(0)), "Send is on with an empty field")
                ui.panes[0].composer = TextFieldValue("something")
                advance(0)
                check(isEnabled(ComposerTags.send(0)) == c.canSubmit, "Send enabled=${isEnabled(ComposerTags.send(0))} canSubmit=${c.canSubmit}")
                ui.panes[0].composer = TextFieldValue("")
                advance(0)
            }
        }
        assertTrue("composers were checked: $drawn", drawn >= 30)
        assertEquals(emptyList<String>(), wrong)
    }

    private val edgeNode: (CoroutineScope) -> ScriptedNode = { SampleNodes.edgeCases() }

    private fun AppTest.isEnabled(tag: String): Boolean =
        !node(tag).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled)

}

/** An [AppTest] whose window can close and open again on the same node: [restart] makes a new app state and client. */
interface RestartableAppTest : AppTest {
    fun restart()
}

private fun restartableAppTest(node: (CoroutineScope) -> ScriptedNode, block: RestartableAppTest.() -> Unit) = uiTest {
    val platform = FakePlatform()
    val notifier = RecordingNotifier()
    val env = testEnvironment(
        clock = { SampleNodes.NOW }, platform = platform, notifier = notifier,
        look = FakeSystemLook(), prefs = MemoryPrefsStore(UiPrefs()),
    )
    val made = node(scope)
    val states = mutableListOf(AppState(env.prefs.load()))
    val clients = mutableListOf<NodeClient?>(null)
    var generation by mutableStateOf(0)
    val test = object : RestartableAppTest, UiTest by this {
        override val node = made
        override val client: NodeClient get() = clients[generation] ?: error("the client is made with the content")
        override val ui: AppState get() = states[generation]
        override val env: AppEnvironment = env
        override val platform = platform
        override val notifier = notifier
        override fun sent(): List<Intent> = made.performed
        override fun restart() {
            states += AppState(env.prefs.load())
            clients += null
            generation++
            advance(0)
        }
    }
    test.setContent {
        key(generation) {
            val uiScope = rememberCoroutineScope()
            val at = generation
            val client = remember { NodeClient(made, uiScope, env).also { clients[at] = it } }
            MikeApp(client, states[at], env)
        }
    }
    test.block()
}
