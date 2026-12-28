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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.EditedMessage
import dev.androidagent.desktop.app.RefusalNote
import dev.androidagent.desktop.chips.ComposerChips
import dev.androidagent.desktop.composer.Composer
import dev.androidagent.desktop.composer.PASTE_FILE_NAME
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.Draft
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode

/**
 * The pictures of the composer (task B7): the composer alone, 760 and 448 wide (DESIGN §4.2,
 * mockups 01, 06-A, 08, 14), on `SampleNodes.busy()` unless named; the chips under it are still
 * task B8's labelled box. One whole window shows it in place under a running chat.
 */
object ComposerCases : CaseList {
    private const val ENGLISH = "Also check that drain() is not called twice after stop()."
    private const val HEBREW = "תוודא גם שהפונקציה לא נקראת פעמיים אחרי העצירה."
    private const val MIXED = "תוודא גם ש-drain() לא נקרא פעמיים אחרי stop().\nThen run the tests on the device.\nואז לעדכן את הקובץ PROGRESS.md."
    private val EIGHT = (1..10).joinToString("\n") { "Line $it of a long message that keeps going" }

    private fun file(chatId: String, name: String, size: Long) = FileRef(chatId, FileRoot.CHAT, "uploads/$name", name, size)

    /** The composer of [chatId] alone, [height] high. */
    private fun part(
        id: String,
        states: List<String>,
        look: List<String>,
        chatId: String,
        height: Dp = 200.dp,
        node: () -> ScriptedNode = SampleNodes::busy,
        arrange: Arranged.() -> Unit = {},
    ): ScreenCase = appCase(
        "composer/$id", states, look, node = node,
        frame = Frame.Part(DpSize(760.dp, height), DpSize(448.dp, height)),
        arrange = {
            ui.openChat(chatId)
            arrange()
        },
    ) { ComposerAlone(chatId) }

    private fun Arranged.text(text: String) {
        ui.panes[0].composer = TextFieldValue(text, TextRange(text.length))
    }

    private fun Arranged.blocked(chatId: String, block: ComposerBlock) {
        node.setChat(chatId) { it.copy(composer = it.composer.copy(canSubmit = false, blocked = block)) }
    }

