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

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.QuitDialog
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.app.StopAllDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.app.DeleteChatDialog
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.dock.DockCardKeys
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.dock.focusCard
import dev.androidagent.desktop.list.ListTags
import dev.androidagent.desktop.list.listedChats
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CreateChat
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MessageRole
import dev.androidagent.node.PinChat
import dev.androidagent.node.QuestionCard
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunView
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules 49 to 54 of the plan, on the whole app, and DESIGN §6 (the keyboard map and its focus rules). */
class KeyboardRulesTest {
    /** The commands a row of the table has proved, so the table can be checked against `Command.entries`. */
    private val proved = mutableSetOf<Command>()

    private fun AppTest.press(command: Command) {
        val c = ui.keyMap.chord(command)
        chord(c.key, ctrl = c.ctrl, shift = c.shift, alt = c.alt)
    }

    /** Runs [check] for [command] and notes that the command was proved. */
    private fun row(command: Command, check: () -> Unit) {
        try {
            check()
        } catch (e: Throwable) {
            throw AssertionError("$command (${command.default}): ${e.message}", e)
        }
        proved += command
    }

    private fun AppTest.settleSurface() {
        ui.closeSurface()
        advance(0)
        advance(MikeMotion.menuOut.toLong() + 100)
    }

    private fun AppTest.openAndArm(chatId: String) {
        ui.openChat(chatId)
        advance(0)
        advance(DockCardKeys.ARM_MILLIS + 100)
    }

    private fun chatMessages(node: dev.androidagent.node.testkit.ScriptedNode, chatId: String) = runBlocking { node.chat(chatId).first() }

    // ---- The table of rule 49 ----

    @Test
    fun `every command of the key map does something or is disabled with a reason in at least one state`() {
        globalKeys()
        newChatKeys()
        paneKeys()
        composerKeys()
        messageKeys()
        cardKeys()
        listKeys()
        assertEquals("a command of the key map has no row in this table", Command.entries.toSet() - proved, emptySet<Command>())
    }

