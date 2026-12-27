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
import dev.androidagent.node.CommandView
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Engine
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.HelperView
import dev.androidagent.node.LimitOptionView
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.LimitStage
import dev.androidagent.node.LimitStopView
import dev.androidagent.node.LimitView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.ModelSelection
import dev.androidagent.node.PanelButtonView
import dev.androidagent.node.PanelCard
import dev.androidagent.node.PendingPickView
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.QuestionCard
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.SkillView
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.TokenUsageView
import dev.androidagent.node.testkit.SampleNodes.ACCOUNT
import dev.androidagent.node.testkit.SampleNodes.ACCOUNT_ID
import dev.androidagent.node.testkit.SampleNodes.MINUTE
import dev.androidagent.node.testkit.SampleNodes.NODE_ID
import dev.androidagent.node.testkit.SampleNodes.NOW
import dev.androidagent.node.testkit.SampleNodes.WORK_ACCOUNT
import dev.androidagent.node.testkit.SampleNodes.WORK_ACCOUNT_ID
import dev.androidagent.node.testkit.SampleNodes.catalog

/** The chats of [SampleNodes.busy]. Each one's composer follows its run, as a node's does. */
internal object SampleChats {
    val garden = ChatFolder(path = "C:\\Users\\me\\projects\\garden-planner", name = "garden-planner")
    val recipes = ChatFolder(path = "C:\\Users\\me\\projects\\recipe-box", name = "recipe-box")
    private val oldSite = ChatFolder(path = "C:\\Users\\me\\projects\\old-site", name = "old-site", missing = true)

    private val limitOptions = listOf(
        LimitOptionView(target = SwitchTarget(Engine.CODEX, ACCOUNT_ID), account = ACCOUNT, freeAt = NOW + 95 * MINUTE, current = true),
        LimitOptionView(target = SwitchTarget(Engine.CODEX, WORK_ACCOUNT_ID), account = WORK_ACCOUNT),
        LimitOptionView(target = SwitchTarget(Engine.CLAUDE)),
    )

    fun busy(): List<ChatState> = runningChats() + approvalChats() + stoppedChats() + quietChats() + helperChats()

    private fun runningChats(): List<ChatState> = listOf(
        chat(
            id = "chat-working", title = "תיקון באג בטופס ההרשמה", status = ChatStatus.WORKING, minutesAgo = 1,
            folder = recipes, pinned = true, statusDetail = "מריץ את הבדיקות של הטופס",
            messages = listOf(
                user("chat-working", 1, "הטופס נופל כשמשאירים את שדה הגיל ריק. תוכל לתקן?"),
                assistant(
                    "chat-working", 2,
                    "מצאתי את הבעיה בקובץ `src/main/kotlin/signup/AgeField.kt`: הקוד ממיר את הטקסט למספר בלי לבדוק שהוא לא ריק.\n\n" +
                        "התיקון:\n\n```kotlin\nfun parseAge(text: String): Int? = text.trim().toIntOrNull()\n```\n\n" +
                        "עכשיו אריץ את הבדיקות.",
                ),
                user("chat-working", 3, "מעולה, תוסיף גם בדיקה לשדה ריק").copy(steered = true),
                message("chat-working", 4, MessageRole.TOOL, "מריץ את הבדיקות של הטופס"),
            ),
            run = live(RunStage.TOOL, "Running tests", minutesAgo = 1).copy(tool = "מריץ את הבדיקות של הטופס"),
            queued = listOf(QueuedItem(id = "chat-working-q1", chatId = "chat-working", text = "אחר כך תעדכן את קובץ ה-README", engine = Engine.CODEX)),
        ).let { it.copy(selection = it.selection.copy(pending = PendingPickView(engine = Engine.CLAUDE, model = "claude-standard", waitsForIdle = true))) },
        chat(
            id = "chat-starting", title = "Draft a note to the team", status = ChatStatus.STARTING, minutesAgo = 0,
            messages = listOf(user("chat-starting", 1, "Draft a short note telling the team the office is closed on Friday.")),
            run = live(RunStage.STARTING, "Starting", minutesAgo = 0),
        ),
        chat(
            id = "chat-stopping", title = "Resize the screenshots", status = ChatStatus.STOPPING, minutesAgo = 3,
            messages = listOf(user("chat-stopping", 1, "Make every screenshot in the folder 1280 pixels wide.")),
            run = live(RunStage.STOPPING, "Stopping", minutesAgo = 3),
        ),
        chat(
            id = "chat-question", title = "תכנון טיול משפחתי לצפון", status = ChatStatus.NEEDS_ANSWER, minutesAgo = 4,
            engine = Engine.CLAUDE, statusDetail = "באיזה חודש אתם מתכננים לצאת?",
            messages = listOf(
                user("chat-question", 1, "תעזור לי לתכנן טיול של שלושה ימים בצפון עם ילדים"),
                assistant("chat-question", 2, "בשמחה! לפני שאני בונה מסלול, יש לי שאלה אחת."),
            ),
            run = live(RunStage.THINKING, "Waiting for an answer", minutesAgo = 4).copy(
                question = QuestionCard(id = "question-sample", question = "באיזה חודש אתם מתכננים לצאת?", options = listOf("אפריל", "מאי", "יוני")),
            ),
        ),
        chat(
            id = "chat-panel", title = "Choose a color theme", status = ChatStatus.NEEDS_PANEL, minutesAgo = 6,
            messages = listOf(
                user("chat-panel", 1, "Help me pick a theme for the app."),
                assistant("chat-panel", 2, "Here are the two themes that fit your colors."),
            ),
            run = live(RunStage.THINKING, "Waiting for a choice", minutesAgo = 6).copy(
                panel = PanelCard(
                    id = "panel-sample", title = "Pick a theme", text = "Which theme should the app use?",
                    buttons = listOf(PanelButtonView(id = "light", label = "Light"), PanelButtonView(id = "dark", label = "Dark", primary = true)),
                ),
            ),
        ),
    )

