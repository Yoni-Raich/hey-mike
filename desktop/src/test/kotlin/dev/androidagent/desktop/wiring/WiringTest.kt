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

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.DpRect
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.attention.PAUSE_MILLIS
import dev.androidagent.desktop.attention.TrayAction
import dev.androidagent.desktop.attention.TrayActions
import dev.androidagent.desktop.attention.TrayItem
import dev.androidagent.desktop.attention.TrayModel
import dev.androidagent.desktop.attention.closedToTray
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.components.ToastModel
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.dock.DockCardKeys
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.firstrun.FirstRunStep
import dev.androidagent.desktop.firstrun.FirstRunTags
import dev.androidagent.desktop.list.ListTags
import dev.androidagent.desktop.overlays.OverlaysTags
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.side.SideTags
import dev.androidagent.desktop.status.StatusTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.MikeMotion
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.Delivery
import dev.androidagent.node.MessageRole
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.StageFiles
import dev.androidagent.node.Submit
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.SignIn
import dev.androidagent.node.StopChat
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The wiring task (task W): what the thirteen screen groups could not do alone, now done in the
 * shell, and pinned here on the whole app. Each test names its item of the brief.
 */
class WiringTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }
    private val edge: (CoroutineScope) -> ScriptedNode = { SampleNodes.edgeCases() }

    private fun AppTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun AppTest.focused(tag: String): Boolean = compose.onNodeWithTag(tag).isFocused()
    private fun AppTest.bounds(tag: String): DpRect = compose.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()

    private fun AppTest.key(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
        compose.onRoot().performKeyInput {
            when {
                ctrl && shift -> withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(key) } }
                ctrl -> withKeyDown(Key.CtrlLeft) { pressKey(key) }
                shift -> withKeyDown(Key.ShiftLeft) { pressKey(key) }
                else -> pressKey(key)
            }
        }
        advance(0)
    }

    private fun AppTest.open(chatId: String) {
        ui.openChat(chatId)
        advance(0)
    }

    private fun AppTest.requestFocus(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
    }

    private fun approval(id: String = "late-approval") = ApprovalCard(id = id, title = "Run a command", summary = "ls", command = "ls")

    // ---- A4: the blank chat pane, and the side group's effects drawn by the app ----

    @Test
    fun `A4 a blank chat's pane shows its place with Change folder`() = appTest(edge) {
        open(SampleIds.EDGE_BLANK)
        assertTrue("the side group's BlankChatPane", exists(SideTags.blank(SampleIds.EDGE_BLANK)))
        assertTrue(exists(SideTags.changeFolder(SampleIds.EDGE_BLANK)))
    }

    @Test
    fun `A4 Ctrl+Shift+N in the app sends CreateChat at once, with no picker`() = appTest(busy) {
        open(SampleIds.IDLE)
        key(Key.N, ctrl = true, shift = true)
        assertEquals(1, sent().filterIsInstance<CreateChat>().size)
        assertNull(ui.surface)
    }

    @Test
    fun `A4 closing a blank chat's pane in the app sends one CloseBlankChat`() = appTest(edge) {
        ui.openChat(SampleIds.IDLE)
        ui.openChat(SampleIds.EDGE_BLANK, newPane = true)
        advance(0)
        ui.closePane(ui.paneOf(SampleIds.EDGE_BLANK))
        advance(0)
        assertEquals(SampleIds.EDGE_BLANK, lastSent<CloseBlankChat>().chatId)
        assertEquals(1, sent().filterIsInstance<CloseBlankChat>().size)
    }

    // ---- A5: Esc twice stops ----

    @Test
    fun `A5 Esc twice in the empty composer of a working chat stops it, once`() = appTest(busy) {
        open(SampleIds.WORKING)
        assertTrue(focused(ComposerTags.field(0)))
        key(Key.Escape)
        assertNotNull("the first Esc arms the stop", ui.panes[0].escArmedAt)
        assertTrue(sent().none { it is StopChat })
        key(Key.Escape)
        assertEquals(SampleIds.WORKING, lastSent<StopChat>().chatId)
        assertEquals(1, sent().count { it is StopChat })
    }

    @Test
    fun `A5 Esc in a composer with text does not stop`() = appTest(busy) {
        open(SampleIds.WORKING)
        compose.onNodeWithTag(ComposerTags.field(0)).performTextInput("wait")
        advance(0)
        key(Key.Escape)
        key(Key.Escape)
        assertTrue(sent().none { it is StopChat })
    }

    // ---- A7: one message for a refused intent ----

    @Test
    fun `A7 a refused delete of a chat with a pane is a toast, not the composer's`() = appTest(busy) {
        node.onIntent { if (it is DeleteChat) IntentResult.Refused(it.id, RefusalCode.BUSY, "This chat is working. Stop it first.") else null }
        open(SampleIds.IDLE)
        AppActions(client, ui, env).confirmDeleteChat(SampleIds.IDLE)
        advance(0)
        assertEquals(listOf("This chat is working. Stop it first."), ui.toasts.map { it.text })
        assertNull(ui.panes[0].refusal)
    }

    @Test
    fun `A7 a refused CreateChat with no surface of its own is a toast`() = appTest(busy) {
        node.onIntent { if (it is CreateChat) IntentResult.Refused(it.id, RefusalCode.NOT_ALLOWED, "No new chats now.") else null }
        open(SampleIds.IDLE)
        key(Key.N, ctrl = true, shift = true)
        assertEquals(listOf("No new chats now."), ui.toasts.map { it.text })
    }

    // ---- A8: the language comes from the state ----

    @Test
    fun `A8 picking Hebrew in first run's language menu mirrors the whole window`() = appTest({ SampleNodes.firstRun() }) {
        compose.onNodeWithTag(FirstRunTags.language).performClick()
        advance(0)
        compose.onNodeWithTag(ComponentTags.menuItem(2, FirstRunTags.languageMenu)).performClick()
        advance(MikeMotion.menuOut.toLong())
        // The terms accepted: the shell is drawn by the app's own theme, now right to left.
        node.setState { it.copy(consent = it.consent.copy(accepted = true, acceptedAt = SampleNodes.NOW, textVersion = 1)) }
        // First run stays on the screen until it is left (B7); leave it as `Skip for now` does.
        ui.screen = Screen.Main
        advance(0)
        assertEquals("the list is on the right", 1440f, bounds(ShellTags.list).right.value, 1f)
    }

    // ---- A10: a surface that closes as a chat opens ----

    @Test
    fun `A10 a chat opened in a new pane as a surface closes keeps the focus, in its composer`() = appTest(busy) {
        open(SampleIds.IDLE)
        assertTrue(focused(ComposerTags.field(0)))
        ui.open(Surface.KeyMapSheet)
        advance(0)
        assertFalse(focused(ComposerTags.field(0)))
        // In one frame: the surface closes (its focus goes back to pane 0) and a chat opens beside.
        ui.closeSurface()
        ui.openChat(SampleIds.DONE, newPane = true)
        advance(MikeMotion.menuOut.toLong())
        assertEquals(1, ui.focusedPane)
        assertTrue("the new pane's composer has the focus", focused(ComposerTags.field(1)))
    }

    // ---- A12: toasts in every node phase ----

    @Test
    fun `A12 a toast shows once while the node is starting and while it failed`() {
        for (made in listOf<(CoroutineScope) -> ScriptedNode>({ SampleNodes.starting() }, { SampleNodes.failed() })) {
            appTest(made) {
                ui.toast(ToastModel("t1", "Copied"))
                advance(0)
                assertEquals(1, compose.onAllNodesWithTag(ComponentTags.toast(0), useUnmergedTree = true).fetchSemanticsNodes().size)
            }
        }
    }

    // ---- A13: a signed-out engine ----

    @Test
    fun `A13 the signed-out card takes the composer's place`() = appTest(busy) {
        node.setState { state -> state.copy(engines = state.engines.map { if (it.kind == Engine.CODEX) it.copy(signIn = SignIn.SignedOut) else it }) }
        open(SampleIds.IDLE)
        assertFalse("no composer while the engine is signed out", exists(ComposerTags.field(0)))
        assertTrue(exists(StatusTags.noticeSignIn(SampleIds.IDLE)))
        assertTrue(
            "the card is under the messages, where the composer was",
            bounds(StatusTags.engineNotice(SampleIds.IDLE)).top >= bounds(MessagesTags.list(0)).bottom,
        )
        // Signed in again: the composer is back and the card goes.
        node.setState { state -> state.copy(engines = state.engines.map { if (it.kind == Engine.CODEX) it.copy(signIn = SignIn.SignedIn("personal")) else it }) }
        advance(0)
        assertTrue(exists(ComposerTags.field(0)))
        assertFalse(exists(StatusTags.engineNotice(SampleIds.IDLE)))
    }

    // ---- A14: the dock and the composer's focus ----

    @Test
    fun `A14 a card never takes the focus from the list or the side area`() = appTest(busy) {
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = null)) }
        ui.side.open = true
        open(SampleIds.APPROVAL)
        requestFocus(ShellTags.list)
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = approval("a1"))) }
        advance(0)
        assertTrue("the list keeps the focus", focused(ShellTags.list))
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = null)) }
        advance(0)
        requestFocus(ShellTags.side)
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = approval("a2"))) }
        advance(0)
        assertTrue("the side area keeps the focus", focused(ShellTags.side))
    }

    @Test
    fun `A14 a card in one pane never takes the focus from another pane's composer`() = appTest(busy) {
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = null)) }
        ui.openChat(SampleIds.APPROVAL)
        ui.openChat(SampleIds.IDLE, newPane = true)
        advance(0)
        assertTrue(focused(ComposerTags.field(1)))
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = approval())) }
        advance(0)
        assertTrue(focused(ComposerTags.field(1)))
    }

    @Test
    fun `A14 Ctrl+Shift+A opens the chat with the oldest request and focuses its card`() = appTest(busy) {
        // The question has waited longest.
        node.setChat(SampleIds.QUESTION) { it.copy(summary = it.summary!!.copy(statusSince = 1L)) }
        open(SampleIds.IDLE)
        key(Key.A, ctrl = true, shift = true)
        advance(0)
        assertEquals(SampleIds.QUESTION, ui.focused?.chatId)
        assertTrue("its card has the focus", focused(DockTags.questionCard))
        // Its keys still wait before they answer (B6's rule).
        advance(DockCardKeys.ARM_MILLIS + 100)
        assertTrue(focused(DockTags.questionCard))
    }

    @Test
    fun `A14 Ctrl+Shift+A picks the request by its age, not by the list's order`() = appTest(busy) {
        val requests = setOf(ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL)
        val waiting = node.state.value.chats.filter { it.status in requests && !it.fromHelper }
        val last = waiting.last().id
        node.setChat(last) { it.copy(summary = it.summary!!.copy(statusSince = 0L)) }
        advance(0)
        key(Key.A, ctrl = true, shift = true)
        assertEquals(last, ui.focused?.chatId)
    }

    // ---- Tier B ----

    private fun AppTest.typeInField(text: String, pane: Int = 0) {
        if (!focused(ComposerTags.field(pane))) {
            compose.onNodeWithTag(ComposerTags.field(pane)).performClick()
            advance(0)
        }
        compose.onNodeWithTag(ComposerTags.field(pane)).performTextInput(text)
        advance(0)
    }

    @Test
    fun `B1 the plus button opens Attach files and Paste from clipboard`() = appTest(busy) {
        platform.files = listOf("C:\\Users\\me\\notes.txt")
        platform.clipboard = "from the clipboard"
        open(SampleIds.IDLE)
        compose.onNodeWithTag(ComposerTags.attach(0)).performClick()
        advance(0)
        assertTrue("the + menu", exists(ComposerTags.attachMenu(0)))
        assertTrue("nothing is attached by the + itself", sent().none { it is StageFiles })
        compose.onNodeWithTag(ComponentTags.menuItem(0, ComposerTags.attachMenu(0))).performClick()
        advance(MikeMotion.menuOut.toLong())
        assertEquals(platform.files, lastSent<StageFiles>().paths)
        compose.onNodeWithTag(ComposerTags.attach(0)).performClick()
        advance(0)
        compose.onNodeWithTag(ComponentTags.menuItem(1, ComposerTags.attachMenu(0))).performClick()
        advance(MikeMotion.menuOut.toLong())
        assertEquals("from the clipboard", ui.panes[0].composer.text)
    }

    @Test
    fun `B1 the Ctrl+Enter hint shows only while Ctrl is held, and in a narrow window too`() = appTest(busy, widthPx = 640) {
        open(SampleIds.WORKING)
        typeInField("then this")
        assertFalse("not while Ctrl is up", exists(ComposerTags.hint(0)))
        compose.onNodeWithTag(ComposerTags.field(0)).performKeyInput { keyDown(Key.CtrlLeft) }
        advance(0)
        assertTrue("Ctrl held: the note says what Ctrl+Enter does instead", exists(ComposerTags.hint(0)))
        compose.onNodeWithTag(ComposerTags.field(0)).performKeyInput { keyUp(Key.CtrlLeft) }
        advance(0)
        assertFalse(exists(ComposerTags.hint(0)))
    }

    @Test
    fun `B1 with Ctrl+Enter sending, Ctrl+Shift+Enter sends the other choice`() =
        appTest(busy, prefs = dev.androidagent.desktop.env.UiPrefs(sendWithCtrlEnter = true)) {
            open(SampleIds.WORKING)
            typeInField("queue this one")
            compose.onNodeWithTag(ComposerTags.field(0)).performKeyInput {
                withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.Enter) } }
            }
            advance(0)
            assertEquals("queue this one", lastSent<Submit>().text)
            assertEquals("Steer is the switch's choice; the other one is Queue", Delivery.QUEUE, lastSent<Submit>().delivery)
        }

    @Test
    fun `B4 a write to the composer by another group is saved, and an older save never overtakes it`() = appTest(busy) {
        open(SampleIds.IDLE)
        typeInField("typed")
        advance(50)
        // Another group writes the field (the chips, Quote in reply) inside the composer's 150 ms wait.
        ui.panes[0].composer = TextFieldValue("written elsewhere")
        advance(500)
        assertEquals(listOf("written elsewhere"), sent().filterIsInstance<SaveDraft>().map { it.text })
    }

    @Test
    fun `B5 a message's hover bar does not cover the message above it`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { chat ->
            chat.copy(
                messages = listOf(
                    ChatMessageView(id = "m1", role = MessageRole.USER, text = "first", createdAt = 0),
                    ChatMessageView(id = "m2", role = MessageRole.ASSISTANT, text = "second", createdAt = 1),
                ),
            )
        }
        open(SampleIds.IDLE)
        compose.onNodeWithTag(MessagesTags.bubble("m1")).performMouseInput { moveTo(center) }
        advance(0)
        compose.onNodeWithTag(MessagesTags.actions("m2"), useUnmergedTree = true).assertDoesNotExist()
        // The reply under the user's message: its bar stays below the bubble above.
        compose.onAllNodesWithTag(MessagesTags.row("m2"), useUnmergedTree = true).onFirst().performMouseInput { moveTo(center) }
        advance(0)
        val bar = bounds(MessagesTags.actions("m2"))
        val above = bounds(MessagesTags.bubble("m1"))
        assertTrue("bar $bar, bubble above $above", bar.top.value >= above.bottom.value - 0.5f)
    }

    @Test
    fun `B9 the palette shows and hides the list and moves to the next region`() = appTest(busy) {
        open(SampleIds.IDLE)
        key(Key.K, ctrl = true)
        compose.onNodeWithTag(OverlaysTags.paletteInput).performTextInput("> chat list")
        advance(0)
        compose.onNodeWithTag(OverlaysTags.paletteInput).performKeyInput { pressKey(Key.Enter) }
        advance(MikeMotion.menuOut.toLong())
        assertFalse("hidden through the shell's own router", ui.listVisible)
        ui.listVisible = true
        advance(0)
        key(Key.K, ctrl = true)
        compose.onNodeWithTag(OverlaysTags.paletteInput).performTextInput("> next region")
        advance(0)
        compose.onNodeWithTag(OverlaysTags.paletteInput).performKeyInput { pressKey(Key.Enter) }
        advance(MikeMotion.menuOut.toLong())
        assertTrue("the next region after the pane: the list (F6 wraps)", focused(ShellTags.list))
    }

    @Test
    fun `B3 files dragged over a pane show the drop zone over the whole pane`() = appTest(busy) {
        open(SampleIds.IDLE)
        ui.panes[0].dropping = true
        advance(0)
        val zone = bounds(ComposerTags.dropZone(0))
        val pane = bounds(ShellTags.pane(0))
        assertEquals(pane.top.value, zone.top.value, 1f)
        assertEquals(pane.bottom.value, zone.bottom.value, 1f)
        assertEquals(pane.left.value, zone.left.value, 1f)
    }

    @Test
    fun `B6 the projects chip opens the projects menu, a surface of its own`() = appTest(busy) {
        compose.onNodeWithTag(ListTags.filterProjects).performClick()
        advance(0)
        assertEquals(Surface.ProjectsMenu, ui.surface)
        assertTrue(exists(ListTags.projectsMenu))
    }

    @Test
    fun `B7 a node whose terms are not accepted shows first run from its first step`() = appTest({ SampleNodes.firstRun() }) {
        assertEquals(Screen.FirstRun(FirstRunStep.WELCOME), ui.screen)
        assertTrue(exists(FirstRunTags.welcome))
    }

    @Test
    fun `B8 the tray pauses notifications for an hour, and the close-to-tray notice is kept as shown`() = appTest(busy) {
        val words = MikeStrings.of(Language.ENGLISH)
        fun items() = TrayModel(node.state.value, words, SampleNodes.NOW, ui.prefs.notifications).items.filterIsInstance<TrayItem.Action>()
        val pause = items().single { it.action == TrayAction.PAUSE_NOTIFICATIONS }
        assertEquals("Pause notifications for 1 hour", pause.label)
        TrayActions(ui, { SampleNodes.NOW }, showWindow = {}, quit = {}).run(pause, node.state.value)
        assertEquals(SampleNodes.NOW + PAUSE_MILLIS, ui.prefs.notifications.pausedUntil)
        val resume = items().single { it.action == TrayAction.RESUME_NOTIFICATIONS }
        TrayActions(ui, { SampleNodes.NOW }, showWindow = {}, quit = {}).run(resume, node.state.value)
        assertNull(ui.prefs.notifications.pausedUntil)

        assertNotNull(closedToTray(ui, words))
        assertNull("once", closedToTray(ui, words))
        assertTrue("kept with the preferences", ui.toPrefs().trayNoticeShown)
    }

    @Test
    fun `A8 B10 picking Hebrew in Settings mirrors the window and its menus at once`() = appTest(busy) {
        ui.screen = Screen.Settings()
        advance(0)
        compose.onNodeWithTag(dev.androidagent.desktop.settings.SettingsTags.language).performClick()
        advance(0)
        compose.onNodeWithTag(ComponentTags.menuItem(2, dev.androidagent.desktop.settings.SettingsTags.languageMenu)).performClick()
        advance(MikeMotion.menuOut.toLong())
        assertEquals(Language.HEBREW, ui.prefs.language)
        // A menu opened now is drawn by the app's own theme: right to left, so it opens leftward from its control.
        compose.onNodeWithTag(dev.androidagent.desktop.settings.SettingsTags.language).performClick()
        advance(0)
        val control = bounds(dev.androidagent.desktop.settings.SettingsTags.language)
        val menu = bounds(dev.androidagent.desktop.settings.SettingsTags.languageMenu)
        assertEquals("the menu's end edge is the control's, on the right", control.right.value, menu.right.value, 2f)
        key(Key.Escape)
        advance(MikeMotion.menuOut.toLong())
        ui.screen = Screen.Main
        advance(0)
        assertEquals("the list is on the right", 1440f, bounds(ShellTags.list).right.value, 1f)
    }
}
