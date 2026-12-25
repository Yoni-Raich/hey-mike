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

package dev.androidagent.node.testkit

import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.Engine
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.LimitOptionView
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.LimitStage
import dev.androidagent.node.LimitStopView
import dev.androidagent.node.LimitView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.ModelSelection
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.testkit.SampleNodes.ACCOUNT
import dev.androidagent.node.testkit.SampleNodes.ACCOUNT_ID
import dev.androidagent.node.testkit.SampleNodes.DAY
import dev.androidagent.node.testkit.SampleNodes.MINUTE
import dev.androidagent.node.testkit.SampleNodes.NODE_ID
import dev.androidagent.node.testkit.SampleNodes.NOW
import dev.androidagent.node.testkit.SampleNodes.WORK_ACCOUNT
import dev.androidagent.node.testkit.SampleNodes.WORK_ACCOUNT_ID
import dev.androidagent.node.testkit.SampleNodes.catalog

/**
 * The chats [SampleNodes.edgeCases] adds to [SampleNodes.busy]. Each holds one unusual thing and
 * is otherwise plain, so a picture of it shows that one thing; [SampleIds] says which thing.
 *
 * Three states of the design's list are not here, because the contract's consistency rules
 * ([nodeViolations]) refuse any `UNKNOWN` enum value in a node's state: an approval of kind
 * `UNKNOWN`, a composer blocked by `UNKNOWN`, and a chat of status `UNKNOWN`. A test that needs
 * one sets it on its own node with `ScriptedNode.setChat`.
 */
internal object EdgeChats {
    /** The image attached in [SampleIds.EDGE_IMAGE]. [SampleFiles.install] writes its bytes. */
    val image: FileRef by lazy {
        val png = SampleFiles.png()
        FileRef(
            chatId = SampleIds.EDGE_IMAGE, root = FileRoot.CHAT, path = "attachments/balcony.png", name = "balcony.png",
            sizeBytes = png.size.toLong(), mimeType = "image/png", sha256 = SampleFiles.sha256(png),
        )
    }

    /** The text file attached to a queued turn of [SampleIds.EDGE_QUEUE_THREE]. [SampleFiles.install] writes its bytes. */
    val guestList: FileRef by lazy {
        val bytes = SampleFiles.guestList()
        FileRef(
            chatId = SampleIds.EDGE_QUEUE_THREE, root = FileRoot.CHAT, path = "attachments/guest-list.txt", name = "guest-list.txt",
            sizeBytes = bytes.size.toLong(), mimeType = "text/plain", sha256 = SampleFiles.sha256(bytes),
        )
    }

    private val limitOptions = listOf(
        LimitOptionView(target = SwitchTarget(Engine.CODEX, ACCOUNT_ID), account = ACCOUNT, freeAt = NOW + 95 * MINUTE, current = true),
        LimitOptionView(target = SwitchTarget(Engine.CODEX, WORK_ACCOUNT_ID), account = WORK_ACCOUNT),
        LimitOptionView(target = SwitchTarget(Engine.CLAUDE)),
    )

    fun all(): List<ChatState> = titles() + messages() + cards() + composers() + limits() + queues() + times()

    private fun titles(): List<ChatState> = listOf(
        idle(
            SampleIds.EDGE_LONG_TITLE, 35,
            "Compare the electricity bills of the last three years, find the months that cost the most, and suggest simple ways to lower them next winter",
            ask = "The bills are in the folder. Which months cost the most?",
            reply = "January and February cost the most in all three years, mostly because of the heater.",
        ),
        idle(
            SampleIds.EDGE_MIXED_TITLE, 50, "סקירת ה-README של GitHub לפני גרסה 2.5",
            ask = "תעבור על ה-README ותגיד מה חסר לפני הגרסה",
            reply = "חסר הסבר קצר על ההתקנה, וחסרה דוגמה להרצה עם `./gradlew run`.",
        ),
        idle(
            SampleIds.EDGE_TITLE_PENDING, 0, "What is a good name for a cat that likes boxes?",
            ask = "What is a good name for a cat that likes boxes?",
            reply = "How about Parcel?",
        ).summarized { it.copy(titlePending = true) },
        chat(SampleIds.EDGE_BLANK, "New chat", ChatStatus.IDLE, 0, emptyList(), RunView(), folder = SampleChats.garden)
            .let { it.copy(composer = it.composer.copy(canChangeFolder = true)).summarized { s -> s.copy(blank = true) } },
    )