    override val all: List<ScreenCase> = listOf(
        part(
            "idle-empty", listOf("C01"),
            listOf(
                "The box: field fill, 1 dp line-strong border, radius 26, padding 8; the column is at most 696 and centred.",
                "Placeholder `Message, or type / for skills` in text-3, at the start edge.",
                "The bar: `+` at the start, the round Send button (arrow up) at the end, off (disabled-fill) while the field is empty.",
                "The chips row (task B8's box) sits 8 under the box.",
            ),
            SampleIds.IDLE,
        ),
        part(
            "idle-english", listOf("C01"),
            listOf("English text, left to right, 15/24; Send is on (primary fill, on-primary arrow).", "No switch and no note while idle."),
            SampleIds.IDLE,
        ) { text(ENGLISH) },
        part(
            "idle-hebrew", listOf("C01"),
            listOf("Hebrew text reads right to left and aligns right; the dot ends the sentence on the left."),
            SampleIds.IDLE,
        ) { text(HEBREW) },
        part(
            "idle-mixed", listOf("C01"),
            listOf(
                "Three lines: Hebrew, English, Hebrew. The field is right to left; the English line reads left to right in its own order (`Then run the tests on the device.`, dot at its end).",
                "`drain()` and `stop()` keep their parentheses in the Hebrew lines.",
            ),
            SampleIds.IDLE, height = 240.dp,
        ) { text(MIXED) },
        part(
            "idle-eight-lines", listOf("C01"),
            listOf("Ten lines typed: the field shows eight (8 x 24) and scrolls; the caret is at the end, so the last lines show.", "The bar stays under the field, never pushed out."),
            SampleIds.IDLE, height = 340.dp,
        ) { text(EIGHT) },
        part(
            "editing", listOf("C01"),
            listOf(
                "An earlier message is edited: over its text `Editing an earlier message`, under that in text-2 what sending deletes, and a close button at the end.",
                "The file the message was sent with is a chip under the line. Send is on; no switch and no note.",
            ),
            SampleIds.IDLE, height = 300.dp,
        ) {
            text(ENGLISH)
            ui.panes[0].editing = EditedMessage("${SampleIds.IDLE}-m1", listOf(file(SampleIds.IDLE, "test-run-20x.log", 48 * 1024)))
        },
        part(
            "running-steer", listOf("C02"),
            listOf(
                "Running: placeholder gone (text typed); the switch [Steer | Queue · 1] on a bubble track, Steer chosen in primary.",
                "The note `Joins the running turn` in text-3 after the switch; at the end Stop (outlined, square) and Steer (bolt) round buttons.",
                "Narrow: the note shortens with … before anything else moves.",
            ),
            SampleIds.WORKING,
        ) { text(ENGLISH) },
        part(
            "running-ctrl-held", listOf("C02"),
            listOf(
                "Ctrl held while text is typed (DESIGN §5.2): in the note's place `Ctrl Enter` Queue instead, in text-3.",
                "Narrow: the hint shortens with …, it is never hidden.",
            ),
            SampleIds.WORKING,
        ) {
            text(ENGLISH)
            ui.panes[0].ctrlHeld = true
        },
        part(
            "running-queue", listOf("C02"),
            listOf("Queue chosen: Queue · 1 in primary, the note `Runs after this turn`; the primary button shows the list-plus icon."),
            SampleIds.WORKING,
        ) {
            text(ENGLISH)
            ui.panes[0].delivery = Delivery.QUEUE
        },
        part(
            "running-empty", listOf("C02"),
            listOf("Running with nothing typed: placeholder `Add an instruction…`; the switch and note show, no hint; Steer is off (nothing to send), Stop is on."),
            SampleIds.WORKING,
        ),
        part(
            "forced-starting", listOf("C03"),
            listOf("Starting: Steer drawn off in text-faint, Queue on; the note `Queued until the run has started`; Stop is on."),
            SampleIds.STARTING,
        ) { text("Use the short version") },
        part(
            "forced-stopping", listOf("C04"),
            listOf("Stopping (mockup 14): Steer off, Queue on, note `Steer is off while stopping`; Stop is drawn off (disabled-fill)."),
            SampleIds.STOPPING,
        ),
        part(
            "forced-files", listOf("C05", "C16"),
            listOf(
                "Mockup 06-A: the staged file chip above the field (`test-run-20x.log` 48 KB, 32 high, radius 10, bubble) with its ✕.",
                "Steer off, Queue · 1 on, the note `Files go in a turn of their own`.",
            ),
            SampleIds.WORKING, height = 240.dp,
        ) {
            node.setChat(SampleIds.WORKING) {
                it.copy(
                    staged = listOf(file(SampleIds.WORKING, "test-run-20x.log", 48 * 1024)),
                    composer = it.composer.copy(delivery = Delivery.QUEUE, choices = setOf(Delivery.QUEUE), forced = DeliveryForce.ATTACHMENTS),
                )
            }
        },
        part(
            "forced-cannot-steer", listOf("C06"),
            listOf("A Claude chat whose engine cannot steer: Steer off, Queue on, note `This engine cannot take messages while it works`; shortened with … when narrow."),
            SampleIds.EDGE_CANNOT_STEER, node = SampleNodes::edgeCases,
        ),
        part(
            "forced-unknown", listOf("C06"),
            listOf("A reason this build does not know: Steer off, Queue on, the neutral note `Runs after this turn`."),
            SampleIds.WORKING,
        ) {
            node.setChat(SampleIds.WORKING) {
                it.copy(composer = it.composer.copy(delivery = Delivery.QUEUE, choices = setOf(Delivery.QUEUE), forced = DeliveryForce.UNKNOWN))
            }
        },
        part(
            "blocked-loading", listOf("C07"),
            listOf("`Loading…` in text-3 before the Send button, which is off; the field still takes text."),
            SampleIds.IDLE,
        ) {
            blocked(SampleIds.IDLE, ComposerBlock.LOADING)
            text("Typed while it loads")
        },
        part(
            "blocked-no-engine", listOf("C08"),
            listOf("`Sign in to send` in needs colour before the Send button, which is off; the engine notice (task B2) is above the pane, not here."),
            SampleIds.NO_ENGINE,
        ),
        part(
            "blocked-home", listOf("C09"),
            listOf("`Waits for the other device` in needs colour; Send off."),
            SampleIds.EDGE_HOME_UNREACHABLE, node = SampleNodes::edgeCases,
        ),
        part(
            "blocked-unknown", listOf("C10"),
            listOf("A block this build does not know: the neutral `Cannot send right now` in text-3; Send off; nothing else offered."),
            SampleIds.IDLE,
        ) { blocked(SampleIds.IDLE, ComposerBlock.UNKNOWN) },
        part(
            "blocked-compacting", emptyList(),
            listOf("`Compacting…` in text-3; Send off; the typed text stays."),
            SampleIds.IDLE,
        ) {
            blocked(SampleIds.IDLE, ComposerBlock.COMPACTING)
            text("After the compaction, sum up the plan")
        },
        part(
            "blocked-folder", emptyList(),
            listOf("`This chat's folder is gone` in needs colour; Send off."),
            SampleIds.FOLDER_MISSING,
        ),
        part(
            "answer", listOf("C12"),
            listOf("A question waits: the primary button is named Answer (tooltip), the arrow icon; the running switch still shows."),
            SampleIds.QUESTION,
        ) { text("השנייה, בבקשה") },
        part(
            "staged", listOf("C16"),
            listOf(
                "Three chips wrap on two lines when narrow: icon 16, name (a long one shortened in the middle with …), size in text-3, ✕.",
                "The Hebrew file name reads right to left inside its chip; sizes read `48 KB`, `1.2 MB`.",
            ),
            SampleIds.IDLE, height = 280.dp,
        ) {
            node.setChat(SampleIds.IDLE) {
                it.copy(
                    staged = listOf(
                        file(SampleIds.IDLE, "test-run-20x.log", 48 * 1024),
                        file(SampleIds.IDLE, "a-very-long-screenshot-name-from-the-phone-2026-12-08.png", 1_250_000),
                        file(SampleIds.IDLE, "דוח שנתי.pdf", 320_000),
                    ),
                )
            }
            text("Look at these")
        },
        appCase(
            "composer/drop-zone", listOf("C16", "L37"),
            listOf("Files dragged over the pane (task W, B3): the whole pane outlined 2 dp in accent on a tint wash, `Drop to attach to this chat` with the clip icon, centred."),
            arrange = {
                ui.openChat(SampleIds.IDLE)
                ui.panes[0].dropping = true
            },
        ),
        part(
            "refusal", listOf("C17"),
            listOf(
                "A refused send: the text is back in the field, and the node's message `The chat is busy. Try again in a moment.` under it in failed 12/16.",
            ),
            SampleIds.IDLE, height = 220.dp,
        ) {
            text("Summarise the meeting notes")
            ui.panes[0].refusal = RefusalNote("r1", RefusalCode.BUSY, "The chat is busy. Try again in a moment.")
        },
        part(
            "seeded", listOf("C18", "C19"),
            listOf("The node's draft (a seed, or a draft kept across a restart) is in the field when the pane opens, caret at its end."),
            SampleIds.IDLE,
        ) {
            node.setChat(SampleIds.IDLE) { it.copy(draft = Draft("Pick up where we left off: the shopping list for Friday", 2)) }
        },
        part(
            "pasted-file", listOf("C20"),
            listOf("A paste over 32 KB became `pasted-text.txt` (40 KB), staged as a chip; the field kept what it had."),
            SampleIds.IDLE, height = 220.dp,
        ) {
            node.setChat(SampleIds.IDLE) { it.copy(staged = listOf(file(SampleIds.IDLE, PASTE_FILE_NAME, 40_000))) }
            text("Find the error in this log")
        },
        appCase(
            "composer/window-running", listOf("C02"),
            listOf(
                "The composer in place: under the dock, the column lined up with the messages' 760 column (696 inside).",
            ),
            arrange = { ui.openChat(SampleIds.WORKING) },
        ),
    )
}

/** The composer of [chatId] in the first pane, alone, with the chips (task B8) under it. */
@Composable
private fun Arranged.ComposerAlone(chatId: String) {
    val chat by remember { client.chat(chatId) }.collectAsState()
    val node by client.state.collectAsState()
    val ready = chat ?: return
    val pane = ui.panes[0]
    Composer(node, ready, pane, 0, chips = { ComposerChips(node, ready, pane, 0, client, ui, env) }, client, ui, env)
}
