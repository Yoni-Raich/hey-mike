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

package dev.androidagent.node

import dev.androidagent.core.AgentModel
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.LimitPlan
import dev.androidagent.core.LimitStop
import dev.androidagent.core.LimitTarget
import dev.androidagent.core.ReasoningEffortOption
import dev.androidagent.core.ResetCredit
import dev.androidagent.core.ResetCredits
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.SavedAccount
import dev.androidagent.core.TokenUsage
import dev.androidagent.core.UsageLimit
import dev.androidagent.core.UserQuestion
import kotlinx.serialization.KSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.reflect.KClass

internal val sampleFile = FileRef(
    chatId = "c", root = FileRoot.PROJECT, path = "src/a.txt", name = "a.txt", sizeBytes = 12,
    mimeType = "text/plain", sha256 = "ab12",
)

/** One instance of every [Intent], every field set away from its default. */
internal val allIntents: List<Intent> = listOf(
    CreateChat(id = "i-CreateChat", engine = EngineKind.CLAUDE, folder = "s"),
    CloseBlankChat(id = "i-CloseBlankChat", chatId = "c"),
    SetChatFolder(id = "i-SetChatFolder", chatId = "c", folder = "s"),
    RenameChat(id = "i-RenameChat", chatId = "c", title = "s"),
    DeleteChat(id = "i-DeleteChat", chatId = "c"),
    PinChat(id = "i-PinChat", chatId = "c", pinned = true),
    MovePin(id = "i-MovePin", chatId = "c", beforeChatId = "s"),
    MarkSeen(id = "i-MarkSeen", chatId = "c"),
    MarkUnread(id = "i-MarkUnread", chatId = "c"),
    SaveDraft(id = "i-SaveDraft", chatId = "c", text = "s"),
    Submit(id = "i-Submit", chatId = "c", text = "s", delivery = Delivery.QUEUE),
    StageFiles(id = "i-StageFiles", chatId = "c", paths = listOf("a.txt")),
    StageChatFile(id = "i-StageChatFile", chatId = "c", file = sampleFile),
    UnstageFile(id = "i-UnstageFile", chatId = "c", file = sampleFile),
    SetPlanMode(id = "i-SetPlanMode", chatId = "c", on = true),
    Compact(id = "i-Compact", chatId = "c"),
    PostStatusNote(id = "i-PostStatusNote", chatId = "c"),
    StopChat(id = "i-StopChat", chatId = "c"),
    StopAll(id = "i-StopAll"),
    CancelQueued(id = "i-CancelQueued", chatId = "c", turnId = "s"),
    EditQueued(id = "i-EditQueued", chatId = "c", turnId = "s", text = "s"),
    SendQueuedNow(id = "i-SendQueuedNow", chatId = "c", turnId = "s"),
    ResumeQueue(id = "i-ResumeQueue", chatId = "c"),
    AnswerApproval(id = "i-AnswerApproval", chatId = "c", requestId = "s", choice = ApprovalChoice.ALLOW_FOR_CHAT),
    AnswerQuestion(id = "i-AnswerQuestion", chatId = "c", questionId = "s", answer = "s"),
    AnswerPanel(id = "i-AnswerPanel", chatId = "c", panelId = "s", buttonId = "s", values = mapOf("k" to "v")),
    PickModel(id = "i-PickModel", chatId = "c", engine = EngineKind.CLAUDE, model = "s"),
    PickEffort(id = "i-PickEffort", chatId = "c", effort = "s"),
    SetPermission(id = "i-SetPermission", chatId = "c", level = PermissionLevel.FULL),
    SaveLimitPlan(id = "i-SaveLimitPlan", chatId = "c", plan = LimitPlan(continueAtReset = true)),
    ContinueAtReset(id = "i-ContinueAtReset", chatId = "c"),
    CancelLimitWait(id = "i-CancelLimitWait", chatId = "c"),
    ContinueAfterLimit(id = "i-ContinueAfterLimit", chatId = "c"),
    SwitchAfterLimit(id = "i-SwitchAfterLimit", chatId = "c", target = "s"),
    DismissLimit(id = "i-DismissLimit", chatId = "c"),
    SetDefaultEngine(id = "i-SetDefaultEngine", engine = EngineKind.CLAUDE),
    SetEngineDefault(id = "i-SetEngineDefault", engine = EngineKind.CLAUDE, model = "s", effort = "s"),
    SetLongContext(id = "i-SetLongContext", on = true),
    SetDefaultPermission(id = "i-SetDefaultPermission", level = PermissionLevel.FULL),
    RenameNode(id = "i-RenameNode", name = "s"),
    PrepareEngine(id = "i-PrepareEngine", engine = EngineKind.CLAUDE),
    StartSignIn(id = "i-StartSignIn", engine = EngineKind.CLAUDE),
    CompleteSignIn(id = "i-CompleteSignIn", engine = EngineKind.CLAUDE, code = "s"),
    CancelSignIn(id = "i-CancelSignIn", engine = EngineKind.CLAUDE),
    SignOut(id = "i-SignOut", engine = EngineKind.CLAUDE),
    AddCodexAccount(id = "i-AddCodexAccount"),
    SwitchCodexAccount(id = "i-SwitchCodexAccount", accountId = "s"),
    RemoveCodexAccount(id = "i-RemoveCodexAccount", accountId = "s"),
    RefreshAccount(id = "i-RefreshAccount", engine = EngineKind.CLAUDE),
    RefreshUsage(id = "i-RefreshUsage", engine = EngineKind.CLAUDE),
    RefreshModels(id = "i-RefreshModels"),
    SetMemoryEnabled(id = "i-SetMemoryEnabled", on = true),
    SetMemoryAutoLearn(id = "i-SetMemoryAutoLearn", on = true),
    SetMemoryNightlyHour(id = "i-SetMemoryNightlyHour", hour = 3),
    WriteMemoryProfile(id = "i-WriteMemoryProfile", text = "s"),
    ClearMemory(id = "i-ClearMemory"),
    RestoreMemoryBackup(id = "i-RestoreMemoryBackup", backupId = "s"),
    RunMemoryReviewNow(id = "i-RunMemoryReviewNow"),
    AcceptConsent(id = "i-AcceptConsent", textVersion = 2),
    WithdrawConsent(id = "i-WithdrawConsent"),
    CheckForUpdate(id = "i-CheckForUpdate"),
    DownloadUpdate(id = "i-DownloadUpdate"),
    InstallUpdate(id = "i-InstallUpdate"),
    AcknowledgeRequest(id = "i-AcknowledgeRequest", requestId = "s"),
)