    private fun messages(): List<ChatState> {
        val roles = SampleIds.EDGE_ROLES
        val states = SampleIds.EDGE_MESSAGE_STATES
        val sixty = SampleIds.EDGE_SIXTY_MESSAGES
        return listOf(
            chat(
                roles, "Check the links on the help pages", ChatStatus.IDLE, 55,
                listOf(
                    message(roles, 1, MessageRole.USER, "Check every link on the help pages and list the broken ones."),
                    message(roles, 2, MessageRole.SYSTEM, "The engine restarted. The turn went on from the last step."),
                    message(roles, 3, MessageRole.REMOTE_ACTIVITY, "Ran `curl -I` for 42 links on the build computer"),
                    message(roles, 4, MessageRole.SUBAGENT, "A helper is checking the links of the second page"),
                    message(roles, 5, "timeline_marker", "A line from a newer version of Mike"),
                    message(roles, 6, MessageRole.ASSISTANT, "Two links are broken: the privacy page and the old download page."),
                ),
                ended(RunResult.COMPLETED, "Done"),
            ),
            chat(
                states, "Back up the photo library", ChatStatus.IDLE, 65,
                listOf(
                    message(states, 1, MessageRole.USER, "Copy the photo library to the backup disk and tell me what was left out."),
                    message(states, 2, MessageRole.ASSISTANT, "I started copying the albums from 2023, then the run", MessageState.ERROR),
                    message(states, 3, MessageRole.REMOTE_ACTIVITY, "`robocopy D:\\Photos E:\\Backup /E` failed: the disk is full", MessageState.FAILED),
                    message(states, 4, MessageRole.ASSISTANT, "Pick the albums to skip", MessageState.EXPIRED_AFTER_TAPS),
                    message(states, 5, MessageRole.ASSISTANT, "A reply in a state this version does not know.", "archived_by_newer_node"),
                ),
                ended(RunResult.COMPLETED, "Done"),
            ),
            chat(sixty, "Proofread the essay, paragraph by paragraph", ChatStatus.IDLE, 75, sixtyMessages(sixty), ended(RunResult.COMPLETED, "Done")),
        )
    }

    private fun sixtyMessages(id: String): List<ChatMessageView> = (1..30).flatMap { p ->
        listOf(
            message(id, 2 * p - 1, MessageRole.USER, "Check paragraph $p of the essay."),
            message(
                id, 2 * p, MessageRole.ASSISTANT,
                if (p % 3 == 0) "Paragraph $p reads well. Nothing to change." else "Paragraph $p reads well. One fix: the second sentence is long; split it after the comma.",
            ),
        )
    }

