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

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.testkit.SampleIds

/**
 * The shell's layout states (W03 to W07, task A7) on `SampleNodes.busy()` with the stub slots:
 * each slot is a labelled box, so the pictures show where the regions sit and how wide they are.
 */
object ShellCases : CaseList {
    private val medium = Frame.SizedWindow(DpSize(1100.dp, 800.dp))
    private val narrow = Frame.SizedWindow(DpSize(800.dp, 900.dp))
    private val wideTwo = Frame.SizedWindow(DpSize(1600.dp, 900.dp))

    override val all: List<ScreenCase> = listOf(
        appCase(
            "shell/wide", listOf("W03"),
            listOf(
                "Wide: the list 288 at the start edge, one pane, the side area 360 at the end edge; hairline splitters between.",
                "The list is ChatList above ListFooter; the pane is PaneHeader, PaneState, EngineNotice, MessageList, Dock, Composer with its chips.",
                "MessageList's column is at most 760 and centred in the pane.",
                "In Hebrew the whole window is mirrored: the list on the right, the side area on the left.",
                "Narrow (640): the list is a drawer, closed; the header shows the list button with the needs-you count; the side area lies over the pane.",
            ),
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.side.open = true
            },
        ),
        appCase(
            "shell/medium", listOf("W05"),
            listOf(
                "1100x800: the list docked, one pane taking the rest (812), the side area as a 360 sheet over the pane's end edge, with a shadow.",
                "The pane keeps its full width under the sheet.",
                "In Hebrew the sheet comes from the left edge.",
            ),
            frame = medium,
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.side.open = true
            },
        ),
        appCase(
            "shell/narrow", listOf("W06"),
            listOf(
                "800 and 640 wide: one pane fills the window; no list; the drawer is closed.",
                "The pane header starts with the list button and the count of chats that need you.",
                "In Hebrew the button is at the right end of the header.",
            ),
            frame = narrow,
            arrange = { ui.openChat(SampleIds.WORKING) },
        ),
        appCase(
            "shell/narrow-drawer-open", listOf("W06"),
            listOf(
                "The drawer, 320 wide, lies over the pane from the start edge, on a scrim that dims the rest.",
                "Inside it, ChatList above ListFooter, as when docked.",
                "In Hebrew the drawer comes from the right edge.",
            ),
            frame = narrow,
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.drawerOpen = true
            },
        ),
        appCase(
            "shell/two-panes", listOf("W04"),
            listOf(
                "1600x900: the list and two panes side by side, a splitter between the panes, each pane at least 480.",
                "The focused pane (the second) has a 2 dp accent line along its top.",
                "Narrow: one pane shows, the other folds into a chip in its header.",
            ),
            frame = wideTwo,
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.openChat(SampleIds.QUESTION, newPane = true)
            },
        ),
        appCase(
            "shell/three-panes", listOf("W07"),
            listOf(
                "1440 with three panes: two fit beside the list; the third is folded into a chip with its title in the focused pane's header. Nothing is closed.",
                "Narrow: one pane, two chips.",
                "The focused pane has the accent line on top.",
            ),
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.openChat(SampleIds.QUESTION, newPane = true)
                ui.openChat(SampleIds.DONE, newPane = true)
            },
        ),
        appCase(
            "shell/zoom-200", listOf("W06"),
            listOf(
                "Zoom 200 % on 1440x900: everything twice as large, laid out as a 720-wide window: the list is a drawer, one pane, the side area as a sheet.",
                "No text is cut off without an ellipsis.",
            ),
            arrange = {
                ui.prefs = ui.prefs.copy(zoom = 2f)
                ui.openChat(SampleIds.WORKING)
                ui.side.open = true
            },
        ),
    )
}