    /** One waiting approval of each kind, with what that kind shows. */
    private fun approvalChats(): List<ChatState> = listOf(
        approvalChat(
            id = "chat-approval", title = "Clean up the build scripts", minutesAgo = 2, folder = garden,
            ask = "The build scripts repeat themselves. Can you tidy them up?",
            card = ApprovalCard(
                id = "approval-sample", kind = ApprovalKind.COMMAND, title = "Run a command", summary = "Delete the old build output",
                command = "rm -r build/old", workingFolder = garden.path, choices = setOf(ApprovalChoice.ALLOW, ApprovalChoice.ALLOW_FOR_CHAT, ApprovalChoice.DENY),
                waitingSince = at(2),
            ),
            attachments = listOf(
                FileRef(
                    chatId = "chat-approval", root = FileRoot.PROJECT, path = "scripts/build.sh", name = "build.sh",
                    sizeBytes = 812, mimeType = "text/x-shellscript", sha256 = "3c7e9b2f".repeat(8),
                ),
            ),
        ),
        approvalChat(
            id = "chat-approval-files", title = "Rename the config files", minutesAgo = 5, folder = recipes,
            ask = "Give the config files names that say which machine they are for.",
            card = ApprovalCard(
                id = "approval-files", kind = ApprovalKind.FILE_CHANGE, title = "Change files", summary = "Rename two config files",
                files = listOf("config/app.yaml", "config/app.local.yaml"), waitingSince = at(5),
            ),
        ),
        approvalChat(
            id = "chat-approval-network", title = "Update the exchange rates", minutesAgo = 7,
            ask = "Refresh the exchange rates in the price list.",
            card = ApprovalCard(
                id = "approval-network", kind = ApprovalKind.NETWORK, title = "Use the network", summary = "Download rates from rates.example.invalid",
                reason = "The price list needs today's rates, and they are only online.", waitingSince = at(7),
            ),
        ),
        approvalChat(
            id = "chat-approval-tool", title = "בדיקת מזג האוויר ל-Tel Aviv", minutesAgo = 8,
            ask = "מה מזג האוויר מחר ב-Tel Aviv?",
            card = ApprovalCard(
                id = "approval-tool", kind = ApprovalKind.TOOL, title = "Use a tool", summary = "Open the weather page in the browser tool",
                reason = "The forecast is on a web page.", waitingSince = at(8),
            ),
        ),
        approvalChat(
            id = "chat-approval-other", title = "Quiet the phone at night", minutesAgo = 10,
            ask = "Make the phone silent every night from 23:00.",
            card = ApprovalCard(
                id = "approval-other", kind = ApprovalKind.OTHER, title = "Change a setting", summary = "Turn on Do Not Disturb from 23:00 to 07:00",
                waitingSince = at(10),
            ),
        ),
    )

