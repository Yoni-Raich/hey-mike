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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.EditedMessage
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.messages.LocalMessagesPreset
import dev.androidagent.desktop.messages.MessageList
import dev.androidagent.desktop.messages.MessagesPreset
import dev.androidagent.desktop.messages.PictureDialog
import dev.androidagent.desktop.messages.Thumbnails
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.SampleFiles
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import java.nio.file.Files
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope

/**
 * The pictures of the messages of a chat (task B5): P09 to P23, P26 and P27 (P31 is left out).
 * The reply body is task B3's `MarkdownText`; until it is merged, it shows as its labelled stub box.
 */
object MessagesCases : CaseList {
    private val part = Frame.Part(DpSize(820.dp, 620.dp), DpSize(560.dp, 620.dp))

    override val all: List<ScreenCase> = listOf(
        appCase(
            "messages/exchange", listOf("P09", "P10"),
            listOf(
                "A user bubble at the end edge, `bubble` fill, radius 20, padding 12/16, at most 80 % of the column.",
                "The reply has no bubble and the column's full width (the Markdown stub until B3 is merged).",
                "The second user message carries the `Steered` tag under it: bolt and word in `working` on `working-bg`.",
                "24 between turns, 12 within a turn; the column at most 760, centred, hugging the bottom.",
            ),
            arrange = {
                node.setChat(SampleIds.IDLE) {
                    it.copy(
                        messages = listOf(
                            msg(1, MessageRole.USER, "The sign-up form crashes when the age field is empty. Can you fix it?"),
                            msg(2, MessageRole.ASSISTANT, "Found it in `AgeField.kt`: the text is turned into a number without a check.\n\n```kotlin\nfun parseAge(text: String): Int? = text.trim().toIntOrNull()\n```"),
                            msg(3, MessageRole.USER, "Add a test for an empty field too.").copy(steered = true),
                            msg(4, MessageRole.ASSISTANT, "Added `AgeFieldTest` with a case for an empty field. Both tests pass."),
                        ),
                    )
                }
                ui.openChat(SampleIds.IDLE)
            },
        ),
        appCase(
            "messages/hebrew", listOf("P09", "P10", "P12"),
            listOf(
                "A Hebrew chat: each bubble reads right to left and aligns by its own text.",
                "The steered message has its tag; the run is live on a tool: its group shows the step and the `Running …` line with the arc.",
                "The inline path `src/main/kotlin/signup/AgeField.kt` stays left to right inside the Hebrew line (B3's renderer).",
            ),
            arrange = { ui.openChat(SampleIds.WORKING) },
        ),
        appCase(
            "messages/roles", listOf("P15", "P21"),
            listOf(
                "The system line and the note are quiet `text-3` lines, centred between two rules.",
                "The computer's step is a closed group, `Worked`; the subagent's message is a quiet line led by the role's name and an icon.",
                "The message of a role no build knows is its text, plain; nothing breaks.",
            ),
            node = SampleNodes::edgeCases,
            arrange = {
                node.setChat(SampleIds.EDGE_ROLES) { chat ->
                    val note = msg(9, MessageRole.NOTE, "You denied: Run curl -I on the old download page", chatId = SampleIds.EDGE_ROLES)
                    chat.copy(messages = chat.messages.take(2) + note + chat.messages.drop(2))
                }
                ui.openChat(SampleIds.EDGE_ROLES)
            },
        ),
        appCase(
            "messages/states", listOf("P20", "P19"),
            listOf(
                "The ERROR message shows its text with a `failed` warning and the word `Failed`; the computer's failed step is a closed group that says `1 failed`.",
                "The panel that closed after it was used is one quiet line: its title, then that choices made stay done.",
                "The message in a state no build knows is its text, plain.",
            ),
            node = SampleNodes::edgeCases,
            arrange = { ui.openChat(SampleIds.EDGE_MESSAGE_STATES) },
        ),
        appCase(
            "messages/interrupted", listOf("P18"),
            listOf(
                "The reply a Stop ended is dimmed, with a small stop square and `Interrupted` under it.",
                "Under it, the stopped note: `Stopped by you. Steps that already ran are not undone.` between two rules, no counts.",
            ),
            arrange = { ui.openChat(SampleIds.QUEUE_HELD) },
        ),
        appCase(
            "messages/expired", listOf("P19"),
            listOf(
                "The panel that closed before it was used: one quiet line with a clock, its title and `Expired, not sent.`",
                "The reply after it reads as usual.",
            ),
            arrange = { ui.openChat(SampleIds.DONE) },
        ),
        appCase(
            "messages/group-finished", listOf("P11"),
            listOf(
                "A finished activity group is closed: a bordered box, radius 16, a 36 header with the computer icon, what was done, `1 failed` and a chevron at its end.",
                "No step line shows until it is opened.",
            ),
            arrange = { steps(open = false) },
        ),
        appCase(
            "messages/group-open", listOf("P11"),
            listOf(
                "The same group opened: four 30 lines under the header beside a rule, each with the 16 icon of its kind.",
                "The failed step is in `failed` with a warning icon; the selected step has the `tint` wash, and the side area is open on Activity.",
                "Long commands are shortened in the middle so their head shows.",
            ),
            arrange = {
                steps(open = true)
                ui.side.selectedStep = "chat-idle-s2"
                ui.side.open = true
            },
        ),
        appCase(
            "messages/live-thinking", listOf("P13"),
            listOf(
                "SampleNodes.live, 0.4 s after a message to an idle chat: the run line, a mini orb and `Thinking…` with the elapsed time, under the new bubble.",
            ),
            node = liveAt(400),
            arrange = { ui.openChat(SampleIds.IDLE) },
        ),
        appCase(
            "messages/live-group", listOf("P12"),
            listOf(
                "1.0 s in: the run is on a tool. The live group has a pulsing dot, says `1 step` and shows its newest step.",
                "Under it, the one run line: the mini orb, `Running Read the project notes` and the elapsed time.",
            ),
            node = liveAt(1_000),
            arrange = { ui.openChat(SampleIds.IDLE) },
        ),
        appCase(
            "messages/live-engine", listOf("P12"),
            listOf(
                "A long live run of an engine: `Working` with a pulsing dot, `2 earlier steps`, then the newest four, the last one running with the arc.",
                "Under it the run line: the mini orb, `Running a command` and `2:05`.",
            ),
            arrange = {
                node.setChat(SampleIds.IDLE) {
                    it.copy(
                        messages = listOf(
                            msg(1, MessageRole.USER, "Why does the test fail about one run in five?"),
                            step("s1", "Thinking\n\nPause and resume share state"),
                            step("s2", "Command execution\n\ngit status"),
                            step("s3", "Command execution\n\ngit log -5 --oneline\nExit code: 0"),
                            step("s4", "Command execution\n\nrg pause core/src\nExit code: 1").copy(state = MessageState.FAILED),
                            step("s5", "File change\n\ncore/src/main/kotlin/SessionRunQueue.kt"),
                            step("s6", "Command execution\n\n./gradlew :core:test").copy(state = MessageState.STREAMING),
                        ),
                        run = RunView(stage = RunStage.THINKING, runId = "r", status = "Running a command", startedAt = SampleNodes.NOW - 125_000L),
                    )
                }
                ui.openChat(SampleIds.IDLE)
            },
        ),
        appCase(
            "messages/live-streaming", listOf("P14"),
            listOf(
                "The reply arrives: it is drawn as it streams (B3's renderer, `streaming`), with the run line, `Writing…`, under it.",
                "The group above it is finished and closed: `1 step`.",
            ),
            node = liveAt(1_500) {
                setChat(SampleIds.IDLE) { chat ->
                    val last = chat.messages.last()
                    chat.copy(
                        messages = chat.messages.dropLast(1) + last.copy(text = last.text.take(last.text.length / 2), state = MessageState.STREAMING),
                        run = chat.run.copy(stage = RunStage.THINKING, result = null, status = "Writing"),
                    )
                }
            },
            arrange = { ui.openChat(SampleIds.IDLE) },
        ),
        appCase(
            "messages/failed-turn", listOf("P16"),
            listOf(
                "Under the last row: the error block, `failed-bg`, radius 12, a warning and what failed in words, in `failed`, then what stays done and what to do.",
                "Details is open: the node's failure text in full, left to right.",
                "`Edit and send again` (primary), `Copy details` and `Hide details`; the first puts the last user message back into the composer and sends nothing.",
            ),
            arrange = {
                ui.openChat(SampleIds.FAILED)
                ui.panes[0].expanded += "details:run-chat-failed"
            },
        ),
        appCase(
            "messages/uncertain", listOf("P17"),
            listOf(
                "A run that ended UNCERTAIN: the block says `Ended. The outcome of the last step is unknown.`, that it may have happened, and what to check; `Copy details` only (ruling 11).",
                "Nothing offers to run it again.",
            ),
            node = SampleNodes::edgeCases,
            arrange = { ui.openChat(SampleIds.EDGE_UNCERTAIN) },
        ),
        appCase(
            "messages/stopped", listOf("P15"),
            listOf("A stopped run ends with the quiet note `Stopped by you. Steps that already ran are not undone.` between two rules; no counts."),
            arrange = { ui.openChat(SampleIds.STOPPED) },
        ),
        appCase(
            "messages/attachments", listOf("P22", "P23"),
            listOf(
                "Above the bubble, at the end edge: the image's chip, 32 high, radius 10, `bubble` fill, its 32 thumbnail at the start, the name and `text-3` size.",
                "The thumbnail is decoded from the file on this computer; a click shows the picture large.",
            ),
            node = { SampleNodes.edgeCases().also { SampleFiles.install(it, Files.createTempDirectory("mike-case-files").toFile()) } },
            arrange = {
                warm(SampleIds.EDGE_IMAGE)
                ui.openChat(SampleIds.EDGE_IMAGE)
            },
        ),
        appCase(
            "messages/picture", listOf("P22"),
            listOf(
                "The picture over the dimmed window, as large as the window lets it be and never larger than it is.",
                "Under it its name at the start, `Show in folder` and `Close` at the end.",
            ),
            node = { SampleNodes.edgeCases().also { SampleFiles.install(it, Files.createTempDirectory("mike-case-files").toFile()) } },
            arrange = {
                warm(SampleIds.EDGE_IMAGE)
                ui.openChat(SampleIds.EDGE_IMAGE)
                val file = runBlocking { node.chat(SampleIds.EDGE_IMAGE).first() }.messages.first().attachments.single()
                ui.open(Surface.Dialog(PictureDialog(SampleIds.EDGE_IMAGE, file)))
            },
        ),
        appCase(
            "messages/attachment-file", listOf("P22"),
            listOf(
                "A file that is not an image: the chip with the file icon, `build.sh` and `812 B`, above the bubble.",
                "With no file on this computer, the chip only names it.",
            ),
            arrange = { ui.openChat(SampleIds.APPROVAL) },
        ),
        appCase(
            "messages/hover-actions", listOf("P27"),
            listOf(
                "The pointer on the reply: a small raised bar at its top end with `Copy`, `Copy as Markdown`, `Quote in reply` and the branch icon of `Continue in a new chat`.",
                "It sits in the gap at the reply's top, at the end of the reply's own direction, beside its first line, never over its words (task C4).",
            ),
            frame = part,
            arrange = { ui.openChat(SampleIds.IDLE) },
        ) { messages(MessagesPreset(actionsFor = "${SampleIds.IDLE}-m2")) },
        appCase(
            "messages/hover-actions-user", listOf("P27"),
            listOf(
                "The pointer on the user's message: the same bar, with a pencil (`Edit and run again`) before the branch icon.",
                "It lies beside the bubble, or over its end and higher when there is no room; the bubble's words can be read.",
            ),
            frame = part,
            arrange = { ui.openChat(SampleIds.IDLE) },
        ) { messages(MessagesPreset(actionsFor = "${SampleIds.IDLE}-m1")) },
        appCase(
            "messages/editing", listOf("P27"),
            listOf("The user's message is being edited: it stays as it is, and the reply after it, which sending removes, is dimmed."),
            frame = part,
            arrange = {
                ui.openChat(SampleIds.IDLE)
                ui.panes[0].editing = EditedMessage("${SampleIds.IDLE}-m1", emptyList())
            },
        ) { messages(MessagesPreset()) },
        appCase(
            "messages/jump", listOf("P26"),
            listOf(
                "A long chat scrolled up: the round 36 `Jump to latest` at the bottom end of the column, `raised` with a shadow, a chevron down.",
                "Its badge says 3: three messages arrived below. The view did not move when they came.",
            ),
            node = SampleNodes::edgeCases,
            frame = part,
            arrange = { ui.openChat(SampleIds.EDGE_SIXTY_MESSAGES) },
        ) { messages(MessagesPreset(scrolledTo = 24, unseen = 3)) },
    )