    private fun globalKeys() = appTest(busyNode) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        row(Command.PALETTE) { press(Command.PALETTE); assertTrue(ui.surface is Surface.Palette); settleSurface() }
        row(Command.NEW_CHAT) { press(Command.NEW_CHAT); assertEquals(Surface.NewChat, ui.surface); settleSurface() }
        row(Command.KEY_MAP) { press(Command.KEY_MAP); assertEquals(Surface.KeyMapSheet, ui.surface); settleSurface() }
        row(Command.KEY_MAP_ALT) { press(Command.KEY_MAP_ALT); assertEquals(Surface.KeyMapSheet, ui.surface); settleSurface() }
        row(Command.STOP_ALL) { press(Command.STOP_ALL); assertEquals(Surface.Dialog(StopAllDialog), ui.surface); settleSurface() }
        row(Command.QUIT) { press(Command.QUIT); assertEquals("chats work: it asks first", Surface.Dialog(QuitDialog), ui.surface); settleSurface() }
        row(Command.OPEN_IN_NEW_PANE) {
            press(Command.OPEN_IN_NEW_PANE)
            assertTrue((ui.surface as Surface.Palette).newPane)
            settleSurface()
        }
        row(Command.SETTINGS) { press(Command.SETTINGS); assertTrue(ui.screen is Screen.Settings); ui.screen = Screen.Main; advance(0) }
        row(Command.ZOOM_IN) { press(Command.ZOOM_IN); assertEquals(1.1f, ui.prefs.zoom, 0.001f) }
        row(Command.ZOOM_OUT) { press(Command.ZOOM_OUT); assertEquals(1.0f, ui.prefs.zoom, 0.001f) }
        row(Command.ZOOM_RESET) { press(Command.ZOOM_IN); press(Command.ZOOM_IN); press(Command.ZOOM_RESET); assertEquals(1.0f, ui.prefs.zoom, 0.001f) }
        row(Command.TOGGLE_LIST) {
            press(Command.TOGGLE_LIST); assertFalse(exists(ShellTags.list))
            press(Command.TOGGLE_LIST); assertTrue(exists(ShellTags.list))
        }
        row(Command.TOGGLE_SIDE) {
            press(Command.TOGGLE_SIDE); assertTrue(exists(ShellTags.side))
            press(Command.TOGGLE_SIDE); assertFalse(exists(ShellTags.side))
        }
        row(Command.SIDE_ACTIVITY) { press(Command.SIDE_FILES); press(Command.SIDE_ACTIVITY); assertEquals(SideTab.ACTIVITY, ui.side.tab); assertTrue(ui.side.open) }
        row(Command.SIDE_FILES) { press(Command.SIDE_FILES); assertEquals(SideTab.FILES, ui.side.tab) }
        row(Command.SIDE_DETAILS) { press(Command.SIDE_DETAILS); assertEquals(SideTab.DETAILS, ui.side.tab) }
        row(Command.SIDE_SUBAGENTS) { press(Command.SIDE_SUBAGENTS); assertEquals(SideTab.SUBAGENTS, ui.side.tab); press(Command.TOGGLE_SIDE) }
        row(Command.FOCUS_NEXT_REGION) {
            assertTrue("the composer starts with the focus", focused(ComposerTags.field(0)))
            press(Command.FOCUS_NEXT_REGION)
            assertTrue("F6 leaves the pane for the list", focused(ShellTags.list))
        }
        row(Command.FOCUS_PREVIOUS_REGION) {
            press(Command.FOCUS_PREVIOUS_REGION)
            assertTrue("Shift+F6 goes back to the pane", focused(ComposerTags.field(0)))
        }
        row(Command.FOCUS_COMPOSER) {
            // The focus is in the pane, in its messages: a pane key works anywhere in the focused pane.
            compose.onNodeWithTag(MessagesTags.list(0)).performSemanticsAction(SemanticsActions.RequestFocus)
            advance(0)
            assertFalse("the messages took the focus", focused(ComposerTags.field(0)))
            press(Command.FOCUS_COMPOSER)
            assertTrue("Ctrl+L brings it back", focused(ComposerTags.field(0)))
        }
        // Chats opened by number and by the neighbour keys follow the list's order. The order is read at each key
        // press: an opened chat is seen (task E10), and a seen failed chat leaves Needs you, so the rows move.
        val order = { listedChats(node.state.value, ui).map { it.id } }
        for ((i, command) in Command.openChat.withIndex()) {
            row(command) { val nth = order()[i]; press(command); assertEquals(nth, ui.focused?.chatId) }
        }
        row(Command.NEXT_CHAT) {
            press(Command.OPEN_CHAT_2)
            val now = order()
            val next = now[now.indexOf(ui.focused?.chatId) + 1]
            press(Command.NEXT_CHAT)
            assertEquals(next, ui.focused?.chatId)
        }
        row(Command.PREVIOUS_CHAT) {
            val now = order()
            val previous = now[now.indexOf(ui.focused?.chatId) - 1]
            press(Command.PREVIOUS_CHAT)
            assertEquals(previous, ui.focused?.chatId)
        }
        var usedBefore: String? = null
        row(Command.RECENT_NEXT) {
            usedBefore = ui.focused?.chatId
            press(Command.OPEN_CHAT_4)
            press(Command.RECENT_NEXT)
            assertEquals("the chat used before", usedBefore, ui.focused?.chatId)
        }
        row(Command.RECENT_PREVIOUS) {
            press(Command.RECENT_PREVIOUS)
            assertNotEquals(usedBefore, ui.focused?.chatId)
        }
        row(Command.GO_TO_WAITING) {
            val requests = setOf(ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL)
            val oldest = node.state.value.chats.filter { it.needsYou && !it.fromHelper && it.status in requests }
                .minWith(compareBy({ it.statusSince ?: Long.MAX_VALUE }))
            press(Command.GO_TO_WAITING)
            assertEquals(oldest.id, ui.focused?.chatId)
        }
        row(Command.CLOSE_PANE) {
            ui.openChat(SampleIds.DONE, newPane = true); advance(0)
            assertEquals(2, ui.panes.size)
            press(Command.CLOSE_PANE)
            assertEquals(1, ui.panes.size)
        }
    }

    private fun newChatKeys() {
        appTest(busyNode) {
            ui.openChat(SampleIds.WORKING)
            advance(0)
            row(Command.NEW_CHAT_HERE) {
                press(Command.NEW_CHAT_HERE)
                assertEquals("a chat in the folder of this one", 1, sent().count { it is CreateChat })
            }
        }
        appTest(busyNode) {
            ui.openChat(SampleIds.WORKING)
            platform.folder = "C:\\Users\\me\\projects\\garden-planner"
            advance(0)
            row(Command.NEW_CHAT_IN_FOLDER) {
                press(Command.NEW_CHAT_IN_FOLDER)
                advance(0)
                assertEquals("the folder dialog was asked for", 1, platform.folderStarts.size)
            }
        }
        // Quit with nothing working is offered to the window that owns the app.
        appTest({ SampleNodes.empty() }) {
            ui.openChat("none")
            row(Command.QUIT) {
                press(Command.QUIT)
                assertEquals(Command.QUIT, ui.offered?.command)
            }
            proved -= Command.QUIT
        }
        proved += Command.QUIT
    }

    private fun paneKeys() = appTest(busyNode) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        row(Command.STOP_CHAT) { press(Command.STOP_CHAT); assertEquals(SampleIds.WORKING, sent().filterIsInstance<StopChat>().last().chatId) }
        row(Command.MODEL_MENU) { press(Command.MODEL_MENU); assertEquals(Surface.ModelMenu(0), ui.surface); settleSurface() }
        row(Command.PLAN_MODE) {
            // A working chat cannot switch to plan mode (`canPlan` is false: the key is disabled); an idle one can.
            val before = sent().count { it is SetPlanMode }
            press(Command.PLAN_MODE)
            assertEquals("disabled while the chat works", before, sent().count { it is SetPlanMode })
            ui.openChat(SampleIds.IDLE)
            advance(0)
            press(Command.PLAN_MODE)
            assertEquals(before + 1, sent().count { it is SetPlanMode })
            ui.openChat(SampleIds.WORKING)
            advance(0)
        }
        row(Command.ATTACH_FILES) { press(Command.ATTACH_FILES); assertEquals(1, platform.filePicks) }
        row(Command.COPY_LAST_REPLY) { press(Command.COPY_LAST_REPLY); assertTrue(platform.copied.isNotEmpty()) }
        row(Command.FIND) {
            press(Command.FIND)
            assertNotNull("the find model", ui.panes[0].find)
            assertTrue("the find bar", exists(PaneTags.findBar(0)))
        }
        row(Command.FIND_NEXT) {
            ui.panes[0].find!!.query = TextFieldValue("\u05D1\u05D3\u05D9\u05E7")
            advance(0)
            val at = ui.panes[0].find!!.current
            press(Command.FIND_NEXT)
            assertNotEquals("F3 steps to the next match", at, ui.panes[0].find!!.current)
        }
        row(Command.FIND_PREVIOUS) {
            val at = ui.panes[0].find!!.current
            press(Command.FIND_PREVIOUS)
            assertNotEquals("Shift+F3 steps back", at, ui.panes[0].find!!.current)
        }
        row(Command.RENAME_CHAT) {
            press(Command.RENAME_CHAT)
            assertTrue("the title is a field", exists(PaneTags.renameField(0)))
            chord(Key.Escape)
            assertFalse(exists(PaneTags.renameField(0)))
        }
    }

    private fun composerKeys() = appTest(busyNode) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        val field = compose.onNodeWithTag(ComposerTags.field(0))
        row(Command.SLASH_MENU) {
            field.performTextInput("/")
            advance(0)
            assertEquals(Surface.SlashMenu(0), ui.surface)
            ui.panes[0].composer = TextFieldValue("")
            settleSurface()
            advance(300)
        }
        row(Command.SEND) {
            field.performTextInput("first")
            advance(0)
            press(Command.SEND)
            assertEquals("first", sent().filterIsInstance<Submit>().last().text)
        }
        row(Command.SEND_OTHER) {
            field.performTextInput("second")
            advance(0)
            press(Command.SEND_OTHER)
            val submits = sent().filterIsInstance<Submit>()
            assertEquals("second", submits.last().text)
            assertNotEquals("the other way of delivering, once", submits[submits.size - 2].delivery, submits.last().delivery)
        }
        row(Command.EDIT_LAST_QUEUED) {
            press(Command.EDIT_LAST_QUEUED)
            assertNotNull(ui.panes[0].editingQueued)
            ui.panes[0].editingQueued = null
            advance(0)
        }
        row(Command.RECALL_LAST) {
            field.performSemanticsAction(SemanticsActions.RequestFocus)
            advance(0)
            val last = chatMessages(node, SampleIds.WORKING).messages.last { it.role == MessageRole.USER }.text
            press(Command.RECALL_LAST)
            assertEquals(last, ui.panes[0].composer.text)
            ui.panes[0].composer = TextFieldValue("")
            advance(0)
        }
        row(Command.STOP_BY_ESCAPE) {
            field.performSemanticsAction(SemanticsActions.RequestFocus)
            advance(0)
            val before = sent().count { it is StopChat }
            press(Command.STOP_BY_ESCAPE)
            assertEquals("the first Esc only arms it", before, sent().count { it is StopChat })
            press(Command.STOP_BY_ESCAPE)
            assertEquals("the second stops", before + 1, sent().count { it is StopChat })
        }
        // Ctrl+Enter with nothing typed sends the oldest queued message at once.
        val queuedNow = sent().count { it is SendQueuedNow }
        press(Command.SEND_OTHER)
        assertEquals(queuedNow + 1, sent().count { it is SendQueuedNow })
    }

    private fun messageKeys() = appTest(edgeNode) {
        val sixty = SampleIds.EDGE_SIXTY_MESSAGES
        ui.openChat(sixty)
        advance(0)
        val ids = chatMessages(node, sixty).messages.map { it.id }
        compose.onNodeWithTag(MessagesTags.list(0)).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        row(Command.SCROLL_TOP) {
            press(Command.SCROLL_TOP)
            advance(1_000)
            compose.onNodeWithTag(MessagesTags.row(ids.first())).assertIsDisplayed()
        }
        row(Command.SCROLL_LATEST) {
            press(Command.SCROLL_LATEST)
            advance(1_000)
            compose.onNodeWithTag(MessagesTags.row(ids.last())).assertIsDisplayed()
        }
        row(Command.TOGGLE_GROUP) {
            val id = SampleIds.WORKING
            node.setChat(id) {
                it.copy(
                    messages = listOf(ChatMessageView("u1", MessageRole.USER, "Ask", SampleNodes.NOW)) +
                        (1..3).map { n -> ChatMessageView("s$n", MessageRole.TOOL, "Ran step $n", SampleNodes.NOW) },
                    run = RunView(result = RunResult.COMPLETED),
                )
            }
            ui.openChat(id)
            advance(0)
            advance(0)
            compose.onNodeWithTag(MessagesTags.list(0)).performSemanticsAction(SemanticsActions.RequestFocus)
            advance(0)
            press(Command.TOGGLE_GROUP)
            assertTrue("a group is open", ui.panes[0].expanded.isNotEmpty())
            press(Command.TOGGLE_GROUP)
            assertTrue("and closed again", ui.panes[0].expanded.isEmpty())
        }
    }

    private fun cardKeys() {
        for ((command, choice) in listOf(
            Command.ALLOW to ApprovalChoice.ALLOW,
            Command.DENY to ApprovalChoice.DENY,
            Command.ALLOW_FOR_CHAT to ApprovalChoice.ALLOW_FOR_CHAT,
        )) {
            appTest(busyNode) {
                openAndArm(SampleIds.APPROVAL)
                focusCard(DockTags.approvalCard)
                row(command) {
                    press(command)
                    assertEquals(choice, sent().filterIsInstance<AnswerApproval>().single().choice)
                }
            }
        }
        appTest(busyNode) {
            openAndArm(SampleIds.QUESTION)
            fun ask(n: Int) {
                node.setChat(SampleIds.QUESTION) {
                    it.copy(run = it.run.copy(question = QuestionCard("q$n", "Pick one", (1..9).map { o -> "Option $o" })))
                }
                advance(0)
                advance(DockCardKeys.ARM_MILLIS + 100)
                focusCard(DockTags.questionCard)
            }
            for ((i, command) in Command.options.withIndex()) {
                ask(i)
                row(command) {
                    press(command)
                    assertEquals("Option ${i + 1}", sent().filterIsInstance<AnswerQuestion>().last().answer)
                }
            }
            ask(20)
            row(Command.OTHER_ANSWER) {
                // Disabled while typed text does not answer the question; enabled when the node says it does.
                press(Command.OTHER_ANSWER)
                assertFalse("no other answer is offered", exists(DockTags.otherAnswer))
                node.setChat(SampleIds.QUESTION) { it.copy(composer = it.composer.copy(answersRequest = true)) }
                advance(0)
                focusCard(DockTags.questionCard)
                assertTrue("the other answer is offered", exists(DockTags.otherAnswer))
                press(Command.OTHER_ANSWER)
                assertTrue("the composer has the focus", focused(ComposerTags.field(0)))
            }
            ask(21)
            row(Command.SKIP) {
                val before = sent().count { it is AnswerQuestion }
                press(Command.SKIP)
                assertEquals(before + 1, sent().count { it is AnswerQuestion })
                assertNull("a skipped question has no answer", sent().filterIsInstance<AnswerQuestion>().last().answer)
            }
            ask(22)
            row(Command.CARD_BACK) {
                val before = sent().count { it is AnswerQuestion }
                press(Command.CARD_BACK)
                assertEquals("Esc answers nothing", before, sent().count { it is AnswerQuestion })
                assertTrue("the focus is back in the composer", focused(ComposerTags.field(0)))
            }
        }
    }

    private fun listKeys() = appTest(busyNode) {
        val order = { listedChats(node.state.value, ui).map { it.id } }
        fun focusRow(id: String) {
            ui.list.focusedChatId = id
            advance(0)
            assertTrue("the row of $id has the focus", focused(ListTags.chatRow(id)))
        }
        val ids = order()
        focusRow(ids[3])
        row(Command.LIST_DOWN) { press(Command.LIST_DOWN); assertEquals(ids[4], ui.list.focusedChatId) }
        row(Command.LIST_UP) { press(Command.LIST_UP); assertEquals(ids[3], ui.list.focusedChatId) }
        row(Command.LIST_LAST) { press(Command.LIST_LAST); assertEquals(ids.last(), ui.list.focusedChatId) }
        row(Command.LIST_FIRST) { press(Command.LIST_FIRST); assertEquals(ids.first(), ui.list.focusedChatId) }
        row(Command.LIST_OPEN) { press(Command.LIST_OPEN); assertEquals(ids.first(), ui.focused?.chatId) }
        row(Command.LIST_OPEN_NEW_PANE) {
            focusRow(ids[2])
            press(Command.LIST_OPEN_NEW_PANE)
            assertEquals(ids[2], ui.focused?.chatId)
            assertEquals(2, ui.panes.size)
        }
        row(Command.LIST_RENAME) {
            focusRow(SampleIds.IDLE)
            press(Command.LIST_RENAME)
            assertEquals(SampleIds.IDLE, ui.list.renaming)
            chord(Key.Escape)
            assertNull(ui.list.renaming)
        }
        row(Command.LIST_PIN) { press(Command.LIST_PIN); assertEquals(SampleIds.IDLE, sent().filterIsInstance<PinChat>().last().chatId) }
        row(Command.LIST_MARK_UNREAD) { press(Command.LIST_MARK_UNREAD); assertEquals(SampleIds.IDLE, sent().filterIsInstance<MarkUnread>().last().chatId) }
        row(Command.LIST_DELETE) {
            press(Command.LIST_DELETE)
            assertEquals(Surface.Dialog(DeleteChatDialog(SampleIds.IDLE)), ui.surface)
            settleSurface()
        }
        row(Command.LIST_MENU) { focusRow(SampleIds.IDLE); press(Command.LIST_MENU); assertEquals(Surface.RowMenu(SampleIds.IDLE), ui.surface); settleSurface() }
        row(Command.LIST_MENU_KEY) { focusRow(SampleIds.IDLE); press(Command.LIST_MENU_KEY); assertEquals(Surface.RowMenu(SampleIds.IDLE), ui.surface); settleSurface() }
        row(Command.LIST_EXPAND) {
            focusRow(SampleIds.HELPERS)
            press(Command.LIST_EXPAND)
            assertTrue(SampleIds.HELPERS in ui.list.expandedHelpers)
        }
        row(Command.LIST_COLLAPSE) {
            focusRow(SampleIds.HELPERS)
            press(Command.LIST_COLLAPSE)
            assertFalse(SampleIds.HELPERS in ui.list.expandedHelpers)
        }
    }

    // ---- Rule 52: found by key, not by the character typed ----

    /** A key event as a Hebrew keyboard layout makes it: the physical [key] with a Hebrew [char] as the typed character. */
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    private fun AppTest.layoutKey(key: Key, char: Char, ctrl: Boolean) {
        val scene = (compose as androidx.compose.ui.test.DesktopComposeUiTest).scene
        for (type in listOf(androidx.compose.ui.input.key.KeyEventType.KeyDown, androidx.compose.ui.input.key.KeyEventType.KeyUp)) {
            scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key, type, codePoint = char.code, isCtrlPressed = ctrl))
        }
        advance(0)
    }

    @Test
    fun `commands are found by key, not by the character typed an event with a Hebrew character and the key of K opens the palette`() = appTest(busyNode) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        // Ctrl with the K key on a Hebrew layout types 'ל' (U+05DC).
        layoutKey(Key.K, '\u05DC', ctrl = true)
        assertTrue("the palette opens", ui.surface is Surface.Palette)
        settleSurface()
        // The reverse: the L key that types a Latin 'k' is not the palette.
        layoutKey(Key.L, 'k', ctrl = true)
        assertNull("the character does not count", ui.surface)
        // And the other global keys on that layout: Ctrl+B (the character is 'נ' there).
        layoutKey(Key.B, '\u05E0', ctrl = true)
        assertFalse("Ctrl+B hid the list", ui.listVisible)
    }

    // ---- Rule 53: dialogs ----

    private class DialogCase(val name: String, val tag: String, val screen: Screen = Screen.Main, val kind: () -> dev.androidagent.desktop.app.DialogKind)

    private val dialogCases: List<DialogCase> = listOf(
        DialogCase("stop all", dev.androidagent.desktop.overlays.OverlaysTags.stopAllDialog) { StopAllDialog },
        DialogCase("delete", dev.androidagent.desktop.overlays.OverlaysTags.deleteDialog) { DeleteChatDialog(SampleIds.DONE) },
        DialogCase("quit", dev.androidagent.desktop.overlays.OverlaysTags.quitDialog) { QuitDialog },
        DialogCase("restart", dev.androidagent.desktop.overlays.OverlaysTags.restartDialog) { dev.androidagent.desktop.overlays.RestartToUpdateDialog },
        DialogCase("full access", dev.androidagent.desktop.chips.ChipsTags.fullAccessDialog) { dev.androidagent.desktop.chips.FullAccessDialog(SampleIds.IDLE) },
        DialogCase("sign out", dev.androidagent.desktop.settings.SettingsTags.dialog, Screen.Settings(dev.androidagent.desktop.app.SettingsSection.ENGINES)) {
            dev.androidagent.desktop.settings.SettingsConfirm.SignOutEngine(dev.androidagent.node.Engine.CODEX)
        },
        DialogCase("remove account", dev.androidagent.desktop.settings.SettingsTags.dialog, Screen.Settings(dev.androidagent.desktop.app.SettingsSection.ENGINES)) {
            dev.androidagent.desktop.settings.SettingsConfirm.RemoveAccount("account-work")
        },
        DialogCase("clear memory", dev.androidagent.desktop.settings.SettingsTags.dialog, Screen.Settings(dev.androidagent.desktop.app.SettingsSection.MEMORY)) {
            dev.androidagent.desktop.settings.SettingsConfirm.ClearMemory
        },
        DialogCase("restore backup", dev.androidagent.desktop.settings.SettingsTags.dialog, Screen.Settings(dev.androidagent.desktop.app.SettingsSection.MEMORY)) {
            dev.androidagent.desktop.settings.SettingsConfirm.RestoreBackup("backup-1")
        },
        DialogCase("withdraw consent", dev.androidagent.desktop.settings.SettingsTags.dialog, Screen.Settings(dev.androidagent.desktop.app.SettingsSection.PRIVACY)) {
            dev.androidagent.desktop.settings.SettingsConfirm.WithdrawConsent
        },
    )

    private fun AppTest.actions(): Int = sent().count { it.javaClass.simpleName !in setOf("SaveDraft", "MarkSeen", "OpenSettings") }

    @Test
    fun `in every dialog Enter is the primary action and Esc dismisses, destructive ones open on Cancel`() {
        val ready = { _: kotlinx.coroutines.CoroutineScope ->
            SampleNodes.busy().apply { setState { it.copy(update = it.update.copy(phase = dev.androidagent.node.UpdatePhase.READY, version = "2.5.0")) } }
        }
        val kinds = dialogCases.map { it.kind() }
        assertEquals("every kind of dialog is in the walk", kinds.size, kinds.toSet().size)
        for (case in dialogCases) {
            appTest(ready) {
                ui.openChat(SampleIds.IDLE)
                advance(0)
                ui.screen = case.screen
                advance(0)
                val cancel = dev.androidagent.desktop.components.ComponentTags.dialogSecondary(case.tag)
                val primary = dev.androidagent.desktop.components.ComponentTags.dialogPrimary(case.tag)
                fun open() {
                    ui.open(Surface.Dialog(case.kind()))
                    advance(0)
                    advance(0)
                }
                fun gone() {
                    advance(MikeMotion.menuOut.toLong() + 100)
                }
                val before = actions()
                // Opens on Cancel; Enter there is Cancel: closed, nothing done.
                open()
                assertTrue("${case.name}: opens on Cancel", focused(cancel))
                chord(Key.Enter)
                assertNull("${case.name}: Enter on Cancel closes", ui.surface)
                gone()
                assertEquals("${case.name}: and does nothing", before, actions())
                // Esc dismisses.
                open()
                chord(Key.Escape)
                assertNull("${case.name}: Esc dismisses", ui.surface)
                gone()
                assertEquals("${case.name}: and does nothing", before, actions())
                // Tab to the primary button; Enter runs it and the dialog goes.
                open()
                chord(Key.Tab)
                assertTrue("${case.name}: Tab reaches the primary button", focused(primary))
                chord(Key.Enter)
                assertNull("${case.name}: Enter on the primary button closes", ui.surface)
                assertEquals("${case.name}: and the action went", before + 1, actions())
            }
        }
    }

    // ---- Rule 54: the focus ring ----

    @Test
    fun `every focusable node of every gallery case shows the focus ring when focused by keyboard`() {
        val (missing, hidden) = FocusRingWalk.run()
        assertEquals("focusable nodes with no focus ring: case, tag or text", emptyList<String>(), missing)
        assertEquals("focused by keyboard, and no ring shown", emptyList<String>(), hidden)
    }

    @Test
    fun `after a rename is dismissed the focus is still in the pane so pane keys work`() = appTest(busyNode) {
        ui.openChat(SampleIds.IDLE)
        advance(0)
        chord(Key.F2)
        assertTrue("the title is a field", exists(PaneTags.renameField(0)))
        chord(Key.Escape)
        assertFalse(exists(PaneTags.renameField(0)))
        chord(Key.F, ctrl = true)
        assertNotNull("Ctrl+F still opens the find bar", ui.panes[0].find)
    }

    // ---- DESIGN section 6, focus rules ----

    /** The tags of the focused node and of every node above it, innermost first. */
    private fun AppTest.focusChain(): List<String> {
        val node = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("focused") {
            it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true
        }, useUnmergedTree = true).fetchSemanticsNodes().lastOrNull() ?: return emptyList()
        return generateSequence(node) { it.parent }.mapNotNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) }.toList()
    }

    /** What has the focus says what it is: its own name or words, or those of the parts it is read with. */
    private fun AppTest.focusNamed(): Boolean {
        val config = compose.onAllNodes(androidx.compose.ui.test.isFocused()).fetchSemanticsNodes().lastOrNull()?.config ?: return true
        val properties = androidx.compose.ui.semantics.SemanticsProperties
        return config.getOrNull(properties.ContentDescription).orEmpty().any { it.isNotBlank() } ||
            config.getOrNull(properties.Text).orEmpty().any { it.text.isNotBlank() } || config.contains(properties.EditableText)
    }

    private fun regionOf(chain: List<String>): String? = when {
        chain.none { it == ShellTags.pane(0) } -> null
        chain.any { it.startsWith("chips:") } -> "chips"
        chain.any { it.startsWith("composer:") } -> "composer"
        chain.any { it.startsWith("dock:") } -> "dock"
        chain.any { it.startsWith("messages:") } -> "messages"
        chain.any { it.startsWith("pane:") } -> "header"
        else -> "other"
    }

    @Test
    fun `Tab goes round the whole window, both ways, and is never kept in the composer`() = appTest(busyNode) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        for (shift in listOf(false, true)) {
            val met = mutableSetOf<String>()
            var bare = false
            val nameless = mutableSetOf<String>()
            repeat(120) {
                chord(Key.Tab, shift = shift)
                advance(200)
                if (!focusNamed()) nameless += focusChain().take(3).toString()
                bare = bare || focusChain().firstOrNull() in listOf(ShellTags.list, ShellTags.pane(0))
                met += regionOf(focusChain()) ?: if (focusChain().any { it.startsWith("list:") }) "list" else "outside"
            }
            assertTrue("shift $shift met only $met", met.containsAll(listOf("list", "header", "messages", "composer", "chips")))
            assertFalse("a region itself was a stop, with nothing to see", bare)
            assertEquals("stops with no name for a screen reader", emptySet<String>(), nameless)
        }
    }

    @Test
    fun `Tab order in a pane is header, messages, dock, composer, chips, and reversed order with Shift`() = appTest(busyNode) {
        // A working chat: its dock holds the queue, and its chips are enabled.
        ui.openChat(SampleIds.WORKING)
        advance(0)
        advance(DockCardKeys.ARM_MILLIS + 100)
        assertTrue("the composer starts with the focus", focused(ComposerTags.field(0)))
        /**
         * The regions met by Tab (or Shift+Tab) from where the focus is, one entry per run of stops, until the focus
         * leaves the pane or reaches [until].
         */
        fun walk(shift: Boolean, until: String? = null): List<String> {
            val seen = mutableListOf(regionOf(focusChain()) ?: "outside")
            repeat(80) {
                if (seen.last() == until) return seen
                chord(Key.Tab, shift = shift)
                val region = regionOf(focusChain()) ?: "outside"
                if (region == "outside") return seen
                if (seen.last() != region) seen += region
            }
            return seen
        }
        val order = listOf("header", "messages", "dock", "composer", "chips")
        // Back from the composer to the header: the reverse of the forward order.
        val back = walk(shift = true, until = "header")
        assertEquals("Shift+Tab from the composer: $back", listOf("composer", "dock", "messages", "header"), back.filter { it != "other" })
        // And forward from the header over the whole pane, until the focus leaves it after the chips.
        val forwards = walk(shift = false)
        assertEquals("Tab from the header: $forwards", order, forwards.filter { it != "other" })
        // One Shift+Tab from the chips is the composer: the pair of Tab from the composer.
        chord(Key.Tab, shift = true)
        assertTrue("Shift+Tab from outside the pane's end comes back into the pane", regionOf(focusChain()) != null)
    }
}
