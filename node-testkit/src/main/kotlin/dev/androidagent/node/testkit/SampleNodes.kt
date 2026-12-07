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

import dev.androidagent.core.AgentModel
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.LimitPlan
import dev.androidagent.core.LimitStop
import dev.androidagent.core.LimitTarget
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.SavedAccount
import dev.androidagent.core.UserQuestion
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Consent
import dev.androidagent.node.Delivery
import dev.androidagent.node.EngineState
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.LimitOptionView
import dev.androidagent.node.LimitView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.ModelSelection
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeSettings
import dev.androidagent.node.NodeState
import dev.androidagent.node.PanelButtonView
import dev.androidagent.node.PanelCard
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RecentFolder
import dev.androidagent.node.RunView
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn

/**
 * Ready-made nodes for UI work and tests. Every name, folder and account in them is invented.
 * Their clock stands still at [NOW], so they look the same on every run.
 */
object SampleNodes {
    /** The samples' fixed time, epoch milliseconds. */
    const val NOW: Long = 1_765_800_000_000L
    private const val MINUTE = 60_000L
    private const val DAY = 24 * 60 * MINUTE
    private const val NODE_ID = "node-sample"
    private const val ACCOUNT = "personal"
    private const val ACCOUNT_ID = "account-personal"

    private val info = NodeInfo(
        id = NODE_ID, kind = NodeKind.DESKTOP, appVersion = "0.0.0-sample",
        capabilities = setOf(NodeCapability.PROJECT_FOLDERS),
    )
    private val garden = ChatFolder(path = "C:\\Users\\me\\projects\\garden-planner", name = "garden-planner")
    private val recipes = ChatFolder(path = "C:\\Users\\me\\projects\\recipe-box", name = "recipe-box")
    private val catalog = listOf(
        AgentModel(id = "codex-standard", displayName = "Codex standard", engine = EngineKind.CODEX),
        AgentModel(id = "claude-standard", displayName = "Claude standard", engine = EngineKind.CLAUDE),
    )

    /** Ready, signed in, no chats. */
    fun empty(): ScriptedNode = ScriptedNode(info, readyState(), clock = { NOW })

    /** Consent not accepted, no engine signed in. */
    fun firstRun(): ScriptedNode = ScriptedNode(
        info,
        NodeState(
            phase = NodePhase.READY,
            engines = listOf(
                EngineState(kind = EngineKind.CODEX, runtime = RuntimeView(phase = RuntimePhase.MISSING), signIn = SignIn.SignedOut),
                EngineState(kind = EngineKind.CLAUDE, runtime = RuntimeView(phase = RuntimePhase.MISSING), signIn = SignIn.SignedOut),
            ),
        ),
        clock = { NOW },
    )

    /**
     * One chat in every [ChatStatus], each with the run, cards and queue its status implies.
     * Two chats work in project folders, one is pinned, and two are in Hebrew.
     * The chat waiting for a reset has no live run (`canStop = false`): its way out is `CancelLimitWait`.
     */
    fun busy(): ScriptedNode {
        val state = readyState().copy(
            recentFolders = listOf(
                RecentFolder(path = recipes.path, name = recipes.name, lastUsedAt = NOW - MINUTE),
                RecentFolder(path = garden.path, name = garden.name, lastUsedAt = NOW - 2 * MINUTE),
            ),
        )
        val node = ScriptedNode(info, state, clock = { NOW })
        for (chat in busyChats()) node.setChat(chat.chatId) { chat }
        return node
    }

    private fun readyState(): NodeState = NodeState(
        phase = NodePhase.READY,
        engines = listOf(readyEngine(EngineKind.CODEX), readyEngine(EngineKind.CLAUDE)),
        codexAccounts = CodexAccounts(accounts = listOf(SavedAccount(id = ACCOUNT_ID, label = ACCOUNT, addedAt = NOW - 30 * DAY)), activeId = ACCOUNT_ID),
        settings = NodeSettings(nodeName = "Desk"),
        consent = Consent(accepted = true, acceptedAt = NOW - 30 * DAY, textVersion = 1),
    )

