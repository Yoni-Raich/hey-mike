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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.FindModel
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.pane.PaneHeader
import dev.androidagent.desktop.pane.PaneState
import dev.androidagent.desktop.pane.screen
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.SampleHelpers
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatState
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.RunStage
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes

/**
 * The pictures of the pane header and the pane states (task B4, states P01 to P08, P24, P25,
 * P28, P29, P30, P32), against mockups 01, 05, 09 and 14. The whole-window cases open one chat;
 * the part cases draw headers alone, stacked, at a pane's width.
 */
object PaneCases : CaseList {
    /** A pane's width beside the list (1440 − 320), and a narrow pane. */
    private fun stack(count: Int, extra: Int = 0) = Frame.Part(
        DpSize(1152.dp, (count * 56 + extra).dp),
        DpSize(480.dp, (count * 56 + extra).dp),
    )

    /** One header per chat of [ids], each in its own pane model, top to bottom. */
    @Composable
    private fun Arranged.headers(ids: List<String>) {
        val state by client.state.collectAsState()
        Column(Modifier.fillMaxWidth()) {
            ids.forEachIndexed { i, id ->
                val summary = state.chats.firstOrNull { it.id == id } ?: return@forEachIndexed
                val pane = remember(id) { PaneModel(id) }
                val chat by remember(id) { client.chat(id) }.collectAsState()
                PaneHeader(summary, chat, pane, i, client, ui, env)
            }
        }
    }

    private fun Arranged.withModel(chatId: String, model: String, effort: String?) =
        node.setChat(chatId) { it.copy(selection = it.selection.copy(model = model, effort = effort)) }