    private fun stoppedChats(): List<ChatState> = listOf(
        chat(
            id = "chat-limit", title = "Summarize the meeting notes", status = ChatStatus.LIMIT_REACHED, minutesAgo = 9,
            resumesAt = NOW + 95 * MINUTE,
            messages = listOf(user("chat-limit", 1, "Summarize the notes from Tuesday's planning meeting.")),
            run = ended(RunResult.FAILED, "Usage limit reached"),
            limit = LimitView(
                stop = LimitStopView(
                    target = SwitchTarget(Engine.CODEX, ACCOUNT_ID), stoppedAt = at(9), resetsAt = NOW + 95 * MINUTE,
                    reason = "The 5-hour usage limit was reached.",
                ),
                options = limitOptions,
            ),
        ),
        chat(
            id = "chat-stop-unconfirmed", title = "Rename the holiday photos", status = ChatStatus.STOP_UNCONFIRMED, minutesAgo = 12,
            messages = listOf(
                user("chat-stop-unconfirmed", 1, "Rename the holiday photos by the date they were taken."),
                message("chat-stop-unconfirmed", 2, MessageRole.TOOL, "Renamed 14 of 40 files"),
            ),
            run = live(RunStage.STOPPING, "Stop not confirmed", minutesAgo = 14).copy(stopConfirmed = false),
        ),
        chat(
            id = "chat-queue-held", title = "Write the release notes", status = ChatStatus.QUEUE_HELD, minutesAgo = 15,
            messages = listOf(
                user("chat-queue-held", 1, "Write release notes for version 2.4."),
                message("chat-queue-held", 2, MessageRole.ASSISTANT, "Here is a first draft:\n\n- Faster start-up", MessageState.INTERRUPTED),
            ),
            run = ended(RunResult.STOPPED, "Stopped").copy(stopConfirmed = true),
            queued = listOf(
                QueuedItem(id = "chat-queue-held-q1", chatId = "chat-queue-held", text = "Keep it under ten lines.", engine = Engine.CODEX, held = true),
                QueuedItem(id = "chat-queue-held-q2", chatId = "chat-queue-held", text = "Then write a German version.", engine = Engine.CODEX, held = true),
            ),
        ).copy(queueHeld = true, queueHoldReason = QueueHoldReason.STOPPED),
        chat(
            id = "chat-failed", title = "Update the dependencies", status = ChatStatus.FAILED, minutesAgo = 20, unread = true,
            statusDetail = "The engine stopped answering. Try again.",
            messages = listOf(
                user("chat-failed", 1, "Update the project's dependencies to their latest versions."),
                message("chat-failed", 2, MessageRole.TOOL, "Checked 12 dependencies"),
            ),
            run = RunView(
                stage = RunStage.ERROR, runId = "run-chat-failed", status = "Failed", startedAt = at(21),
                result = RunResult.FAILED, failure = "The engine stopped answering. Try again.",
            ),
        ),
        chat(
            id = "chat-waiting-reset", title = "Translate the user guide", status = ChatStatus.WAITING_FOR_RESET, minutesAgo = 30,
            resumesAt = NOW + 40 * MINUTE,
            messages = listOf(user("chat-waiting-reset", 1, "Translate the user guide into Spanish.")),
            run = ended(RunResult.FAILED, "Waiting for the usage limit to reset"),
            limit = LimitView(
                plan = LimitPlanView(continueAtReset = true),
                stop = LimitStopView(
                    target = SwitchTarget(Engine.CODEX, ACCOUNT_ID), stoppedAt = at(30), resetsAt = NOW + 40 * MINUTE,
                    stage = LimitStage.WAITING, continueAt = NOW + 40 * MINUTE,
                ),
                options = limitOptions,
            ),
        ),
        chat(
            id = "chat-stopped", title = "Sort the inbox rules", status = ChatStatus.STOPPED, minutesAgo = 60,
            messages = listOf(user("chat-stopped", 1, "Suggest rules to sort my newsletters into one folder.")),
            run = ended(RunResult.STOPPED, "Stopped").copy(stopConfirmed = true),
        ).copy(planMode = true, permission = PermissionLevel.FULL),
    )