/** Every final class under [root], found through the sealed hierarchy. */
internal fun finalSubclasses(root: KClass<*>): Set<KClass<*>> =
    if (root.isSealed) root.sealedSubclasses.flatMap { finalSubclasses(it) }.toSet() else setOf(root)

internal fun fullChatSummary(id: String = "c") = ChatSummary(
    id = id, title = "Title", homeNodeId = "node-1", engine = EngineKind.CLAUDE, createdAt = 10, lastActivityAt = 20,
    titlePending = true, folder = ChatFolder("C:/work/app", "app"), parentChatId = "p", pinned = true, pinOrder = 3,
    blank = true, status = ChatStatus.NEEDS_ANSWER, statusDetail = "question", statusSince = 30, resumesAt = 40,
    fromHelper = true, unread = true, preview = "Done.", queuedCount = 2, helperCount = 1,
)

internal val fullQueuedItem = QueuedItem(
    id = "q", chatId = "c", text = "next", attachments = listOf(sampleFile), engine = EngineKind.CLAUDE,
    model = "m", effort = "high", planMode = true, held = true,
)

internal val fullModel = AgentModel(
    id = "m", displayName = "Model", reasoningEfforts = listOf(ReasoningEffortOption("high", "Thinks more")),
    defaultReasoningEffort = "high", description = "A model", engine = EngineKind.CLAUDE,
)

