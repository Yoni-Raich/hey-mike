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

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.RenameChat
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope

/**
 * Moments of real use (task C4): each case starts from [SampleNodes.live], sends the intents a
 * person's actions would send, lets the node's time run, and then stands still for the picture.
 * The window is the whole app; nothing is set on the node by hand except what a script answers.
 */
object JourneyCases : CaseList {
    override val all: List<ScreenCase> = listOf(
        journey(
            "first-message",
            listOf(
                "A chat made with New chat in the garden folder, its first message sent and answered: the user bubble, one step (`1 step`), and the reply under it.",
                "The header holds the title the node gave it and the garden folder's path; the composer is empty and ready.",
                "No run pill and no Stop: the run is done. Needs you in the list is unchanged (12).",
            ),
            moment = {
                val chatId = createChat(folder = "garden-planner")
                send(Submit("j1-submit", chatId, "Which vegetables can I sow in March?"))
                advance(10_000)
                send(RenameChat("j1-title", chatId, "Sowing in March"))
            },
            arrange = { ui.openChat(chatTitled("Sowing in March")) },
        ),
        journey(
            "thinking-queued",
            listOf(
                "A message sent to the idle chat 0.4 s ago: the bubble, the thinking line with its arc; the pill says Working.",
                "A second message, sent while it thinks, waits under Up next in the dock, with its text and the queue's actions.",
                "The composer is empty; its switch offers Steer and Queue while the run lives.",
            ),
            moment = {
                send(Submit("j2-submit", SampleIds.IDLE, "How often should I water the beds?"))
                advance(400)
                send(Submit("j2-queue", SampleIds.IDLE, "Then make a shopping list for the seeds", Delivery.QUEUE))
                advance(0)
            },
            arrange = { ui.openChat(SampleIds.IDLE) },
        ),
        journey(
            "approval-draft",
            listOf(
                "A run asks to run a command: the approval card in the dock, the command left to right in its block, Allow and Deny.",
                "Under it the composer holds a draft typed half-way (`Before you run it, show me what is in the fo`), caret at its end.",
                "The card does not hide the draft; the list shows the chat under Needs you.",
            ),
            moment = {
                node.autoReply = { _, _ ->
                    ScriptedRun.build {
                        thinking(300)
                        step("List the build folder", millis = 400)
                        approval("Run a command", "rm -rf build/old-output")
                    }
                }
                send(Submit("j3-submit", SampleIds.IDLE, "Clean the old build output"))
                advance(3_000)
            },
            arrange = {
                ui.openChat(SampleIds.IDLE)
                val draft = "Before you run it, show me what is in the fo"
                ui.panes[0].composer = TextFieldValue(draft, TextRange(draft.length))
            },
        ),
        journey(
            "two-panes",
            listOf(
                "Two panes beside the list: the first works on a long step (Working, the arc, `Running Read the reading list`), the second asks a question with three options.",
                "The second pane is focused (the accent line on its top); both have their own composer.",
                "Narrow: one pane shows, the other is a chip in its header.",
            ),
            moment = {
                node.autoReply = { chatId, _ ->
                    if (chatId == SampleIds.IDLE) {
                        ScriptedRun.build {
                            thinking(300)
                            step("Read the reading list", millis = 600_000)
                        }
                    } else {
                        ScriptedRun.build {
                            thinking(300)
                            question("Should the beds get drip irrigation?", listOf("Yes", "No", "Not this year"))
                        }
                    }
                }
                send(Submit("j4-idle", SampleIds.IDLE, "Sort the reading list by length"))
                send(Submit("j4-done", SampleIds.DONE, "Now plan the watering"))
                advance(2_000)
            },
            arrange = {
                ui.openChat(SampleIds.IDLE)
                ui.openChat(SampleIds.DONE, newPane = true)
            },
        ),
        journey(
            "stop-unconfirmed",
            listOf(
                "Stop pressed while a step ran, and the engine never confirmed it: the pill says Stop not confirmed (amber ring ?).",
                "The dock offers Check again and Force stop; no text says a step was taken back.",
                "The list shows the chat under Needs you.",
            ),
            moment = {
                node.stopConfirms = false
                send(Submit("j5-submit", SampleIds.IDLE, "Rename the photos by date"))
                advance(1_000)
                send(StopChat("j5-stop", SampleIds.IDLE))
                advance(3_000)
            },
            arrange = { ui.openChat(SampleIds.IDLE) },
        ),
        journey(
            "limit-reached",
            listOf(
                "A run that met the usage limit after its first reply: the reply, then the limit card in the dock: `Codex 5-hour limit reached. Resets at 15:35.`, Switch to work, Use Claude for this chat, and ✕.",
                "No run pill: the run has ended. The list counts one more chat under Needs you (13).",
            ),
            moment = {
                node.autoReply = { _, _ ->
                    ScriptedRun.build {
                        thinking(300)
                        step("Read the meeting notes", millis = 500)
                        reply("Here is the first half: the budget is fixed, and the launch moves to May.", chunks = 3)
                        limitReached(SampleNodes.NOW + 95 * 60_000L)
                    }
                }
                send(Submit("j6-submit", SampleIds.IDLE, "Summarize the meeting notes"))
                advance(10_000)
            },
            arrange = { ui.openChat(SampleIds.IDLE) },
        ),
        journey(
            "hebrew-side-step",
            listOf(
                "A Hebrew chat: the question and the reply read right to left; the steps' commands stay left to right and whole.",
                "The side area is open on Activity, the second step selected: its full text in the mono font, left to right, with Copy.",
                "The selected step has the tint wash in the message list too.",
            ),
            moment = {
                node.autoReply = { _, _ ->
                    ScriptedRun.build {
                        thinking(300)
                        step("Read recipes/week-12.md", millis = 300)
                        step("Run python scripts/shopping.py --week 12 --out list.md", millis = 300)
                        reply("הנה רשימת הקניות לשבוע: 2 ק\"ג עגבניות, 1 ק\"ג בצל, וחבילת פסטה. הקובץ נשמר ב-list.md.", chunks = 3)
                    }
                }
                val chatId = createChat(folder = "recipe-box")
                send(Submit("j7-submit", chatId, "תכין לי רשימת קניות לשבוע מהמתכונים"))
                advance(10_000)
                send(RenameChat("j7-title", chatId, "רשימת קניות לשבוע"))
            },
            arrange = {
                val chatId = chatTitled("רשימת קניות לשבוע")
                ui.openChat(chatId)
                ui.side.open = true
                ui.side.selectedStep = runBlocking { node.chat(chatId).first() }.messages.filter { it.role == MessageRole.TOOL }[1].id
            },
        ),
        journey(
            "narrow-drawer",
            listOf(
                "800 wide (and 640): one pane, the drawer open over it from the start edge on a scrim.",
                "The open chat waits for an approval; in the drawer it is under Needs you with its amber mark, selected.",
                "The header's list button shows the needs-you count.",
            ),
            frame = Frame.SizedWindow(DpSize(800.dp, 900.dp)),
            moment = {
                node.autoReply = { _, _ ->
                    ScriptedRun.build {
                        thinking(300)
                        approval("Run a command", "git clean -fdx")
                    }
                }
                send(Submit("j8-submit", SampleIds.IDLE, "Clean the working copy"))
                advance(2_000)
            },
            arrange = {
                ui.openChat(SampleIds.IDLE)
                ui.drawerOpen = true
            },
        ),
    )