    /** The message list of the open chat alone, with what the pointer would decide forced by [preset]. */
    @Composable
    private fun Arranged.messages(preset: MessagesPreset) {
        val pane = ui.panes[0]
        val chat by remember { client.chat(pane.chatId) }.collectAsState()
        val ready = chat ?: return
        CompositionLocalProvider(LocalMessagesPreset provides preset) {
            MessageList(ready, pane, 0, client, ui, env, Modifier.fillMaxSize())
        }
    }

    /** The idle chat with one finished group of four steps (one failed, one a long command) and a reply. */
    private fun Arranged.steps(open: Boolean) {
        val id = SampleIds.IDLE
        node.setChat(id) {
            it.copy(
                messages = listOf(
                    msg(1, MessageRole.USER, "Why does the test fail about one run in five?"),
                    step("s1", "Thinking\n\nPause and resume share state"),
                    step("s2", "Command execution\n\ngit log -5 --oneline -- core/src/main/kotlin/dev/androidagent/core/SessionRunQueue.kt"),
                    step("s3", "Command execution\n\n./gradlew :core:test --tests \"*SessionRunQueueTest\" --rerun-tasks\nExit code: 1").copy(state = MessageState.FAILED),
                    step("s4", "File change\n\ncore/src/main/kotlin/SessionRunQueue.kt"),
                    msg(2, MessageRole.ASSISTANT, "Found it: two calls wrote the same field without a lock. Both now take one lock."),
                ),
                run = RunView(result = RunResult.COMPLETED, status = "Done"),
            )
        }
        ui.openChat(id)
        if (open) ui.panes[0].expanded += "$id-s1"
    }