internal fun fullNodeState() = NodeState(
    phase = NodePhase.FAILED,
    problem = "Broken",
    chats = listOf(fullChatSummary()),
    queue = listOf(fullQueuedItem),
    engines = listOf(
        EngineState(
            kind = EngineKind.CLAUDE,
            runtime = RuntimeView(RuntimePhase.RUNNING, "Running", 0.5f, "1.2.3"),
            signIn = SignIn.SignedIn("me@example.com"),
            models = listOf(fullModel),
            usage = listOf(UsageLimit("5h", 42.5, 100, 300)),
            usageReadAt = 50,
            busy = true,
        ),
    ),
    codexAccounts = CodexAccounts(
        accounts = listOf(SavedAccount("a1", "me@example.com", 5)),
        activeId = "a1",
        switching = true,
        resetCredits = mapOf("a1" to ResetCredits(1, listOf(ResetCredit("r", "Reset", 1, 2)))),
    ),
    settings = NodeSettings(
        nodeName = "Desk", defaultEngine = EngineKind.CLAUDE,
        engineDefaults = mapOf(EngineKind.CODEX to EngineDefault("gpt", "low")),
        longContext = true, defaultPermission = PermissionLevel.FULL,
    ),
    memory = MemorySummary(enabled = true, autoLearn = true, nightlyHour = 3, busy = true, nextRunAt = 60, hasProfile = true),
    consent = Consent(accepted = true, acceptedAt = 70, textVersion = 2),
    recentFolders = listOf(RecentFolder("C:/work/app", "app", 80)),
    nodes = listOf(PairedNode("n2", "Phone", NodeKind.PHONE, reachable = true)),
    update = AppUpdate(UpdatePhase.DOWNLOADING, "2.0.0", 0.25f, "https://notes", "Downloading"),
)

internal fun fullChatState() = ChatState(
    chatId = "c",
    gone = false,
    loading = true,
    summary = fullChatSummary(),
    messages = listOf(ChatMessageView("m1", "assistant", "Hi", 5, "streaming", listOf(sampleFile))),
    run = RunView(
        phase = RunPhase.TOOL, runId = "r", status = "Running a command", tool = "shell", startedAt = 6, delegated = true,
        approval = ApprovalCard("req", "Run a command", "ls", "ls -la", setOf(ApprovalChoice.ALLOW_FOR_CHAT), 7),
        question = UserQuestion("qq", "Which?", listOf("A", "B")),
        panel = PanelCard("p", "Panel", "Pick", listOf(PanelButtonView("b", "OK", primary = true))),
        outcome = RunOutcome.UNKNOWN, stopConfirmed = false, failure = "Oops",
    ),
    composer = ComposerState(
        canSubmit = false, blocked = ComposerBlock.COMPACTING, delivery = Delivery.QUEUE,
        choices = setOf(Delivery.QUEUE, Delivery.STEER), forced = DeliveryForce.ATTACHMENTS, answersRequest = true,
        canStop = true, canCompact = true, canPlan = true, canRunEngineCommands = true, canChangeFolder = true,
    ),
    models = ModelSelection(
        engine = EngineKind.CLAUDE, model = "m", effort = "high",
        pending = PendingPickView(EngineKind.CODEX, "gpt", "low", waitsForIdle = true),
        catalog = listOf(fullModel), loading = true,
    ),
    planMode = true,
    permission = PermissionLevel.FULL,
    usage = TokenUsage(100, 60, 40, 10, 200_000, 50_000),
    limit = LimitView(
        plan = LimitPlan(continueAtReset = true, switchTo = listOf(LimitTarget(EngineKind.CODEX, "a1"))),
        stop = LimitStop(
            sessionId = "c", target = LimitTarget(EngineKind.CLAUDE), resetsAt = 9, stoppedAt = 8,
            phase = LimitPhase.WAITING, continueAt = 10, tried = listOf("CLAUDE"), attempts = 1, reason = "None left",
        ),
        options = listOf(LimitOptionView("CODEX:a1", EngineKind.CODEX, "me@example.com", 11, current = true)),
    ),
    staged = listOf(sampleFile),
    queued = listOf(fullQueuedItem),
    queueHeld = true,
    draft = Draft("draft", 4),
    compactingSince = 12,
    helpers = listOf(HelperView("h", "hc", "Helper", "task", "running", "half", "done", "m", "high", active = true)),
    skills = listOf(SkillView("skill", "Skill", "short", enabled = false, brandColor = "#112233", defaultPrompt = "go")),
    commands = listOf(CommandView("compact", "Compact the chat", "[focus]", builtIn = true)),
    engineThreadId = "t",
)

class ContractSerializationTest {
    private inline fun <reified T : Any> assertEveryClassRoundTrips(values: List<T>) {
        assertEquals(finalSubclasses(T::class), values.map { it::class }.toSet())
        val serializer: KSerializer<T> = serializer()
        for (value in values) {
            val text = ContractJson.encodeToString(serializer, value)
            assertEquals(text, value, ContractJson.decodeFromString(serializer, text))
        }
    }

