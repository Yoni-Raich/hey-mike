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


package dev.androidagent.desktop.gallery.cases

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.side.BlankChatPane
import dev.androidagent.desktop.side.SideArea
import dev.androidagent.desktop.side.sideScreen
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.SampleHelpers
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineDefault
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RecentFolder
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.testkit.SampleFiles
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import java.io.File
import java.nio.file.Files

/**
 * The pictures of the side area and the new-chat picker (task B9). Write each with `appCase` (`testing/AppHarness.kt`);
 * ids are `side/<kebab-name>`. When the first case is here, delete the line `"side"` from
 * `Inventory.pending`.
 *
 * S01 is drawn as text (ruling 11): a step's whole text, no exit chip, no diff.
 */
object SideCases : CaseList {
    private val sideFrame = Frame.Part(DpSize(360.dp, 900.dp), DpSize(300.dp, 720.dp))
    private val paneFrame = Frame.Part(DpSize(820.dp, 560.dp), DpSize(480.dp, 560.dp))

    /** One folder for every picture's sample files. */
    private val folder: File by lazy { Files.createTempDirectory("mike side cases").toFile().also { it.deleteOnExit() } }

    private fun withFiles(): ScriptedNode = SampleNodes.busy().also { SampleFiles.install(it, folder) }

    private fun step(id: String, text: String, state: String = MessageState.COMPLETE) =
        ChatMessageView(id = id, role = MessageRole.TOOL, text = text, createdAt = SampleNodes.NOW, state = state)

    private fun ask(id: String, text: String) = ChatMessageView(id = id, role = MessageRole.USER, text = text, createdAt = SampleNodes.NOW)

    /** A chat that ran two turns: reading, a failed test run with its output, a change, and a step still running. */
    private val steps = listOf(
        ask("u1", "Why does the sign-up form accept an empty age?"),
        step("s1", "Read src/AgeField.kt"),
        step("s2", "Ran git log -5 --oneline\n9f1c2d4 Age field: trim input\n3b7e019 Sign-up: first version"),
        ask("u2", "Fix it and run the tests"),
        step(
            "s3",
            "Ran ./gradlew :signup:test --tests \"*AgeFieldTest\"\n> Task :signup:compileKotlin UP-TO-DATE\n> Task :signup:test\n" +
                "AgeFieldTest > emptyAgeIsRejected FAILED\n    expected: null\n    but was: 0\n2 tests completed, 1 failed",
            MessageState.FAILED,
        ),
        step("s4", "Changed src/AgeField.kt: an empty field gives null"),
        step("s5", "Running ./gradlew :signup:test -Prepeat=20", MessageState.STREAMING),
    )

    private fun Arranged.showSide(chatId: String, tab: SideTab) {
        ui.openChat(chatId)
        ui.side.open = true
        ui.side.tab = tab
    }

    /** The side area alone, for the focused pane's chat. */
    @Composable
    private fun Arranged.side(modifier: Modifier = Modifier.fillMaxSize()) {
        val state by client.state.collectAsState()
        val pane = ui.focused
        val flow = remember(pane?.chatId) { pane?.let { client.chat(it.chatId) } }
        val chat = flow?.collectAsState()?.value
        SideArea(state, chat, pane, client, ui, env, modifier)
    }