    private fun quietChats(): List<ChatState> = listOf(
        chat(
            id = "chat-done", title = "Plan the vegetable beds", status = ChatStatus.DONE, minutesAgo = 45, unread = true,
            messages = listOf(
                user("chat-done", 1, "Plan four vegetable beds for a sunny backyard."),
                message("chat-done", 2, MessageRole.ASSISTANT, "Pick a bed layout", MessageState.EXPIRED),
                assistant("chat-done", 3, "Here is a plan for four beds.\n\n1. Tomatoes and basil\n2. Beans and peas\n3. Carrots and onions\n4. Lettuce and herbs"),
            ),
            run = ended(RunResult.COMPLETED, "Done"),
        ).copy(usage = TokenUsageView(total = 412_000, input = 380_000, output = 32_000, cachedInput = 250_000, contextWindow = 258_000, context = 241_000)),
        chat(
            id = "chat-idle", title = "Book club reading list", status = ChatStatus.IDLE, minutesAgo = 180,
            messages = listOf(
                user("chat-idle", 1, "Suggest three short novels for a book club."),
                assistant("chat-idle", 2, "Three short novels that start good talks:\n\n1. A lighthouse story\n2. A road trip story\n3. A family story"),
            ),
            run = ended(RunResult.COMPLETED, "Done"),
        ).let {
            it.copy(
                composer = it.composer.copy(canCompact = true, canPlan = true, canRunEngineCommands = true),
                skills = listOf(
                    SkillView(name = "book-notes", label = "Book notes", summary = "Write a one-page note on a book.", brandColor = "#2E7D32", defaultPrompt = "Write notes on "),
                    SkillView(name = "reading-plan", label = "Reading plan", summary = "Split a book into weekly parts.", enabled = false),
                ),
                commands = listOf(
                    CommandView(name = "compact", description = "Compact the chat's history", builtIn = true),
                    CommandView(name = "status", description = "Show the engine, model and usage", builtIn = true),
                    CommandView(name = "review", description = "Review the changes", argumentHint = "[file]"),
                ),
            )
        },
        chat(
            id = "chat-folder-missing", title = "Fix the old site's menu", status = ChatStatus.IDLE, minutesAgo = 240, folder = oldSite,
            messages = listOf(
                user("chat-folder-missing", 1, "The menu of the old site overlaps the logo on phones."),
                assistant("chat-folder-missing", 2, "I moved the menu below the logo on narrow screens."),
            ),
            run = ended(RunResult.COMPLETED, "Done"),
        ).blocked(ComposerBlock.FOLDER_MISSING),
        chat(
            id = "chat-no-engine", title = "סיכום מאמר על React Native", status = ChatStatus.IDLE, minutesAgo = 300, engine = Engine.ANTIGRAVITY,
            messages = listOf(user("chat-no-engine", 1, "תסכם לי את המאמר על React Native בשלוש נקודות")),
            run = RunView(),
        ).blocked(ComposerBlock.NO_ENGINE_READY),
        chat(
            id = "chat-loading", title = "Holiday budget", status = ChatStatus.IDLE, minutesAgo = 400,
            messages = emptyList(), run = RunView(),
        ).blocked(ComposerBlock.LOADING).copy(loading = true),
    )

    /** A chat with two helpers, each in its own chat: one runs, one waits for the user, and its need shows on the parent. */
    private fun helperChats(): List<ChatState> = listOf(
        chat(
            id = "chat-helpers", title = "Compare three phone plans", status = ChatStatus.NEEDS_ANSWER, minutesAgo = 11,
            statusDetail = "Do you make calls abroad?",
            messages = listOf(
                user("chat-helpers", 1, "Compare the three phone plans in the folder and pick the cheapest for me."),
                message("chat-helpers", 2, MessageRole.SUBAGENT, "Two subagents are reading the plans"),
            ),
            run = live(RunStage.THINKING, "Waiting for subagents", minutesAgo = 11),
        ).let {
            it.copy(
                summary = it.summary!!.copy(fromHelper = true, helperCount = 2),
                helpers = listOf(
                    HelperView(
                        id = "helper-a", chatId = "chat-helper-a", title = "Read plan A", task = "Read plan A and list its prices",
                        status = HelperStatus.RUNNING, progress = "Reading page 2 of 5", model = "codex-standard", active = true,
                        parentChatId = "chat-helpers", engine = Engine.CODEX, createdAt = at(11), startedAt = at(11),
                    ),
                    HelperView(
                        id = "helper-b", chatId = "chat-helper-b", title = "Read plan B", task = "Read plan B and list its prices",
                        status = HelperStatus.WAITING_FOR_USER, progress = "Do you make calls abroad?", model = "codex-standard", active = true,
                        parentChatId = "chat-helpers", engine = Engine.CODEX, createdAt = at(11), startedAt = at(11),
                    ),
                ),
            )
        },
        chat(
            id = "chat-helper-a", title = "Read plan A", status = ChatStatus.WORKING, minutesAgo = 11, parentChatId = "chat-helpers",
            messages = listOf(message("chat-helper-a", 1, MessageRole.TOOL, "Opened plan-a.pdf")),
            run = live(RunStage.TOOL, "Reading plan A", minutesAgo = 11).copy(tool = "Opened plan-a.pdf"),
        ),
        chat(
            id = "chat-helper-b", title = "Read plan B", status = ChatStatus.NEEDS_ANSWER, minutesAgo = 11, parentChatId = "chat-helpers",
            statusDetail = "Do you make calls abroad?",
            messages = listOf(message("chat-helper-b", 1, MessageRole.TOOL, "Opened plan-b.pdf")),
            run = live(RunStage.THINKING, "Waiting for an answer", minutesAgo = 11).copy(
                question = QuestionCard(id = "question-helper", question = "Do you make calls abroad?", options = listOf("Yes", "No")),
            ),
        ),
    )