    @Test fun everyIntentSurvivesARoundTrip() = assertEveryClassRoundTrips(allIntents)

    @Test fun everyIntentResultSurvivesARoundTrip() = assertEveryClassRoundTrips<IntentResult>(
        listOf(IntentResult.Accepted("i", "v"), IntentResult.Refused("i", RefusalCode.LOCAL_ONLY, "Not from here.")),
    )

    @Test fun everyQuerySurvivesARoundTrip() = assertEveryClassRoundTrips<Query>(
        listOf(
            Query.Outcome("i"),
            Query.Files("c", FileRoot.PROJECT, "src"),
            Query.MemoryProfile,
            Query.SearchChats("text", 5),
        ),
    )

    @Test fun everyQueryResultSurvivesARoundTrip() = assertEveryClassRoundTrips<QueryResult>(
        listOf(
            QueryResult.Outcome(IntentResult.Accepted("i", "v")),
            QueryResult.Files(listOf(FileEntry(sampleFile, isDirectory = false, modifiedAt = 3, change = FileChange.ADDED)), truncated = true),
            QueryResult.MemoryProfile("profile", listOf(MemoryBackup("b", 4))),
            QueryResult.Chats(listOf(ChatHit("c", "Title", "snippet", "m"))),
            QueryResult.Failed(RefusalCode.NOT_FOUND, "No such chat."),
        ),
    )

    @Test fun everyUiRequestSurvivesARoundTrip() = assertEveryClassRoundTrips<UiRequest>(
        listOf(
            UiRequest.OpenChat("r", "c"),
            UiRequest.SeedDraft("r", "c", "text"),
            UiRequest.OpenSettings("r", "accounts"),
        ),
    )

    @Test fun everySignInSurvivesARoundTrip() = assertEveryClassRoundTrips<SignIn>(
        listOf(
            SignIn.Unknown,
            SignIn.SignedOut,
            SignIn.InProgress("https://x", "ABCD-1234", needsPastedCode = true),
            SignIn.SignedIn("me@example.com"),
        ),
    )

    @Test fun aFullNodeStateSurvivesARoundTrip() {
        val state = fullNodeState()
        assertEquals(state, ContractJson.decodeFromString<NodeState>(ContractJson.encodeToString(state)))
    }

    @Test fun aFullChatStateSurvivesARoundTrip() {
        val state = fullChatState()
        assertEquals(state, ContractJson.decodeFromString<ChatState>(ContractJson.encodeToString(state)))
    }

    @Test fun aGoneChatStateSurvivesARoundTrip() {
        val state = ChatState("c", gone = true)
        assertEquals(state, ContractJson.decodeFromString<ChatState>(ContractJson.encodeToString(state)))
    }

    @Test fun aFileRefAndAChatSummarySurviveARoundTripAtTheTopLevel() {
        assertEquals(sampleFile, ContractJson.decodeFromString<FileRef>(ContractJson.encodeToString(sampleFile)))
        val summary = fullChatSummary()
        assertEquals(summary, ContractJson.decodeFromString<ChatSummary>(ContractJson.encodeToString(summary)))
    }

    @Test fun aSkillTravelsWithoutItsPath() {
        val skill = AgentSkill("skill", "does things", "/skills/skill", "user", false, "Skill", "short", "#112233", "go")
        val view = skill.toView()
        assertEquals(SkillView("skill", "Skill", "short", enabled = false, brandColor = "#112233", defaultPrompt = "go"), view)
        assertFalse(ContractJson.encodeToString(view).contains("/skills/skill"))
    }

    @Test fun aSkillWithoutDisplayTextShowsItsNameAndDescription() {
        val view = AgentSkill("skill", "does things", "/skills/skill", "user").toView()
        assertEquals(SkillView("skill", "skill", "does things"), view)
    }

    @Test fun anUnknownFieldIsIgnored() {
        assertEquals(ChatState(chatId = "c"), ContractJson.decodeFromString<ChatState>("""{"chatId":"c","futureField":1}"""))
    }

    @Test fun completeSignInDoesNotPrintTheCode() {
        val text = CompleteSignIn(id = "i", engine = EngineKind.CODEX, code = "SECRET-CODE").toString()
        assertEquals("CompleteSignIn(id=i, engine=CODEX)", text)
        assertFalse(text.contains("SECRET"))
        assertTrue(allIntents.any { it is CompleteSignIn })
    }
}
