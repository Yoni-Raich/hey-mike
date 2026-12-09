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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.dock.Dock
import dev.androidagent.desktop.dock.LocalHeldAsking
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.Engine
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode

/**
 * The pictures of the dock: approvals, questions, panels, limits, the queue (task B6): K01 to
 * K08, K10 to K12, K14 to K24. Each card alone at the message column's two widths (a 760 and a
 * 448 frame: the dock keeps 32 and 16 from the frame's edges), and three whole windows.
 */
object DockCases : CaseList {
    override val all: List<ScreenCase> = listOf(
        part(
            "dock/approval-command", listOf("K01", "K07"), SampleIds.APPROVAL, height = 300,
            look = listOf(
                "`surface` card, radius 16, a 1 dp `needs` border; the terminal icon in `needs` and `Mike wants to run a command` 14/20 SemiBold.",
                "The summary in `text-2`; `rm -r build/old` in mono 13/20 on `sunken` with a `line` border, radius 10, left-aligned also in Hebrew.",
                "`In` and the folder path, mono, left to right; in Hebrew the label sits on the right, the path reads `C:\\Users\\…` from its left.",
                "Buttons `Deny N`, `Allow for this chat S` (outlined) and `Allow Y` (filled `primary`), 8 apart; Hebrew: דחייה, אישור לצ'אט הזה, אישור.",
            ),
        ),
        part(
            "dock/approval-files", listOf("K02"), SampleIds.APPROVAL_FILES, height = 300,
            look = listOf(
                "The file icon and `Mike wants to change files`; the two paths each on a line with a file mark, mono, left to right.",
                "Only `Deny` and `Allow`: this approval does not offer `Allow for this chat`.",
            ),
        ),
        part(
            "dock/approval-network", listOf("K03"), SampleIds.APPROVAL_NETWORK, height = 300,
            look = listOf(
                "The globe icon and `Mike wants to use the network`; the summary names the host `rates.example.invalid`.",
                "`Reason:` then the engine's reason in English, left to right.",
            ),
        ),
        part(
            "dock/approval-tool", listOf("K04"), SampleIds.APPROVAL_TOOL, height = 300,
            look = listOf(
                "The tool icon and `Mike wants to use a tool`; the node's title `Use a tool` in `text` above its summary, both English, left to right.",
                "In Hebrew the heading is right-aligned, the English lines left-aligned.",
            ),
        ),
        part(
            "dock/approval-other", listOf("K05", "K07"), SampleIds.APPROVAL_OTHER, height = 300,
            look = listOf(
                "The warning icon and `Mike asks for your approval`; the node's title and summary; `Deny` and `Allow` only (no `Allow for this chat`).",
            ),
        ),
        part(
            "dock/approval-unknown", listOf("K06"), SampleIds.APPROVAL_OTHER, height = 300,
            arrange = {
                node.setChat(SampleIds.APPROVAL_OTHER) {
                    it.copy(run = it.run.copy(approval = it.run.approval!!.copy(kind = ApprovalKind.UNKNOWN, choices = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY, ApprovalChoice.UNKNOWN))))
                }
            },
            look = listOf("A kind this build does not know: the neutral heading, the node's title and summary, `Deny` and `Allow`, nothing more."),
        ),
        part(
            "dock/approval-long-folded", listOf("K08"), SampleIds.EDGE_LONG_APPROVAL, node = SampleNodes::edgeCases, height = 760,
            look = listOf(
                "The command shows its first 12 lines, wrapped where a line is long, never cut with `…`.",
                "Under it `Show all` (quiet, small) and `18 more lines` in `text-3`; Hebrew: הצגת הכול, עוד 18 שורות.",
            ),
        ),
        part(
            "dock/approval-long-unfolded", listOf("K08"), SampleIds.EDGE_LONG_APPROVAL, node = SampleNodes::edgeCases, height = 1400,
            paneSetup = { showAllCard = true },
            look = listOf("All 30 lines, ending `Write-Output \"Archived 26 parts\"`; the button reads `Show less`."),
        ),
        part(
            "dock/approval-typed-answer", listOf("K10"), SampleIds.EDGE_APPROVAL_ANSWERS, node = SampleNodes::edgeCases, height = 300,
            look = listOf(
                "`Or type your answer below · Esc back to typing` at the end of the button row in `text-3` 12/16 (it wraps under the buttons at 448).",
                "The command `Remove-Item \"\$HOME\\Downloads\\*.msi\"` exactly, left to right.",
            ),
        ),
        part(
            "dock/approval-hidden-marks", listOf("K01"), SampleIds.APPROVAL, height = 300,
            arrange = {
                node.setChat(SampleIds.APPROVAL) {
                    it.copy(run = it.run.copy(approval = it.run.approval!!.copy(command = "move report.pdf \u202Efdp.exe\u202C C:\\Temp", workingFolder = "C:\\Users\\me\\projects\\garden\u200Bplanner")))
                }
            },
            look = listOf(
                "The hidden characters of the command and the folder show as `[U+202E]`, `[U+202C]` and `[U+200B]` in `needs` on `needs-bg`.",
                "The command reads `move report.pdf [U+202E]fdp.exe[U+202C] C:\\Temp`, in that order: the override does not turn its end around.",
            ),
        ),
        part(
            "dock/question", listOf("K11", "K12"), SampleIds.QUESTION, height = 400,
            look = listOf(
                "The Hebrew question in 16/24 SemiBold, right-aligned in both windows.",
                "Three options in rows of 36 with a `line` border, radius 10; each number in a 20 box on the right, the Hebrew text beside it.",
                "`O` `Other answer…` in `text-2` below them, laid out from the left in English (its own text) and from the right in Hebrew.",
                "`Skip K` (quiet) and `1–3 to answer · or type below` in `text-3`; Hebrew: דילוג, תשובה במקשים 1–3 · או הקלדה למטה, with `1–3` in that order.",
            ),
        ),
        part(
            "dock/panel", listOf("K14"), SampleIds.PANEL, height = 260,
            look = listOf(
                "`Pick a theme` as the heading, `Which theme should the app use?` in `text-2`.",
                "`Light` outlined and `Dark` filled `primary`: the primary button is marked by its fill.",
            ),
        ),
        part(
            "dock/limit", listOf("K15"), SampleIds.LIMIT, height = 340,
            look = listOf(
                "The clock icon in `needs`, `Codex 5-hour limit reached. Resets at 13:35.` and a 28 close button at the end.",
                "`Continue at 13:35 automatically` with `Your message waits`, on `tint` with an `accent` border; then `Switch to work` and `Use Claude for this chat` on a `line` border.",
                "Hebrew: מכסת 5 השעות של Codex נגמרה. מתאפסת ב-13:35.; the time reads 13:35, not 35:13.",
            ),
        ),
        part(
            "dock/limit-waiting", listOf("K16"), SampleIds.WAITING_FOR_RESET, height = 220,
            look = listOf("`Continues at 12:40` with the clock icon and the close button; `Don't wait` (outlined) under it; Hebrew: ההמשך ב-12:40, בלי המתנה."),
        ),
        part(
            "dock/limit-switching", listOf("K17"), SampleIds.EDGE_LIMIT_SWITCHING, node = SampleNodes::edgeCases, height = 180,
            look = listOf("One line: the working spinner and `Moving on to continue…`; no button, no close."),
        ),
        part(
            "dock/limit-continuing", listOf("K17"), SampleIds.EDGE_LIMIT_CONTINUING, node = SampleNodes::edgeCases, height = 180,
            look = listOf("One line: the working spinner and `Continuing…`; no button, no close."),
        ),
        part(
            "dock/held-stopped", listOf("K18"), SampleIds.QUEUE_HELD, height = 420,
            look = listOf(
                "The banner on `needs-bg` with no border: `Stop held 2 messages. Resume runs them in order.`, `Clear` (quiet) and `Resume` (filled).",
                "Under it Up next with the two held items, numbered 1 and 2.",
            ),
        ),
        part(
            "dock/held-restarted", listOf("K19"), SampleIds.EDGE_QUEUE_RESTARTED, node = SampleNodes::edgeCases, height = 420,
            look = listOf("`Mike restarted with 2 messages waiting. Resume runs them in order.`; Hebrew starts with a Hebrew word: אחרי הפעלה מחדש של Mike…"),
        ),
        part(
            "dock/held-clear-asks", listOf("K18"), SampleIds.QUEUE_HELD, height = 420,
            asking = true,
            look = listOf(
                "After `Clear`: the banner asks `Remove the 2 waiting messages?`; `Cancel` (quiet) and `Remove` (`failed` outline).",
                "Hebrew: להסיר את שתי ההודעות שבהמתנה?, ביטול, הסרה.",
            ),
        ),
        part(
            "dock/queue-one", listOf("K20"), SampleIds.WORKING, height = 260,
            look = listOf(
                "`Up next · 1` 12.5 SemiBold `text-2` with the queue icon; `Alt+↑ edits the last · Ctrl+Enter sends the first now` at the end in `text-3`.",
                "One row: the number in a 20 circle on `bubble`, the Hebrew text right-aligned, the Edit, Send now and Remove icons (28).",
            ),
        ),
        part(
            "dock/queue-three", listOf("K20", "K22"), SampleIds.EDGE_QUEUE_THREE, node = SampleNodes::edgeCases, height = 420,
            look = listOf(
                "Three rows divided by `line`; the second carries the chip `Codex standard · High`, the third the clip mark and `1 file`.",
                "Rows without their own model show no chip.",
            ),
        ),
        part(
            "dock/queue-edit", listOf("K21"), SampleIds.EDGE_QUEUE_THREE, node = SampleNodes::edgeCases, height = 460,
            paneSetup = { editingQueued = "${SampleIds.EDGE_QUEUE_THREE}-q2" },
            look = listOf(
                "The second row is a field on `field` with a radius 10 border holding its text; under it the chip, `Cancel Esc` and `Save Enter`.",
                "The other rows keep their buttons.",
            ),
        ),
        part(
            "dock/stop-unconfirmed", listOf("K23"), SampleIds.STOP_UNCONFIRMED, height = 260,
            look = listOf(
                "The warning icon and `Stop not confirmed`; `Mike sent Stop but could not confirm it. The agent may finish its current step.`",
                "`Check again` filled, `Force end` with a `failed` outline and text; no word says the steps were taken back.",
            ),
        ),
        appCase(
            "dock/window-approval", listOf("K01", "K07"),
            listOf(
                "The approval card sits in the dock above the composer, as wide as the message column, the conversation still in view above it.",
                "In Hebrew the window is mirrored; the command block stays left to right.",
            ),
            arrange = { ui.openChat(SampleIds.APPROVAL) },
        ),
        appCase(
            "dock/window-full-stack", listOf("K23", "K01", "K20"),
            listOf(
                "Top to bottom: the stop-not-confirmed card, the approval, then Up next with one row; together at most half the pane.",
                "8 between the cards.",
            ),
            arrange = {
                node.setChat(SampleIds.STOP_UNCONFIRMED) {
                    it.copy(
                        run = it.run.copy(approval = ApprovalCard("approval-stack", ApprovalKind.COMMAND, "Run a command", "List the photos", command = "dir /b *.jpg")),
                        queued = listOf(QueuedItem("stack-q1", SampleIds.STOP_UNCONFIRMED, "Then sort them by date.", engine = Engine.CODEX)),
                    )
                }
                ui.openChat(SampleIds.STOP_UNCONFIRMED)
            },
        ),
        appCase(
            "dock/after-force-end", listOf("K24"),
            listOf("After Force end the dock is empty; the chat shows `Ended. The outcome of the last step is unknown.` (drawn by the messages)."),
            arrange = {
                node.setChat(SampleIds.STOP_UNCONFIRMED) {
                    it.copy(run = it.run.copy(stage = RunStage.IDLE, result = RunResult.UNCERTAIN, stopConfirmed = false))
                }
                ui.openChat(SampleIds.STOP_UNCONFIRMED)
            },
        ),
    )

    /**
     * The dock of [chatId] alone, at the top of a [height] frame 760 and 448 wide. The dock may take
     * half the room it is given, so it is given twice the frame: what the picture shows is all of it.
     */
    private fun part(
        id: String,
        states: List<String>,
        chatId: String,
        height: Int,
        look: List<String>,
        node: () -> ScriptedNode = SampleNodes::busy,
        paneSetup: PaneModel.() -> Unit = {},
        asking: Boolean = false,
        arrange: Arranged.() -> Unit = {},
    ): ScreenCase = appCase(
        id, states, look, node = node,
        frame = Frame.Part(DpSize(760.dp, height.dp), DpSize(448.dp, height.dp)),
        arrange = arrange,
    ) {
        val chat by remember { client.chat(chatId) }.collectAsState()
        val pane = remember { PaneModel(chatId).apply(paneSetup) }
        Box(Modifier.fillMaxWidth().padding(top = 16.dp).wrapContentHeight(Alignment.Top, unbounded = true).heightIn(max = (height * 2).dp)) {
            CompositionLocalProvider(LocalHeldAsking provides asking) {
                chat?.let { Dock(it, pane, 0, client, ui, env) }
            }
        }
    }
}