    private fun approvalChat(
        id: String, title: String, minutesAgo: Long, ask: String, card: ApprovalCard,
        folder: ChatFolder? = null, attachments: List<FileRef> = emptyList(),
    ): ChatState = chat(
        id = id, title = title, status = ChatStatus.NEEDS_APPROVAL, minutesAgo = minutesAgo, folder = folder,
        statusDetail = card.command ?: card.summary,
        messages = listOf(user(id, 1, ask, attachments = attachments), message(id, 2, MessageRole.TOOL, card.summary)),
        run = live(RunStage.TOOL, "Waiting for approval", minutesAgo = minutesAgo).copy(approval = card),
    )

    private fun at(minutesAgo: Long): Long = NOW - minutesAgo * MINUTE

    private fun live(stage: RunStage, status: String, minutesAgo: Long) =
        RunView(stage = stage, runId = "run-" + status.lowercase().replace(' ', '-') + "-$minutesAgo", status = status, startedAt = at(minutesAgo))

    private fun ended(result: RunResult, status: String) = RunView(stage = RunStage.IDLE, status = status, result = result)

    private fun message(
        chatId: String, n: Int, role: String, text: String,
        state: String = MessageState.COMPLETE, attachments: List<FileRef> = emptyList(),
    ) = ChatMessageView(id = "$chatId-m$n", role = role, text = text, createdAt = 0, state = state, attachments = attachments)

    private fun user(chatId: String, n: Int, text: String, attachments: List<FileRef> = emptyList()) =
        message(chatId, n, MessageRole.USER, text, attachments = attachments)

    private fun assistant(chatId: String, n: Int, text: String) = message(chatId, n, MessageRole.ASSISTANT, text)

    private fun ChatState.blocked(block: ComposerBlock): ChatState = copy(composer = composer.copy(blocked = block, canSubmit = false))

    /** The composer a node shows for [run]: starting, stopping, running, or idle. */
    private fun composerFor(run: RunView): ComposerState = when (run.stage) {
        RunStage.STARTING -> ComposerState().starting()
        RunStage.STOPPING -> ComposerState().stopping()
        RunStage.THINKING, RunStage.TOOL, RunStage.CONTROLLING -> ComposerState().running().copy(answersRequest = run.question != null)
        RunStage.IDLE, RunStage.ERROR, RunStage.UNKNOWN -> ComposerState()
    }

    private fun chat(
        id: String,
        title: String,
        status: ChatStatus,
        minutesAgo: Long,
        messages: List<ChatMessageView>,
        run: RunView,
        engine: Engine = Engine.CODEX,
        folder: ChatFolder? = null,
        pinned: Boolean = false,
        unread: Boolean = false,
        statusDetail: String? = null,
        resumesAt: Long? = null,
        limit: LimitView? = null,
        queued: List<QueuedItem> = emptyList(),
        parentChatId: String? = null,
    ): ChatState = ChatState(
        chatId = id,
        summary = ChatSummary(
            id = id, title = title, homeNodeId = NODE_ID, engine = engine,
            createdAt = at(minutesAgo + 90), lastActivityAt = at(minutesAgo),
            folder = folder, parentChatId = parentChatId, pinned = pinned, pinOrder = if (pinned) 1 else 0,
            status = status, statusDetail = statusDetail, statusSince = run.startedAt.takeIf { run.stage != RunStage.IDLE && run.stage != RunStage.ERROR && status != ChatStatus.STOP_UNCONFIRMED } ?: at(minutesAgo),
            resumesAt = resumesAt, unread = unread,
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