    override val all: List<ScreenCase> = listOf(
        appCase(
            "side/activity", listOf("S01"),
            listOf(
                "Wide: the side area docked at the end edge, 360, on chrome; tabs Activity · Files · Details (44 high), Activity underlined in accent, Close at the end.",
                "Steps newest turn first: the turn's ask in text-3 over its steps; each step one line, 30 high, left to right, shortened in the middle.",
                "The failed test run is in failed red and selected (selected fill); the running step is in working blue.",
                "Under the selected step: a card on the canvas with OUTPUT and the whole text in mono 12/18 on sunken, left to right, then Copy.",
            ),
            arrange = {
                node.setChat(SampleIds.IDLE) { it.copy(messages = steps) }
                showSide(SampleIds.IDLE, SideTab.ACTIVITY)
                ui.side.selectedStep = "s3"
            },
        ),
        appCase(
            "side/activity-empty", listOf("S01"),
            listOf("A chat with no steps: `Nothing yet` in text-3, centred under the tabs.", "The tab row's line runs under the whole row, the Close button included."),
            frame = sideFrame,
            arrange = { showSide(SampleIds.DONE, SideTab.ACTIVITY) },
        ) { side() },
        appCase(
            "side/files", listOf("S02"),
            listOf(
                "Files of the working chat's project: the filter field (search icon), `8 files · 6 changed`.",
                "The tree: docs and src first (folders, 13 Medium), then the files; 16 deeper per level; names whole, a Hebrew name in its own direction.",
                "Marks at the end edge in mono: A done teal, M working blue, D failed red; the deleted file is struck through; the file with an unknown change has no mark.",
            ),
            node = ::withFiles,
            arrange = { showSide(SampleIds.WORKING, SideTab.FILES) },
        ),
        appCase(
            "side/files-filter", listOf("S02"),
            listOf("The filter `age` keeps src and its three Age files; the count says `3 of 8 files`.", "The field shows the typed text and its icon."),
            node = ::withFiles,
            frame = sideFrame,
            arrange = {
                showSide(SampleIds.WORKING, SideTab.FILES)
                ui.sideScreen.filesOf(SampleIds.WORKING).filter = TextFieldValue("age")
            },
        ) { side() },
        appCase(
            "side/files-empty", listOf("S02"),
            listOf("A chat whose folder lists nothing: `No files changed` centred, the filter field still on top."),
            frame = sideFrame,
            arrange = { showSide(SampleIds.IDLE, SideTab.FILES) },
        ) { side() },
        appCase(
            "side/files-failed", listOf("S02"),
            listOf("A failed listing: the node's sentence (English, left to right) and a small `Try again` with the refresh icon."),
            node = {
                SampleNodes.busy().also { n ->
                    n.onQuery { q -> if (q is Query.Files) QueryResult.Failed(RefusalCode.FAILED, "The folder could not be read.") else null }
                }
            },
            frame = sideFrame,
            arrange = { showSide(SampleIds.WORKING, SideTab.FILES) },
        ) { side() },
        appCase(
            "side/details", listOf("S03"),
            listOf(
                "Details of a chat: RUNS ON `This computer · Desk`, FOLDER, ENGINE with the model under it, THREAD ID mono, CHAT ID mono, CREATED, LAST ACTIVE; each id with a copy button.",
            ),
            arrange = {
                node.setChat(SampleIds.HELPERS) { it.copy(engineThreadId = "019a7c3e-5d21-7f40-9b8e-2c61f0d4a913", selection = it.selection.copy(model = "codex-standard", effort = "high")) }
                showSide(SampleIds.HELPERS, SideTab.DETAILS)
            },
        ),
        appCase(
            "side/details-project", listOf("S03"),
            listOf(
                "A project chat: the folder's name over its path (left to right, shortened in the middle).",
                "A chat that has not run yet shows `Not started yet` for the thread id.",
            ),
            frame = sideFrame,
            arrange = { showSide(SampleIds.WORKING, SideTab.DETAILS) },
        ) { side() },
        appCase(
            "side/subagents", listOf("S03"),
            listOf(
                "Four tabs fit in 360: Activity · Files · Details · Subagents. Under them This chat / All chats, then `1 needs you · 1 working` with Stop all working.",
                "Needs you (amber) before Working, each with its count; a row: glyph, title, time, state · engine, last step or question, and Stop.",
                "Read plan B is open: Started by, Task, Model, then Answer in its chat (filled), Stop, Files.",
            ),
            arrange = {
                showSide(SampleIds.HELPERS, SideTab.SUBAGENTS)
                ui.sideScreen.openSubagents = setOf("helper-b")
            },
        ),
        appCase(
            "side/subagents-1", listOf("S03"),
            listOf("One subagent that is done, open: its result as a selectable text; Open chat, Files, Start again; no Stop and no Stop all working."),
            frame = sideFrame,
            arrange = {
                node.setChat(SampleIds.HELPERS) { it.copy(helpers = SampleHelpers.of(12).filter { h -> h.status == HelperStatus.COMPLETED }.take(1)) }
                showSide(SampleIds.HELPERS, SideTab.SUBAGENTS)
                ui.sideScreen.openSubagents = setOf(node.state.value.helpers.first().id)
            },
        ) { side() },
        appCase(
            "side/subagents-5", listOf("S03"),
            listOf("Five subagents, one in each main state; a Hebrew title and a Hebrew step read right to left inside the row."),
            frame = sideFrame,
            arrange = {
                node.setChat(SampleIds.HELPERS) { it.copy(helpers = SampleHelpers.of(5)) }
                showSide(SampleIds.HELPERS, SideTab.SUBAGENTS)
            },
        ) { side() },
        appCase(
            "side/subagents-20", listOf("S03"),
            listOf("Twenty subagents: four groups, scrolling; long titles take two lines and end in …; every state has its word and its glyph."),
            frame = sideFrame,
            arrange = {
                node.setChat(SampleIds.HELPERS) { it.copy(helpers = SampleHelpers.of(20)) }
                showSide(SampleIds.HELPERS, SideTab.SUBAGENTS)
            },
        ) { side() },
        appCase(
            "side/subagents-empty", listOf("S03"),
            listOf("No chat has a subagent: one quiet sentence in the middle."),
            node = SampleNodes::empty,
            frame = sideFrame,
            arrange = {
                ui.side.open = true
                ui.side.tab = SideTab.SUBAGENTS
            },
        ) { side() },
        appCase(
            "side/overlay-medium", listOf("S01", "S03"),
            listOf(
                "1100 wide: the side area is a 360 sheet over the pane's end edge with a shadow; the pane keeps its width under it.",
                "Narrow (640): the sheet over the single pane.",
            ),
            frame = Frame.SizedWindow(DpSize(1100.dp, 800.dp)),
            arrange = {
                node.setChat(SampleIds.IDLE) { it.copy(messages = steps) }
                showSide(SampleIds.IDLE, SideTab.ACTIVITY)
                ui.side.selectedStep = "s2"
            },
        ),
        appCase(
            "side/picker", listOf("N01", "N02"),
            listOf(
                "A dialog over a scrim, at most 560 wide: `Where should Mike work?` (20/28 SemiBold) and its line, both centred.",
                "Rows 52 high, radius 10: General chat, recipe-box (chosen: accent border, tint, radio dot; it is the focused chat's folder), garden-planner, Choose a folder… with `Ctrl O`.",
                "Each folder: its name, the path in text-3 left to right, and `1 min ago` at the end edge.",
                "Under the rows: Engine [Codex ▾] and Model [Codex standard · High]; then Cancel and Start chat (Enter).",
            ),
            arrange = {
                node.setState { it.copy(settings = it.settings.copy(engineDefaults = mapOf(Engine.CODEX to EngineDefault("codex-standard", "high")))) }
                ui.openChat(SampleIds.WORKING)
                ui.open(Surface.NewChat)
            },
        ),
        appCase(
            "side/picker-missing-folder", listOf("N01"),
            listOf(
                "A recent folder that is gone (old-site): faded, `Folder missing` in failed red at the end edge, no radio dot; General chat chosen.",
                "Five folders at most, the latest first; the long path is shortened in the middle, keeping the drive and the folder's name.",
            ),
            arrange = {
                node.setState {
                    it.copy(
                        recentFolders = it.recentFolders + listOf(
                            RecentFolder("C:\\Users\\me\\projects\\old-site", "old-site", SampleNodes.NOW - 3 * 60 * 60_000L),
                            RecentFolder("C:\\Users\\me\\AppData\\Local\\Temp\\scratch\\experiments\\2026\\december\\t3code-src", "t3code-src", SampleNodes.NOW - 26 * 60 * 60_000L),
                            RecentFolder("D:\\שולחן העבודה\\טיול לאילת", "טיול לאילת", SampleNodes.NOW - 5 * 24 * 60 * 60_000L),
                            RecentFolder("D:\\Archive\\older", "older", SampleNodes.NOW - 40 * 24 * 60 * 60_000L),
                        ),
                    )
                }
                ui.openChat(SampleIds.IDLE)
                ui.open(Surface.NewChat)
            },
        ),
        appCase(
            "side/picker-engine-missing", listOf("N02"),
            listOf(
                "The engine menu open under the chip: Codex checked with its account `personal`; Claude faded with `Not installed`, not choosable.",
                "The menu sits above the dialog and its scrim.",
            ),
            arrange = {
                node.setState { state ->
                    state.copy(engines = state.engines.map { if (it.kind == Engine.CLAUDE) it.copy(runtime = RuntimeView(stage = RuntimeStage.MISSING), signIn = SignIn.SignedOut) else it })
                }
                ui.openChat(SampleIds.IDLE)
                ui.open(Surface.NewChat)
                ui.sideScreen.picker.engineMenuOpen = true
            },
        ),
        appCase(
            "side/picker-refused", listOf("N01"),
            listOf("A refused CreateChat: the picker stays open, the node's sentence in failed red under the engine line; Start chat can be pressed again."),
            frame = Frame.SizedWindow(DpSize(1100.dp, 800.dp)),
            arrange = {
                ui.openChat(SampleIds.IDLE)
                ui.open(Surface.NewChat)
                ui.sideScreen.picker.selected = 1
                ui.sideScreen.picker.refusal = "That folder cannot be used from this computer."
            },
        ),
        appCase(
            "side/blank-pane", listOf("N03"),
            listOf(
                "A blank chat's pane: a round folder mark, `New chat · not started` (16/24 SemiBold), garden-planner over its path (left to right).",
                "Change folder (folder icon) and No folder, small; under them `You can change this until you send the first message.` in text-3.",
            ),
            node = { SampleNodes.edgeCases() },
            frame = paneFrame,
            arrange = { ui.openChat(SampleIds.EDGE_BLANK) },
        ) { blank(SampleIds.EDGE_BLANK) },
        appCase(
            "side/blank-picked-folder", listOf("N03", "N04"),
            listOf(
                "A chat made from Choose a folder… (Ctrl+O) with a folder outside the recent list: its name and its whole path, spaces and Hebrew letters kept, left to right.",
                "General chat variant is not shown here; the folder's buttons are as in blank-pane.",
            ),
            node = {
                SampleNodes.edgeCases().also { n ->
                    n.setChat(SampleIds.EDGE_BLANK) { chat ->
                        chat.copy(summary = chat.summary!!.copy(folder = ChatFolder("D:\\Work\\kitchen plans\\שיפוץ המטבח", "שיפוץ המטבח")))
                    }
                }
            },
            frame = paneFrame,
            arrange = { ui.openChat(SampleIds.EDGE_BLANK) },
        ) { blank(SampleIds.EDGE_BLANK) },
    )

    @Composable
    private fun Arranged.blank(chatId: String) {
        val state by client.state.collectAsState()
        val chat by remember { client.chat(chatId) }.collectAsState()
        val summary = state.chats.firstOrNull { it.id == chatId } ?: return
        BlankChatPane(summary, chat, client, ui, env, Modifier.fillMaxSize())
    }
}