    override val all: List<ScreenCase> = listOf(
        appCase(
            "pane/header-folder", listOf("P01", "P03", "P07"),
            listOf(
                "Mockup 01 `.ph`: header 56 high, a line under it; the title 16/24 SemiBold (here Hebrew: it reads right to left, aligned to the right).",
                "The place line 12/16 text-3: folder icon, the path left to right (C:\\Users\\me\\projects\\recipe-box), · Codex · Codex standard · High.",
                "The pill on working-bg in working blue with the turning arc: Working · 1:00; then Stop (outlined, square icon, 28 high), the side-area button, the split (+) and ⋯.",
                "Narrow (640): the list button at the start with its amber count; the pill shows only 1:00; no split button.",
            ),
            arrange = {
                withModel(SampleIds.WORKING, "codex-standard", "high")
                ui.openChat(SampleIds.WORKING)
            },
        ),
        appCase(
            "pane/header-general", listOf("P02", "P06"),
            listOf(
                "A general chat: the place line says General chat · Claude · Claude deep · High, no folder icon (DESIGN §4.2).",
                "The pill in needs amber on needs-bg with the ? glyph: Asks you (mockup 05-B).",
            ),
            arrange = {
                withModel(SampleIds.QUESTION, "claude-deep", "high")
                ui.openChat(SampleIds.QUESTION)
            },
        ),
        appCase(
            "pane/pills", listOf("P03", "P04", "P05", "P06", "P07"),
            listOf(
                "One header per run, top to bottom: Working · 1:00 (blue); Starting… (blue, still arc); Stopping… (amber, Stop disabled); Waiting for approval (amber !); Asks you; Waiting for your answer (panel); Stop not confirmed (amber ring ?).",
                "Then an idle chat: no pill, no Stop; then a stage this build does not know: a plain grey In progress pill, Stop shown.",
                "Every Stop sits 6 after its pill; a disabled Stop is faded; the buttons line up on the end edge.",
            ),
            node = {
                SampleNodes.busy().apply {
                    setChat(SampleIds.DONE) { it.copy(run = it.run.copy(stage = RunStage.UNKNOWN, result = null, startedAt = SampleNodes.NOW - 30_000), composer = it.composer.copy(canStop = true)) }
                }
            },
            frame = stack(9),
            content = {
                headers(
                    listOf(
                        SampleIds.WORKING, SampleIds.STARTING, SampleIds.STOPPING, SampleIds.APPROVAL, SampleIds.QUESTION,
                        SampleIds.PANEL, SampleIds.STOP_UNCONFIRMED, SampleIds.IDLE, SampleIds.DONE,
                    ),
                )
            },
        ),
        appCase(
            "pane/stopping", listOf("P05"),
            listOf(
                "Mockup 14: a stopping chat. The pill Stopping… in amber; Stop is shown but disabled (faded, no hover); its tooltip on focus says Stopping….",
            ),
            arrange = { ui.openChat(SampleIds.STOPPING) },
        ),
        appCase(
            "pane/esc-hint", listOf("P07"),
            listOf(
                "The first Esc of two (DESIGN §5.4): the pill's place holds Press Esc again to stop in needs amber on needs-bg; Stop still beside it.",
            ),
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.panes[0].escArmedAt = SampleNodes.NOW
            },
        ),
        appCase(
            "pane/menu", listOf("P08"),
            listOf(
                "The ⋯ menu under its button, raised, radius 12: Rename F2 · Unpin (the chat is pinned) · Open in new pane Ctrl \\ · Find in chat Ctrl F · | · Compact (disabled: the chat runs) · Open folder in Explorer · Copy chat ID · | · Delete in failed red, disabled while the chat works.",
            ),
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.open(Surface.PaneMenu(0))
            },
        ),
        appCase(
            "pane/menu-idle", listOf("P08"),
            listOf(
                "The menu of an idle general chat: Pin, Compact enabled, no Explorer item, Delete enabled.",
            ),
            arrange = {
                ui.openChat(SampleIds.IDLE)
                ui.open(Surface.PaneMenu(0))
            },
        ),
        appCase(
            "pane/rename", listOf("P01"),
            listOf(
                "Rename in place: the title is a field 28 high with the title selected, 16/24 SemiBold; the place line stays under it.",
            ),
            arrange = {
                ui.openChat(SampleIds.IDLE)
                val title = "Book club reading list"
                ui.panes[0].screen.renaming = true
                ui.panes[0].screen.renameText = TextFieldValue(title, TextRange(0, title.length))
            },
        ),
        appCase(
            "pane/long-title", listOf("P01"),
            listOf(
                "A 140-character title ends with … on one line; a mixed Hebrew and English title reads in its own direction.",
                "A long folder path is shortened in the middle, keeping the drive and the folder's name.",
            ),
            node = {
                SampleNodes.edgeCases().apply {
                    setChat(SampleIds.EDGE_LONG_TITLE) {
                        it.copy(summary = it.summary!!.copy(folder = ChatFolder("C:\\Users\\me\\projects\\clients\\northwind\\archive-2026\\worktrees\\a11y-rebind", "a11y-rebind")))
                    }
                }
            },
            frame = stack(2),
            content = { headers(listOf(SampleIds.EDGE_LONG_TITLE, SampleIds.EDGE_MIXED_TITLE)) },
        ),
        appCase(
            "pane/loading", listOf("P24"),
            listOf(
                "A chat being read: under the header three quiet skeleton lines in the message column (a bubble-coloured one at the end edge, two sunken reply lines); no pill.",
            ),
            arrange = { ui.openChat(SampleIds.LOADING) },
        ),
        appCase(
            "pane/gone", listOf("P25"),
            listOf(
                "A chat deleted while open: the header has no pill and no Stop; under it one centred text-2 line This chat no longer exists. The shell closes the pane on the next frame.",
            ),
            frame = stack(1, extra = 140),
            content = {
                val state by client.state.collectAsState()
                val summary = state.chats.first { it.id == SampleIds.WORKING }
                val pane = remember { PaneModel(SampleIds.WORKING) }
                val gone = remember { ChatState(chatId = SampleIds.WORKING, gone = true) }
                Column(Modifier.fillMaxWidth()) {
                    PaneHeader(summary, gone, pane, 0, client, ui, env)
                    PaneState(summary, gone, pane, client, ui, env)
                }
            },
        ),
        appCase(
            "pane/compacting", listOf("P30"),
            listOf(
                "Compacting: a quiet banner on surface with a line, radius 12, 36 high, in the message column: the still arc and Compacting the conversation · 0:12.",
            ),
            arrange = {
                node.setChat(SampleIds.IDLE) {
                    it.copy(compactingSince = SampleNodes.NOW - 12_000, composer = it.composer.copy(blocked = ComposerBlock.COMPACTING, canSubmit = false))
                }
                ui.openChat(SampleIds.IDLE)
            },
        ),
        appCase(
            "pane/folder-gone", listOf("P32"),
            listOf(
                "Mockup 14 card: surface, radius 16, padding 14/16: the amber warning, The folder C:\\Users\\me\\projects\\old-site is gone. (600 14/20, the path left to right), Mike cannot work in this chat. in text-2, and the primary Choose a new folder.",
                "On the place line the path is amber with a warning icon.",
            ),
            arrange = {
                node.setChat(SampleIds.FOLDER_MISSING) { it.copy(composer = it.composer.copy(canChangeFolder = true)) }
                ui.openChat(SampleIds.FOLDER_MISSING)
            },
        ),
        appCase(
            "pane/folder-gone-sent", listOf("P32"),
            listOf(
                "The sample as it is (a chat that has sent its messages, canChangeFolder false): the same block with no button.",
            ),
            arrange = { ui.openChat(SampleIds.FOLDER_MISSING) },
        ),
        appCase(
            "pane/helper-cards", listOf("P29"),
            listOf(
                "A parent with two subagents: a card on surface, radius 12, headed 2 SUBAGENTS (overline) with `1 needs you · 1 working`, then one row each, the one that needs you first: the glyph (amber ?, blue arc), the title, Needs you · its question / Working · Reading page 2 of 5, the time, and a quiet Stop with the square icon.",
                "The header pill: Working · 11:00.",
            ),
            arrange = { ui.openChat(SampleIds.HELPERS) },
        ),
        appCase(
            "pane/subagents-20", listOf("P29"),
            listOf("20 subagents: three rows, the ones that need you first, and `Show all 20` at the end of the heading. The chat keeps its room."),
            arrange = {
                node.setChat(SampleIds.HELPERS) { it.copy(helpers = SampleHelpers.of(20)) }
                ui.openChat(SampleIds.HELPERS)
            },
        ),
        appCase(
            "pane/parent-banner", listOf("P29"),
            listOf(
                "A subagent chat: under the header a banner on surface, radius 12, 36 high: a back arrow, Subagent of Compare three phone plans, and Open at the end.",
            ),
            arrange = { ui.openChat(SampleIds.HELPER_A) },
        ),
        appCase(
            "pane/find", listOf("P28"),
            listOf(
                "Mockup 14 `.find`: the find bar at the pane's top end, 8 under the header, 16 from the edge, raised with a shadow, radius 10, 40 high: search icon, story, 2 of 3 in text-3, previous, next, close.",
                "It lies over the messages and takes no room.",
            ),
            arrange = {
                ui.openChat(SampleIds.IDLE)
                ui.panes[0].find = FindModel(TextFieldValue("story")).apply { current = 1 }
            },
        ),
        appCase(
            "pane/find-none", listOf("P28"),
            listOf(
                "The find bar with no match: zebra, No results, previous and next faded (disabled).",
            ),
            arrange = {
                ui.openChat(SampleIds.IDLE)
                ui.panes[0].find = FindModel(TextFieldValue("zebra"))
            },
        ),
    )
}