    private fun readyEngine(kind: EngineKind) = EngineState(
        kind = kind,
        runtime = RuntimeView(phase = RuntimePhase.READY, version = "1.0.0"),
        signIn = SignIn.SignedIn(ACCOUNT),
        models = catalog.filter { it.engine == kind },
    )

    private fun busyChats(): List<ChatState> = listOf(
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
                user("chat-working", 3, "מעולה, תוסיף גם בדיקה לשדה ריק"),
                message("chat-working", 4, MessageRole.TOOL, "מריץ את הבדיקות של הטופס"),
            ),
            run = live(RunPhase.TOOL, "Running tests", minutesAgo = 1),
            queued = listOf(QueuedItem(id = "chat-working-q1", chatId = "chat-working", text = "אחר כך תעדכן את קובץ ה-README", engine = EngineKind.CODEX)),
        ),
        chat(
            id = "chat-starting", title = "Draft a note to the team", status = ChatStatus.STARTING, minutesAgo = 0,
            messages = listOf(user("chat-starting", 1, "Draft a short note telling the team the office is closed on Friday.")),
            run = live(RunPhase.STARTING, "Starting", minutesAgo = 0),
        ),
        chat(
            id = "chat-approval", title = "Clean up the build scripts", status = ChatStatus.NEEDS_APPROVAL, minutesAgo = 2,
            folder = garden, statusDetail = "rm -r build/old",
            messages = listOf(
                user(
                    "chat-approval", 1, "The build scripts repeat themselves. Can you tidy them up?",
                    attachments = listOf(
                        FileRef(
                            chatId = "chat-approval", root = FileRoot.PROJECT, path = "scripts/build.sh", name = "build.sh",
                            sizeBytes = 812, mimeType = "text/x-shellscript", sha256 = "3c7e9b2f".repeat(8),
                        ),
                    ),
                ),
                message("chat-approval", 2, MessageRole.TOOL, "Read scripts/build.sh"),
            ),
            run = live(RunPhase.TOOL, "Waiting for approval", minutesAgo = 2).copy(
                approval = ApprovalCard(
                    requestId = "approval-sample", title = "Run a command", summary = "Delete the old build output",
                    command = "rm -r build/old", waitingSince = at(2),
                ),
            ),
        ),
        chat(
            id = "chat-stopping", title = "Resize the screenshots", status = ChatStatus.STOPPING, minutesAgo = 3,
            messages = listOf(user("chat-stopping", 1, "Make every screenshot in the folder 1280 pixels wide.")),
            run = live(RunPhase.STOPPING, "Stopping", minutesAgo = 3),
        ),
        chat(
            id = "chat-question", title = "תכנון טיול משפחתי לצפון", status = ChatStatus.NEEDS_ANSWER, minutesAgo = 4,
            engine = EngineKind.CLAUDE, statusDetail = "באיזה חודש אתם מתכננים לצאת?",
            messages = listOf(
                user("chat-question", 1, "תעזור לי לתכנן טיול של שלושה ימים בצפון עם ילדים"),
                assistant("chat-question", 2, "בשמחה! לפני שאני בונה מסלול, יש לי שאלה אחת."),
            ),
            run = live(RunPhase.THINKING, "Waiting for an answer", minutesAgo = 4).copy(
                question = UserQuestion(id = "question-sample", question = "באיזה חודש אתם מתכננים לצאת?", options = listOf("אפריל", "מאי", "יוני")),
            ),
        ),
        chat(
            id = "chat-panel", title = "Choose a color theme", status = ChatStatus.NEEDS_PANEL, minutesAgo = 6,
            messages = listOf(
                user("chat-panel", 1, "Help me pick a theme for the app."),
                assistant("chat-panel", 2, "Here are the two themes that fit your colors."),
            ),
            run = live(RunPhase.THINKING, "Waiting for a choice", minutesAgo = 6).copy(
                panel = PanelCard(
                    id = "panel-sample", title = "Pick a theme", text = "Which theme should the app use?",
                    buttons = listOf(PanelButtonView(id = "light", label = "Light"), PanelButtonView(id = "dark", label = "Dark", primary = true)),
                ),
            ),
        ),
        chat(
            id = "chat-limit", title = "Summarize the meeting notes", status = ChatStatus.LIMIT_REACHED, minutesAgo = 9,
            resumesAt = NOW + 95 * MINUTE,
            messages = listOf(user("chat-limit", 1, "Summarize the notes from Tuesday's planning meeting.")),
            run = ended(RunOutcome.FAILED, "Usage limit reached"),
            limit = LimitView(
                stop = LimitStop(
                    sessionId = "chat-limit", target = LimitTarget(EngineKind.CODEX, ACCOUNT_ID),
                    resetsAt = NOW + 95 * MINUTE, stoppedAt = at(9),
                ),
                options = listOf(
                    LimitOptionView(target = "CODEX:$ACCOUNT_ID", engine = EngineKind.CODEX, account = ACCOUNT, freeAt = NOW + 95 * MINUTE, current = true),
                    LimitOptionView(target = "CLAUDE", engine = EngineKind.CLAUDE),
                ),
            ),
        ),
        chat(
            id = "chat-stop-unconfirmed", title = "Rename the holiday photos", status = ChatStatus.STOP_UNCONFIRMED, minutesAgo = 12,
            messages = listOf(
                user("chat-stop-unconfirmed", 1, "Rename the holiday photos by the date they were taken."),
                message("chat-stop-unconfirmed", 2, MessageRole.TOOL, "Renamed 14 of 40 files"),
            ),
            run = ended(RunOutcome.UNKNOWN, "Stop not confirmed").copy(stopConfirmed = false),
        ),
        chat(
            id = "chat-queue-held", title = "Write the release notes", status = ChatStatus.QUEUE_HELD, minutesAgo = 15,
            messages = listOf(
                user("chat-queue-held", 1, "Write release notes for version 2.4."),
                message("chat-queue-held", 2, MessageRole.ASSISTANT, "Here is a first draft:\n\n- Faster start-up", MessageState.INTERRUPTED),
            ),
            run = ended(RunOutcome.STOPPED, "Stopped").copy(stopConfirmed = true),
            queued = listOf(
                QueuedItem(id = "chat-queue-held-q1", chatId = "chat-queue-held", text = "Keep it under ten lines.", engine = EngineKind.CODEX, held = true),
                QueuedItem(id = "chat-queue-held-q2", chatId = "chat-queue-held", text = "Then write a German version.", engine = EngineKind.CODEX, held = true),
            ),
            queueHeld = true,
        ),
        chat(
            id = "chat-failed", title = "Update the dependencies", status = ChatStatus.FAILED, minutesAgo = 20, unread = true,
            statusDetail = "The engine stopped answering. Try again.",
            messages = listOf(
                user("chat-failed", 1, "Update the project's dependencies to their latest versions."),
                message("chat-failed", 2, MessageRole.TOOL, "Checked 12 dependencies"),
            ),
            run = RunView(
                phase = RunPhase.ERROR, runId = "run-chat-failed", status = "Failed", startedAt = at(21),
                outcome = RunOutcome.FAILED, failure = "The engine stopped answering. Try again.",
            ),
        ),
        chat(
            id = "chat-waiting-reset", title = "Translate the user guide", status = ChatStatus.WAITING_FOR_RESET, minutesAgo = 30,
            resumesAt = NOW + 40 * MINUTE,
            messages = listOf(user("chat-waiting-reset", 1, "Translate the user guide into Spanish.")),
            run = ended(RunOutcome.FAILED, "Waiting for the usage limit to reset"),
            limit = LimitView(
                plan = LimitPlan(continueAtReset = true),
                stop = LimitStop(
                    sessionId = "chat-waiting-reset", target = LimitTarget(EngineKind.CODEX, ACCOUNT_ID), resetsAt = NOW + 40 * MINUTE,
                    stoppedAt = at(30), phase = LimitPhase.WAITING, continueAt = NOW + 40 * MINUTE,
                ),
            ),
        ),
        chat(
            id = "chat-done", title = "Plan the vegetable beds", status = ChatStatus.DONE, minutesAgo = 45, unread = true,
            messages = listOf(
                user("chat-done", 1, "Plan four vegetable beds for a sunny backyard."),
                assistant("chat-done", 2, "Here is a plan for four beds.\n\n1. Tomatoes and basil\n2. Beans and peas\n3. Carrots and onions\n4. Lettuce and herbs"),
            ),
            run = ended(RunOutcome.COMPLETED, "Done"),
        ),
        chat(
            id = "chat-stopped", title = "Sort the inbox rules", status = ChatStatus.STOPPED, minutesAgo = 60,
            messages = listOf(user("chat-stopped", 1, "Suggest rules to sort my newsletters into one folder.")),
            run = ended(RunOutcome.STOPPED, "Stopped").copy(stopConfirmed = true),
        ),
        chat(
            id = "chat-idle", title = "Book club reading list", status = ChatStatus.IDLE, minutesAgo = 180,
            messages = listOf(
                user("chat-idle", 1, "Suggest three short novels for a book club."),
                assistant("chat-idle", 2, "Three short novels that start good talks:\n\n1. A lighthouse story\n2. A road trip story\n3. A family story"),
            ),
            run = ended(RunOutcome.COMPLETED, "Done"),
        ),
    )

    private fun at(minutesAgo: Long): Long = NOW - minutesAgo * MINUTE

    private fun live(phase: RunPhase, status: String, minutesAgo: Long) =
        RunView(phase = phase, runId = "run-" + status.lowercase().replace(' ', '-'), status = status, startedAt = at(minutesAgo))

    private fun ended(outcome: RunOutcome, status: String) = RunView(phase = RunPhase.IDLE, status = status, outcome = outcome)

    private fun message(
        chatId: String, n: Int, role: String, text: String,
        state: String = MessageState.COMPLETE, attachments: List<FileRef> = emptyList(),
    ) = ChatMessageView(id = "$chatId-m$n", role = role, text = text, createdAt = 0, state = state, attachments = attachments)

    private fun user(chatId: String, n: Int, text: String, attachments: List<FileRef> = emptyList()) =
        message(chatId, n, MessageRole.USER, text, attachments = attachments)

    private fun assistant(chatId: String, n: Int, text: String) = message(chatId, n, MessageRole.ASSISTANT, text)

    private fun chat(
        id: String,
        title: String,
        status: ChatStatus,
        minutesAgo: Long,
        messages: List<ChatMessageView>,
        run: RunView,
        engine: EngineKind = EngineKind.CODEX,
        folder: ChatFolder? = null,
        pinned: Boolean = false,
        unread: Boolean = false,
        statusDetail: String? = null,
        resumesAt: Long? = null,
        limit: LimitView? = null,
        queued: List<QueuedItem> = emptyList(),
        queueHeld: Boolean = false,
    ): ChatState = ChatState(
        chatId = id,
        summary = ChatSummary(
            id = id, title = title, homeNodeId = NODE_ID, engine = engine,
            createdAt = at(minutesAgo + 90), lastActivityAt = at(minutesAgo),
            folder = folder, pinned = pinned, pinOrder = if (pinned) 1 else 0,
            status = status, statusDetail = statusDetail, statusSince = at(minutesAgo), resumesAt = resumesAt,
            unread = unread, preview = messages.lastOrNull { it.role == MessageRole.ASSISTANT }?.text?.lineSequence()?.first(),
            queuedCount = queued.size,
        ),
        // The last message is the chat's latest activity; the ones before it came a minute apart.
        messages = messages.mapIndexed { i, m -> m.copy(createdAt = at(minutesAgo + messages.size - 1 - i)) },
        run = run,
        composer = if (run.active) {
            ComposerState(canStop = true, delivery = Delivery.STEER, choices = setOf(Delivery.STEER, Delivery.QUEUE), answersRequest = run.question != null)
        } else {
            ComposerState()
        },
        models = ModelSelection(engine = engine, catalog = catalog),
        limit = limit,
        queued = queued,
        queueHeld = queueHeld,
    )
}