    /** Decode the image of [chatId]'s first message now, so the first frame shows its thumbnail. */
    private fun Arranged.warm(chatId: String) {
        val ref = runBlocking { node.chat(chatId).first() }.messages.first().attachments.first()
        Thumbnails.warm(client, ref)
    }

    /**
     * [SampleNodes.live] [millis] after a message was sent to the idle chat, on a test clock that
     * then stands still; [after] changes the node at that moment.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun liveAt(millis: Long, after: ScriptedNode.() -> Unit = {}): () -> ScriptedNode = {
        val time = TestScope()
        SampleNodes.live(time).also { node ->
            time.launch { node.perform(Submit("case-submit", SampleIds.IDLE, "How often should I water the beds?")) }
            time.testScheduler.advanceTimeBy(millis)
            time.testScheduler.runCurrent()
            node.after()
        }
    }

    private fun msg(n: Int, role: String, text: String, chatId: String = SampleIds.IDLE) =
        ChatMessageView("$chatId-m$n", role, text, SampleNodes.NOW - (10 - n) * 60_000L)

    /** A step as an engine's run stores it: the engine's title, a blank line, its detail. */
    private fun step(id: String, text: String) = ChatMessageView("${SampleIds.IDLE}-$id", MessageRole.REMOTE_ACTIVITY, text, SampleNodes.NOW, state = "completed")
}