    /** One journey: [moment] runs on a live node, on its own test clock, before the first frame. */
    private fun journey(
        id: String,
        look: List<String>,
        frame: Frame = Frame.Window,
        moment: Moment.() -> Unit,
        arrange: Arranged.() -> Unit,
    ): ScreenCase = appCase("journey/$id", emptyList(), look, node = { Moment.run(moment) }, frame = frame, arrange = arrange)

    /** The id of the chat called [title] (a chat the moment made). */
    private fun Arranged.chatTitled(title: String): String =
        node.state.value.chats.first { it.title == title }.id

    /** A live node and its clock, for sending intents and letting time pass. */
    @OptIn(ExperimentalCoroutinesApi::class)
    class Moment private constructor(private val time: TestScope) {
        val node: ScriptedNode = SampleNodes.live(time)

        /** Sends [intent] as the UI would and runs what is due now; returns the node's answer. */
        fun send(intent: Intent): IntentResult {
            val answer = time.async { node.perform(intent) }
            time.testScheduler.runCurrent()
            return answer.getCompleted()
        }

        /** Makes a new chat in the recent folder named [folder], as New chat does, and returns its id. */
        fun createChat(folder: String): String {
            val path = node.state.value.recentFolders.first { it.name == folder }.path
            return (send(CreateChat("create-$folder", folder = path)) as IntentResult.Accepted).value!!
        }

        /** Lets [millis] of node time pass. */
        fun advance(millis: Long) {
            time.testScheduler.advanceTimeBy(millis)
            time.testScheduler.runCurrent()
        }

        companion object {
            fun run(block: Moment.() -> Unit): ScriptedNode = Moment(TestScope()).apply(block).node
        }
    }
}