    private fun cards(): List<ChatState> {
        val longCommand = (listOf("\$source = \"D:\\Projects\\recipe-box\\build\"", "\$target = \"D:\\Archive\\recipe-box\"") +
            (1..26).map { "Copy-Item \"\$source\\part-${"%02d".format(it)}.zip\" \"\$target\" -Force" } +
            listOf("Remove-Item \"\$source\\*.tmp\"", "Write-Output \"Archived 26 parts\"")).joinToString("\n")
        return listOf(
            approval(
                SampleIds.EDGE_LONG_APPROVAL, 13, "Archive the old build parts",
                ask = "Move the old build parts to the archive disk.",
                card = ApprovalCard(
                    id = "approval-long", kind = ApprovalKind.COMMAND, title = "Run a command", summary = "Copy 26 build parts to the archive",
                    command = longCommand, choices = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY), waitingSince = at(13),
                ),
            ),
            approval(
                SampleIds.EDGE_APPROVAL_ANSWERS, 16, "Clear the download folder",
                ask = "Clear out the downloads folder, it is full of installers.",
                card = ApprovalCard(
                    id = "approval-answers", kind = ApprovalKind.COMMAND, title = "Run a command", summary = "Delete the installers in Downloads",
                    command = "Remove-Item \"\$HOME\\Downloads\\*.msi\"", waitingSince = at(16),
                ),
            ).let { it.copy(composer = it.composer.copy(answersRequest = true)) },
        )
    }

    private fun composers(): List<ChatState> = listOf(
        chat(
            SampleIds.EDGE_CANNOT_STEER, "Write a packing list for the trip", ChatStatus.WORKING, 2,
            listOf(message(SampleIds.EDGE_CANNOT_STEER, 1, MessageRole.USER, "Write a packing list for a week at the sea with two kids.")),
            live(RunStage.THINKING, "Thinking", 2, SampleIds.EDGE_CANNOT_STEER), engine = Engine.CLAUDE,
        ).let {
            it.copy(composer = it.composer.copy(delivery = Delivery.QUEUE, choices = setOf(Delivery.QUEUE), forced = DeliveryForce.ENGINE_CANNOT_STEER))
        },
        idle(
            SampleIds.EDGE_HOME_UNREACHABLE, 90, "Set the morning alarm",
            ask = "Set an alarm for 06:30 on weekdays.",
            reply = "The alarm is set for 06:30, Monday to Friday.",
        ).let { it.copy(composer = it.composer.copy(blocked = ComposerBlock.HOME_NOT_REACHABLE, canSubmit = false)) },
    )

    private fun limits(): List<ChatState> = listOf(
        limited(SampleIds.EDGE_LIMIT_SWITCHING, 17, "Tidy the shared calendar", "Merge the double entries in the shared calendar.", LimitStage.SWITCHING),
        limited(SampleIds.EDGE_LIMIT_CONTINUING, 19, "Draft the newsletter for March", "Draft the March newsletter from these notes.", LimitStage.CONTINUING),
    )

    private fun limited(id: String, minutesAgo: Long, title: String, ask: String, stage: LimitStage): ChatState = chat(
        id, title, ChatStatus.LIMIT_REACHED, minutesAgo,
        listOf(message(id, 1, MessageRole.USER, ask)),
        ended(RunResult.FAILED, "Usage limit reached"),
        resumesAt = NOW + 95 * MINUTE,
        limit = LimitView(
            plan = if (stage == LimitStage.SWITCHING) LimitPlanView(switchTo = listOf(SwitchTarget(Engine.CODEX, WORK_ACCOUNT_ID))) else LimitPlanView(continueAtReset = true),
            stop = LimitStopView(
                target = SwitchTarget(Engine.CODEX, ACCOUNT_ID), stoppedAt = at(minutesAgo), resetsAt = NOW + 95 * MINUTE, stage = stage,
                continueAt = if (stage == LimitStage.CONTINUING) NOW else null, reason = "The 5-hour usage limit was reached.",
            ),
            options = limitOptions,
        ),
    )

    private fun queues(): List<ChatState> {
        val restarted = SampleIds.EDGE_QUEUE_RESTARTED
        val three = SampleIds.EDGE_QUEUE_THREE
        val packing = guestList
        return listOf(
            chat(
                restarted, "Convert the recipes to metric", ChatStatus.QUEUE_HELD, 25,
                listOf(
                    message(restarted, 1, MessageRole.USER, "Convert every recipe in the folder from cups to grams."),
                    message(restarted, 2, MessageRole.ASSISTANT, "Done. All 18 recipes now use grams and millilitres."),
                ),
                ended(RunResult.COMPLETED, "Done"),
                queued = listOf(
                    QueuedItem(id = "$restarted-q1", chatId = restarted, text = "Now round every amount to 5 grams.", engine = Engine.CODEX, held = true),
                    QueuedItem(id = "$restarted-q2", chatId = restarted, text = "Then add a table of oven temperatures.", engine = Engine.CODEX, held = true),
                ),
            ).copy(queueHeld = true, queueHoldReason = QueueHoldReason.RESTARTED),
            chat(
                three, "Plan the birthday party", ChatStatus.WORKING, 1,
                listOf(message(three, 1, MessageRole.USER, "Plan a birthday party for twelve kids in the garden.")),
                live(RunStage.THINKING, "Thinking", 1, three),
                queued = listOf(
                    QueuedItem(id = "$three-q1", chatId = three, text = "Add a plan B in case it rains.", engine = Engine.CODEX),
                    QueuedItem(
                        id = "$three-q2", chatId = three, text = "Write the invitation text, short and funny.",
                        engine = Engine.CODEX, model = "codex-standard", effort = "high",
                    ),
                    QueuedItem(id = "$three-q3", chatId = three, text = "Check the guest list for allergies.", attachments = listOf(packing), engine = Engine.CODEX),
                ),
            ),
        )
    }

    private fun times(): List<ChatState> {
        val uncertain = SampleIds.EDGE_UNCERTAIN
        return listOf(
            chat(
                uncertain, "Move the invoices to the archive", ChatStatus.STOPPED, 22,
                listOf(
                    message(uncertain, 1, MessageRole.USER, "Move last year's invoices to the archive folder."),
                    message(uncertain, 2, MessageRole.TOOL, "Moved 3 of 9 invoices"),
                ),
                ended(RunResult.UNCERTAIN, "Stopped").copy(stopConfirmed = true),
            ),
            idle(
                SampleIds.EDGE_YESTERDAY, DAY / MINUTE, "Gift ideas for a grandmother",
                ask = "Three gift ideas for a grandmother who loves gardening.",
                reply = "A kneeling pad, a seed tin of rare tomatoes, and a framed photo of her garden.",
            ),
            idle(
                SampleIds.EDGE_FOUR_DAYS, 4 * DAY / MINUTE, "Fix the bike's squeaky brake",
                ask = "My bike's front brake squeaks. What can I try?",
                reply = "Clean the rim and the pads with alcohol, then toe the pads in slightly.",
            ),
            idle(
                SampleIds.EDGE_FORTY_DAYS, 40 * DAY / MINUTE, "Winter tyre prices",
                ask = "Is it cheaper to buy winter tyres in autumn or in spring?",
                reply = "Spring is usually cheaper, since shops clear their winter stock.",
            ),
            chat(
                SampleIds.EDGE_IMAGE, "What grows on a shady balcony", ChatStatus.IDLE, 120,
                listOf(
                    message(SampleIds.EDGE_IMAGE, 1, MessageRole.USER, "This is my balcony. What can grow there in winter?", attachments = listOf(image)),
                    message(SampleIds.EDGE_IMAGE, 2, MessageRole.ASSISTANT, "With that little sun, try parsley, chard and winter lettuce in deep pots."),
                ),
                ended(RunResult.COMPLETED, "Done"),
            ),
        )
    }

    // ---- Builders, as SampleChats has them; each chat's composer follows its run. ----

    private fun idle(id: String, minutesAgo: Long, title: String, ask: String, reply: String): ChatState = chat(
        id, title, ChatStatus.IDLE, minutesAgo,
        listOf(message(id, 1, MessageRole.USER, ask), message(id, 2, MessageRole.ASSISTANT, reply)),
        ended(RunResult.COMPLETED, "Done"),
    )

    private fun approval(id: String, minutesAgo: Long, title: String, ask: String, card: ApprovalCard): ChatState = chat(
        id, title, ChatStatus.NEEDS_APPROVAL, minutesAgo,
        listOf(message(id, 1, MessageRole.USER, ask), message(id, 2, MessageRole.TOOL, card.summary)),
        live(RunStage.TOOL, "Waiting for approval", minutesAgo, id).copy(approval = card),
        statusDetail = card.command?.lineSequence()?.first() ?: card.summary,
    )

    private fun at(minutesAgo: Long): Long = NOW - minutesAgo * MINUTE

    private fun live(stage: RunStage, status: String, minutesAgo: Long, chatId: String) =
        RunView(stage = stage, runId = "run-$chatId", status = status, startedAt = at(minutesAgo))

    private fun ended(result: RunResult, status: String) = RunView(stage = RunStage.IDLE, status = status, result = result)

    private fun message(
        chatId: String, n: Int, role: String, text: String,
        state: String = MessageState.COMPLETE, attachments: List<FileRef> = emptyList(),
    ) = ChatMessageView(id = "$chatId-m$n", role = role, text = text, createdAt = 0, state = state, attachments = attachments)

    private fun composerFor(run: RunView): ComposerState = if (run.stage == RunStage.IDLE) {
        ComposerState()
    } else {
        ComposerState(canStop = true, delivery = Delivery.STEER, choices = setOf(Delivery.STEER, Delivery.QUEUE))
    }

    private inline fun ChatState.summarized(change: (ChatSummary) -> ChatSummary): ChatState = copy(summary = summary?.let(change))

    private fun chat(
        id: String,
        title: String,
        status: ChatStatus,
        minutesAgo: Long,
        messages: List<ChatMessageView>,
        run: RunView,
        engine: Engine = Engine.CODEX,
        folder: ChatFolder? = null,
        statusDetail: String? = null,
        resumesAt: Long? = null,
        limit: LimitView? = null,
        queued: List<QueuedItem> = emptyList(),
    ): ChatState = ChatState(
        chatId = id,
        summary = ChatSummary(
            id = id, title = title, homeNodeId = NODE_ID, engine = engine,
            createdAt = at(minutesAgo + messages.size.coerceAtLeast(1) + 5).takeIf { messages.isNotEmpty() } ?: at(minutesAgo),
            lastActivityAt = at(minutesAgo),
            folder = folder, status = status, statusDetail = statusDetail,
            statusSince = run.startedAt.takeIf { run.stage != RunStage.IDLE } ?: at(minutesAgo),
            resumesAt = resumesAt,
            preview = messages.lastOrNull { it.role == MessageRole.ASSISTANT }?.text?.lineSequence()?.first(),
            queuedCount = queued.size,
        ),
        // The last message is the chat's latest activity; the ones before it came a minute apart.
        messages = messages.mapIndexed { i, m -> m.copy(createdAt = at(minutesAgo + messages.size - 1 - i)) },
        run = run,
        composer = composerFor(run),
        selection = ModelSelection(engine = engine, catalog = catalog),
        limit = limit,
        queued = queued,
    )
}
