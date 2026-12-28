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

package dev.androidagent.desktop.product

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.text.style.ResolvedTextDirection
import dev.androidagent.desktop.app.DeleteChatDialog
import dev.androidagent.desktop.app.Refusal
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.chips.ChipsTags
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.firstrun.FirstRunTags
import dev.androidagent.desktop.list.ListTags
import dev.androidagent.desktop.markdown.layoutOf
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.overlays.OverlaysTags
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.settings.SettingsTags
import dev.androidagent.desktop.side.SideTags
import dev.androidagent.desktop.testing.bringIntoView
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.EditQueued
import dev.androidagent.node.Engine
import dev.androidagent.node.ForceStop
import dev.androidagent.node.MessageRole
import dev.androidagent.node.PickModel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.RunMemoryReviewNow
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SignIn
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.tool
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plan 2E, task E10: the whole app on the real node ([realNodeTest]), with scripted engines.
 * Each test ends with no `nodeViolations` and with `refused()` holding only what it expects.
 */
class RealNodeAppTest {
    // ---- Helpers ----

    private fun RealNodeTest.exists(tag: String): Boolean =
        compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** The text of the node tagged [tag] and of everything in it, joined. */
    private fun RealNodeTest.text(tag: String): String =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().let { node ->
            val all = mutableListOf<String>()
            fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
                n.config.getOrNull(SemanticsProperties.Text)?.forEach { all += it.text }
                n.config.getOrNull(SemanticsProperties.EditableText)?.let { all += it.text }
                n.children.forEach(::walk)
            }
            walk(node)
            all.joinToString(" ")
        }

    /** Every text on the screen that holds an isolate mark (U+2066..U+2069), which no clickable, selectable or copied text may. */
    private fun RealNodeTest.isolatesOnScreen(): List<String> =
        compose.onAllNodes(SemanticsMatcher("any node") { true }, useUnmergedTree = true).fetchSemanticsNodes().flatMap { n ->
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + listOfNotNull(n.config.getOrNull(SemanticsProperties.EditableText)?.text)
        }.filter { text -> ISOLATES.any { it in text } }

    private fun RealNodeTest.click(tag: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).performClick()
        settle()
    }

    private fun RealNodeTest.key(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
        compose.onRoot().performKeyInput {
            when {
                ctrl && shift -> withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(key) } }
                ctrl -> withKeyDown(Key.CtrlLeft) { pressKey(key) }
                shift -> withKeyDown(Key.ShiftLeft) { pressKey(key) }
                else -> pressKey(key)
            }
        }
        settle()
    }

    /** A new general chat on the default engine, made as Ctrl+Shift+N makes it, and open in pane 0. */
    private fun RealNodeTest.newGeneralChat(): String {
        key(Key.N, ctrl = true, shift = true)
        val id = ui.focused?.chatId ?: throw AssertionError("no chat opened; sent ${sent()}, refused ${refused()}")
        assertEquals(id, node.state.value.chats.single { it.id == id }.id)
        return id
    }

    /** Type [text] in pane [pane]'s composer and press Enter. */
    private fun RealNodeTest.send(text: String, pane: Int = 0) {
        val field = compose.onNodeWithTag(ComposerTags.field(pane))
        field.performClick()
        settle()
        field.performTextInput(text)
        settle()
        field.performKeyInput { pressKey(Key.Enter) }
        settle()
    }

    private fun RealNodeTest.summary(chatId: String) = node.state.value.chats.single { it.id == chatId }

    private fun RealNodeTest.endsClean(vararg expected: Pair<Class<*>, String>) {
        assertEquals("node violations", emptyList<String>(), violations())
        val seen = refused().map { it.intent.javaClass to it.result.message }
        assertEquals("refusals", expected.toList(), seen)
    }

    // ---- The tests ----

    @Test
    fun `first run on a fresh node consent, a fake Codex sign-in, the first place, then the main screen`() = realNodeTest(signedIn = false) {
        assertTrue("first run from its first step", ui.screen is Screen.FirstRun)
        click(FirstRunTags.getStarted)
        for (i in 0..2) click(FirstRunTags.tick(i))
        click(FirstRunTags.agree)
        assertTrue("the terms are accepted", node.state.value.consent.accepted)
        assertEquals(1, sent().count { it is AcceptConsent })
        assertTrue(exists(FirstRunTags.engines))
        click(FirstRunTags.signIn(Engine.CODEX))
        assertEquals(1, sent().count { it is StartSignIn })
        assertEquals(1, codex.logins)
        val codexState = node.state.value.engines.single { it.kind == Engine.CODEX }
        assertTrue("Codex is signed in: ${codexState.signIn}", codexState.signIn is SignIn.SignedIn)
        assertTrue(exists(FirstRunTags.signedIn(Engine.CODEX)))
        click(FirstRunTags.continueButton)
        assertTrue(exists(FirstRunTags.place))
        platform.folder = projects.path
        click(FirstRunTags.chooseFolder)
        click(FirstRunTags.start)
        assertEquals(Screen.Main, ui.screen)
        val made = sent().filterIsInstance<CreateChat>().single()
        assertEquals(projects.path, made.folder)
        val chat = node.state.value.chats.single()
        assertEquals(projects.canonicalPath, java.io.File(chat.folder!!.path).canonicalPath)
        assertEquals("the new chat is open", chat.id, ui.focused?.chatId)
        assertTrue(exists(ComposerTags.field(0)))
        endsClean()
    }

    @Test
    fun `a message in a general chat gets the fake reply, the row reads Done, then idle after it is seen`() = realNodeTest {
        val other = newGeneralChat()
        val chat = newGeneralChat()
        codex.script(null, ScriptedRun.build {
            thinking(1_000)
            reply("Hello from the fake engine")
        })
        send("Say hello")
        assertEquals("Say hello", sent().filterIsInstance<Submit>().single().text)
        assertTrue("the run goes: ${summary(chat).status}", summary(chat).status in setOf(ChatStatus.STARTING, ChatStatus.WORKING))
        // The user looks at another chat while it runs.
        ui.openChat(other)
        settle()
        pass(1_000)
        val messages = chatStates().single { it.chatId == chat }.messages
        assertEquals(listOf(MessageRole.USER, MessageRole.ASSISTANT), messages.map { it.role })
        assertEquals("Hello from the fake engine", messages.last().text)
        assertEquals(ChatStatus.DONE, summary(chat).status)
        assertTrue(summary(chat).unread)
        assertTrue("the row reads Done: ${text(ListTags.line(chat))}", text(ListTags.line(chat)).contains("Done"))
        // Seen: the user opens the chat.
        ui.openChat(chat)
        settle()
        assertTrue("seen once it is open", !summary(chat).unread)
        assertTrue("the row reads as idle: ${text(ListTags.line(chat))}", !text(ListTags.line(chat)).contains("Done"))
        endsClean()
    }

    @Test
    fun `a run's steps stay in the chat, under them the run line until it ends`() = realNodeTest {
        val chat = newGeneralChat()
        codex.script(null, ScriptedRun.build {
            step("Read notes.txt", 1_000)
            step("Read plan.txt", 1_000)
            reply("Read both")
        })
        send("Read the notes")
        assertTrue("the run line: ${text(MessagesTags.running)}", text(MessagesTags.running).contains("Read notes.txt"))
        pass(5_000)
        val messages = chatStates().single { it.chatId == chat }.messages
        assertEquals(listOf(MessageRole.USER, MessageRole.REMOTE_ACTIVITY, MessageRole.REMOTE_ACTIVITY, MessageRole.ASSISTANT), messages.map { it.role })
        assertTrue("the run line is gone", !exists(MessagesTags.running))
        assertTrue("the finished group is closed", !exists(MessagesTags.step(messages[1].id)))
        click(MessagesTags.groupHeader(messages[1].id))
        assertTrue(text(MessagesTags.step(messages[2].id)).contains("Read plan.txt"))
        endsClean()
    }

    @Test
    fun `an approval shows its card Allow reaches the engine and the reply follows`() = realNodeTest {
        val chat = newGeneralChat()
        codex.script(null, ScriptedRun.build {
            approval("Run the tests", "gradle test")
            reply("The tests passed")
        })
        send("Run the tests")
        assertEquals(ChatStatus.NEEDS_APPROVAL, summary(chat).status)
        assertTrue("the approval card", exists(DockTags.approvalCard))
        assertTrue("its command: ${text(DockTags.approvalCard)}", text(DockTags.approvalCard).contains("gradle test"))
        click(DockTags.approvalAllow)
        assertEquals(1, sent().count { it is AnswerApproval })
        assertEquals("the engine heard yes", listOf(true), codex.approvalAnswers.map { it.second })
        assertTrue("the card is gone", !exists(DockTags.approvalCard))
        val messages = chatStates().single { it.chatId == chat }.messages
        assertEquals("The tests passed", messages.last { it.role == MessageRole.ASSISTANT }.text)
        assertEquals(ChatStatus.DONE, summary(chat).status)
        endsClean()
    }

    @Test
    fun `a question card typing an answer in the composer answers it`() = realNodeTest {
        val chat = newGeneralChat()
        codex.script(null, ScriptedRun.build {
            question("Which file should I read?", listOf("notes.txt", "plan.txt"))
            reply("Reading it now")
        })
        send("Read a file")
        assertEquals(ChatStatus.NEEDS_ANSWER, summary(chat).status)
        assertTrue("the question card", exists(DockTags.questionCard))
        assertTrue(text(DockTags.questionCard).contains("Which file should I read?"))
        val field = compose.onNodeWithTag(ComposerTags.field(0))
        field.performTextInput("todo.txt")
        settle()
        val label = compose.onNodeWithTag(ComposerTags.send(0)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        assertTrue("the button answers: $label", label.any { it.contains("Answer") })
        field.performKeyInput { pressKey(Key.Enter) }
        settle()
        val submit = sent().filterIsInstance<Submit>().last()
        assertEquals("todo.txt", submit.text)
        // What the node does today with a typed answer (the shared core's behaviour, by ruling):
        val state = chatStates().single { it.chatId == chat }
        assertTrue("the card is gone", !exists(DockTags.questionCard))
        assertEquals("the engine got one answer", 1, codex.toolAnswers.size)
        assertTrue(
            "the typed text is a user message: ${state.messages.map { it.role to it.text }}",
            state.messages.any { it.role == MessageRole.USER && it.text == "todo.txt" },
        )
        assertEquals("Reading it now", state.messages.last { it.role == MessageRole.ASSISTANT }.text)
        endsClean()
    }

    /** One turn that starts a subagent for each of [titles], then goes on. */
    private fun starts(vararg titles: String) = ScriptedRun.build {
        for (title in titles) {
            tool("session_agents", buildJsonObject {
                put("mode", "start"); put("title", title); put("task", "Do this: $title"); put("requestId", "req-$title")
            })
        }
        reply("They are at work")
    }

    @Test
    fun `subagents are followed, answered, stopped and started again from one place`() = realNodeTest {
        val parent = newGeneralChat()
        codex.script(null, starts("Slow", "Asks", "Fails"))
        codex.script(null, ScriptedRun.build { step("Counting files", 600_000); reply("never") })
        codex.script(null, ScriptedRun.build { question("Which folder?", listOf("one", "two")); reply("Folder one has 3 files") })
        codex.script(null, ScriptedRun.build { fail("The disk is gone") })
        send("Split this up")
        fun id(title: String) = node.state.value.helpers.first { it.title == title }.id

        // In the parent's pane, then all of them in the side area.
        assertTrue(text(PaneTags.helper(id("Slow"))).contains("Working"))
        key(Key.Four, ctrl = true, shift = true)
        assertEquals(SideTab.SUBAGENTS, ui.side.tab)
        assertEquals("1 needs you · 1 working", text(SideTags.subagentsSummary))
        assertTrue(text(SideTags.helper(id("Asks"))).contains("Which folder?"))
        assertTrue(text(SideTags.helper(id("Fails"))).contains("Failed"))

        // Answer: its own chat opens on the question.
        click(SideTags.helper(id("Asks")))
        click(SideTags.subagentOpen(id("Asks")))
        assertEquals(node.state.value.helpers.first { it.title == "Asks" }.chatId, ui.focused?.chatId)
        click(DockTags.option(1))
        pass(1_000)
        assertTrue(text(SideTags.helper(id("Asks"))).contains("Folder one has 3 files"))

        // Stop one; it stays as stopped and can be asked for again.
        click(SideTags.helperStop(id("Slow")))
        pass(1_000)
        assertTrue(text(SideTags.helper(id("Slow"))).contains("Stopped"))
        val failed = id("Fails")
        click(SideTags.helper(failed))
        codex.script(null, ScriptedRun.build { reply("It worked this time") })
        click(SideTags.subagentRepeat(failed))
        pass(1_000)
        val again = node.state.value.helpers.filter { it.title == "Fails" }
        assertEquals("the failed one stays and a new one ran", listOf("failed", "completed"), again.sortedBy { it.createdAt }.map { it.status })
        assertEquals(setOf<String?>(parent), again.map { it.parentChatId }.toSet())
        endsClean()
    }

    @Test
    fun `a stop the engine does not confirm shows Stop not confirmed Force end ends it and the uncertain block shows`() = realNodeTest {
        val chat = newGeneralChat()
        codex.confirmsInterrupt = false
        codex.script(null, ScriptedRun.build {
            step("Working on it", 600_000)
            reply("never")
        })
        send("Do a long job")
        assertEquals(ChatStatus.WORKING, summary(chat).status)
        click(ComposerTags.stop(0))
        assertEquals(1, sent().count { it is StopChat })
        pass(5_000)
        assertEquals(ChatStatus.STOP_UNCONFIRMED, summary(chat).status)
        assertTrue("the row: ${text(ListTags.line(chat))}", text(ListTags.line(chat)).contains("Stop not confirmed"))
        assertTrue("the stop card", exists(DockTags.stopCard))
        click(DockTags.forceEnd)
        assertEquals(1, sent().count { it is ForceStop })
        pass(10_000)
        assertTrue("the engine's process was ended", codex.ended.isNotEmpty())
        assertTrue("the uncertain block", exists(MessagesTags.uncertain))
        assertTrue("the stop card is gone", !exists(DockTags.stopCard))
        assertTrue("the run is over: ${summary(chat).status}", !summary(chat).inProgress)
        endsClean()
    }

    @Test
    fun `a message queued during a run is under Up next and runs after Edit changes its text before it runs`() = realNodeTest {
        val chat = newGeneralChat()
        codex.script(null, ScriptedRun.build {
            step("First job", 10_000)
            reply("First done")
        })
        send("first")
        click(ComposerTags.queue(0))
        send("second")
        val queued = chatStates().single { it.chatId == chat }.queued
        assertEquals(listOf("second"), queued.map { it.text })
        assertTrue("Up next", exists(DockTags.queue))
        val id = queued.single().id
        click(DockTags.queueEdit(id))
        val field = compose.onNodeWithTag(DockTags.queueField(id))
        field.performTextClearance()
        field.performTextInput("second, edited")
        settle()
        click(DockTags.queueSave(id))
        assertEquals("second, edited", sent().filterIsInstance<EditQueued>().single().text)
        assertEquals(listOf("second, edited"), chatStates().single { it.chatId == chat }.queued.map { it.text })
        assertEquals("nothing ran early", 1, codex.turns.size)
        pass(10_000)
        assertEquals(listOf("first", "second, edited"), codex.turns.map { it.prompt.trim() })
        assertTrue("Up next is empty", !exists(DockTags.queue))
        assertEquals(ChatStatus.DONE, summary(chat).status)
        endsClean()
    }

    @Test
    fun `after restartNode the list, the draft and the held queue come back, and the held banner shows Resume`() = realNodeTest {
        val chat = newGeneralChat()
        codex.script(null, ScriptedRun.build {
            step("A long job", 600_000)
            reply("done")
        })
        send("a long job")
        click(ComposerTags.queue(0))
        send("after that")
        val field = compose.onNodeWithTag(ComposerTags.field(0))
        field.performTextInput("half a thought")
        pass(500)
        assertEquals("half a thought", sent().filterIsInstance<SaveDraft>().last().text)
        restartNode()
        assertEquals(listOf(chat), node.state.value.chats.map { it.id })
        assertTrue("the list has the chat", exists(ListTags.chatRow(chat)))
        assertEquals("the chat's pane is back", chat, ui.focused?.chatId)
        assertEquals("the draft is back", "half a thought", ui.panes[0].composer.text)
        val state = chatStates().single { it.chatId == chat }
        assertEquals(listOf("after that"), state.queued.map { it.text })
        assertEquals(ChatStatus.QUEUE_HELD, summary(chat).status)
        assertTrue("the held banner", exists(DockTags.held))
        assertTrue("with Resume", exists(DockTags.resume))
        click(DockTags.resume)
        assertEquals(1, sent().count { it is ResumeQueue })
        pass(1_000)
        assertTrue("the queued turn ran: ${codex.turns.map { it.prompt }}", codex.turns.any { it.prompt.trim() == "after that" })
        endsClean()
    }

    @Test
    fun `a pick of Claude on a running Codex chat waits and applies after the run`() = realNodeTest {
        val chat = newGeneralChat()
        codex.script(null, ScriptedRun.build {
            step("On Codex", 10_000)
            reply("Codex is done")
        })
        send("start on Codex")
        click(ChipsTags.modelChip(0))
        click(ChipsTags.engineRow("claude"))
        click(ChipsTags.modelRow("claude-large"))
        val pick = sent().filterIsInstance<PickModel>().single()
        assertEquals(Engine.CLAUDE, pick.engine)
        assertEquals("still Codex while it runs", Engine.CODEX, summary(chat).engine)
        val pending = chatStates().single { it.chatId == chat }.selection.pending
        assertTrue("the pick waits: $pending", pending?.waitsForIdle == true)
        if (ui.surface != null) key(Key.Escape)
        pass(10_000)
        assertEquals("Claude after the run", Engine.CLAUDE, summary(chat).engine)
        claude.script(null, ScriptedRun.build { reply("Claude here") })
        send("now on Claude")
        assertEquals(1, claude.turns.size)
        assertEquals("Claude here", chatStates().single { it.chatId == chat }.messages.last().text)
        endsClean()
    }

    @Test
    fun `deleting a working chat is refused with the node's sentence as a toast`() = realNodeTest {
        val chat = newGeneralChat()
        // The dialog is open while the chat is idle; another UI then starts it.
        ui.open(Surface.Dialog(DeleteChatDialog(chat)))
        settle()
        codex.script(null, ScriptedRun.build {
            step("Busy", 60_000)
            reply("done")
        })
        scope.launch { node.perform(Submit("other-ui-1", chat, "from the other device")) }
        settle()
        assertTrue(summary(chat).inProgress)
        click(ComponentTags.dialogPrimary(OverlaysTags.deleteDialog))
        assertEquals(1, sent().count { it is DeleteChat })
        assertEquals(listOf("Stop the chat before you delete it."), ui.toasts.map { it.text })
        assertTrue("the chat is still there", node.state.value.chats.any { it.id == chat })
        endsClean(DeleteChat::class.java to "Stop the chat before you delete it.")
    }

    @Test
    fun `on the real node the window stays left to right and a Hebrew message reads right to left`() =
        realNodeTest {
            val chat = newGeneralChat()
            assertEquals("the list is on the left", 0f, compose.onNodeWithTag(ShellTags.list, useUnmergedTree = true).getBoundsInRoot().left.value, 1f)
            codex.script(null, ScriptedRun.build { reply("שלום, איך אפשר לעזור?") })
            send("שלום עולם, מה שלומך?")
            val messages = chatStates().single { it.chatId == chat }.messages
            assertEquals(2, messages.size)
            for (message in messages) {
                val tag = MessagesTags.bubble(message.id)
                if (!exists(tag)) continue
                val layout = compose.layoutOf(tag)
                assertEquals("${message.role} reads right to left", ResolvedTextDirection.Rtl, layout.getParagraphDirection(0))
                assertTrue("no isolate marks in ${message.role}", ISOLATES.none { it in layout.layoutInput.text.text })
            }
            val user = messages.first { it.role == MessageRole.USER }
            assertTrue("the user's bubble", exists(MessagesTags.bubble(user.id)))
            assertTrue("no isolate marks in the row", ISOLATES.none { it in text(ListTags.chatRow(chat)) })
            assertEquals("texts with isolate marks", emptyList<String>(), isolatesOnScreen())
            endsClean()
        }

    @Test
    fun `no intent the UI sent was refused UNSUPPORTED or with Not built yet`() = realNodeTest {
        val chat = newGeneralChat()
        codex.script(null, ScriptedRun.build { reply("ok") })
        send("hello")
        val isolates = mutableListOf<String>()
        // Every settings page, and the buttons that ask the node something without changing much.
        for (page in SettingsSection.entries) {
            ui.screen = Screen.Settings(page)
            settle()
            isolates += isolatesOnScreen()
            when (page) {
                SettingsSection.ENGINES -> clickIfThere(SettingsTags.checkAgain(Engine.CODEX))
                SettingsSection.USAGE -> {
                    clickIfThere(SettingsTags.refreshUsage(Engine.CODEX))
                    clickIfThere(SettingsTags.refreshUsage(Engine.CLAUDE))
                }
                SettingsSection.MEMORY -> {
                    if (!node.state.value.memory.enabled) clickIfThere(SettingsTags.memoryEnabled)
                    assertTrue("memory is on", node.state.value.memory.enabled)
                    reviewNow()
                }
                SettingsSection.ABOUT -> clickIfThere(SettingsTags.updateAction)
                else -> Unit
            }
        }
        ui.screen = Screen.Main
        settle()
        ui.openChat(chat)
        settle()
        // Every menu of the pane, of the list and of a row, and the palette.
        for ((opener, shown) in listOf(
            PaneTags.menuButton(0) to PaneTags.menu,
            ChipsTags.modelChip(0) to ChipsTags.modelMenu,
            ChipsTags.permissionChip(0) to ChipsTags.permissionMenu,
            ComposerTags.attach(0) to ComposerTags.attachMenu(0),
            ListTags.moreButton(chat) to ListTags.rowMenu,
            ListTags.listMenuButton to ListTags.listMenu,
            ListTags.filterProjects to ListTags.projectsMenu,
        )) {
            // A row's buttons show while the pointer is on it.
            if (opener == ListTags.moreButton(chat)) {
                compose.onNodeWithTag(ListTags.chatRow(chat), useUnmergedTree = true).performMouseInput { moveTo(center) }
                settle()
            }
            if (opener == ListTags.filterProjects) click(opener) // the first click divides the list
            click(opener)
            assertTrue("$opener opened $shown", exists(shown))
            isolates += isolatesOnScreen()
            key(Key.Escape)
            pass(MikeMotion.menuOut.toLong())
            assertTrue("$shown closed", !exists(shown))
        }
        val field = compose.onNodeWithTag(ComposerTags.field(0))
        field.performClick()
        field.performTextInput("/")
        settle()
        assertTrue("the slash menu", exists(ChipsTags.slashMenu))
        isolates += isolatesOnScreen()
        field.performTextClearance()
        settle()
        key(Key.K, ctrl = true)
        compose.onNodeWithTag(OverlaysTags.paletteInput).performTextInput("a")
        settle()
        isolates += isolatesOnScreen()
        key(Key.Escape)
        val bad = refused().filter { it.result.code == RefusalCode.UNSUPPORTED || it.result.message == "Not built yet." }
        // The one allowed exception: Review now, once, after which the page shows it unavailable (reviewNow).
        assertEquals("refused UNSUPPORTED or not built", emptyList<Refusal>(), bad.filterNot { it.intent is RunMemoryReviewNow })
        assertEquals("Review now was refused once, then shown unavailable", 1, bad.size)
        assertEquals("texts with isolate marks", emptyList<String>(), isolates)
        assertEquals("no other refusal", emptyList<Refusal>(), refused().filterNot { it in bad })
        assertTrue("violations", violations().isEmpty())
    }

    /**
     * Memory's "Review now". This node cannot review its memory (no one-shot engine call, by design tonight), and the
     * contract says so only in the answer to `RunMemoryReviewNow`. So the first press may be refused `UNSUPPORTED`;
     * from then on the page must show the button as unavailable, with the node's sentence, not offer it again.
     */
    private fun RealNodeTest.reviewNow() {
        val button = compose.onNodeWithTag(SettingsTags.memoryReview, useUnmergedTree = true)
        fun disabled() = button.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) != null
        if (disabled()) return
        bringIntoView(button)
        button.performClick()
        settle()
        val refusal = refused().lastOrNull()?.takeIf { it.intent is RunMemoryReviewNow } ?: return
        assertEquals(RefusalCode.UNSUPPORTED, refusal.result.code)
        assertTrue("after the node said it cannot, Review now is off", disabled())
        assertTrue("with the node's sentence", exists(SettingsTags.refusal(SettingsTags.memoryReview)))
        assertEquals(refusal.result.message, text(SettingsTags.refusal(SettingsTags.memoryReview)))
        // Still off on the next visit to the page.
        ui.screen = Screen.Settings(SettingsSection.GENERAL)
        settle()
        ui.screen = Screen.Settings(SettingsSection.MEMORY)
        settle()
        assertTrue("still off", disabled())
    }

    private fun RealNodeTest.clickIfThere(tag: String) {
        if (!exists(tag)) return
        val target = compose.onNodeWithTag(tag, useUnmergedTree = true)
        if (target.fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) != null) return
        bringIntoView(target)
        target.performClick()
        settle()
    }

    private companion object {
        val ISOLATES = listOf('\u2066', '\u2067', '\u2068', '\u2069')
    }
}
