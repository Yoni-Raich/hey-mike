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

import kotlinx.serialization.KSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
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
    CreateChat(id = "i-CreateChat", engine = Engine.CLAUDE, folder = "s"),
    CloseBlankChat(id = "i-CloseBlankChat", chatId = "c"),
    SetChatFolder(id = "i-SetChatFolder", chatId = "c", folder = "s"),
    RenameChat(id = "i-RenameChat", chatId = "c", title = "s"),
    DeleteChat(id = "i-DeleteChat", chatId = "c"),
    PinChat(id = "i-PinChat", chatId = "c", pinned = true),
    MovePin(id = "i-MovePin", chatId = "c", beforeChatId = "s"),
    MarkSeen(id = "i-MarkSeen", chatId = "c"),
    MarkUnread(id = "i-MarkUnread", chatId = "c"),
    SaveDraft(id = "i-SaveDraft", chatId = "c", text = "s"),
    Submit(id = "i-Submit", chatId = "c", text = "s", delivery = Delivery.QUEUE, skill = "skill"),
    EditAndRun(id = "i-EditAndRun", chatId = "c", messageId = "m", text = "s", files = listOf(sampleFile), skill = "skill"),
    ContinueInNewChat(id = "i-ContinueInNewChat", chatId = "c", messageId = "m"),
    StageFiles(id = "i-StageFiles", chatId = "c", paths = listOf("a.txt")),
    StageChatFile(id = "i-StageChatFile", chatId = "c", file = sampleFile),
    UnstageFile(id = "i-UnstageFile", chatId = "c", file = sampleFile),
    SetPlanMode(id = "i-SetPlanMode", chatId = "c", on = true),
    Compact(id = "i-Compact", chatId = "c"),
    PostStatusNote(id = "i-PostStatusNote", chatId = "c"),
    StopChat(id = "i-StopChat", chatId = "c"),
    CheckStop(id = "i-CheckStop", chatId = "c"),
    ForceStop(id = "i-ForceStop", chatId = "c"),
    StopAll(id = "i-StopAll"),
    RepeatHelper(id = "i-RepeatHelper", chatId = "c", helperId = "h"),
    CancelQueued(id = "i-CancelQueued", chatId = "c", itemId = "s"),
    EditQueued(id = "i-EditQueued", chatId = "c", itemId = "s", text = "s"),
    SendQueuedNow(id = "i-SendQueuedNow", chatId = "c", itemId = "s"),
    ResumeQueue(id = "i-ResumeQueue", chatId = "c"),
    AnswerApproval(id = "i-AnswerApproval", chatId = "c", approvalId = "s", choice = ApprovalChoice.ALLOW_FOR_CHAT),
    AnswerQuestion(id = "i-AnswerQuestion", chatId = "c", questionId = "s", answer = "s"),
    AnswerPanel(id = "i-AnswerPanel", chatId = "c", panelId = "s", buttonId = "s", values = mapOf("k" to "v")),
    PickModel(id = "i-PickModel", chatId = "c", engine = Engine.CLAUDE, model = "s"),
    PickEffort(id = "i-PickEffort", chatId = "c", effort = "s"),
    SetPermission(id = "i-SetPermission", chatId = "c", level = PermissionLevel.FULL),
    SaveLimitPlan(
        id = "i-SaveLimitPlan", chatId = "c",
        plan = LimitPlanView(continueAtReset = true, switchTo = listOf(SwitchTarget(Engine.CODEX, "a1"))),
    ),
    ContinueAtReset(id = "i-ContinueAtReset", chatId = "c"),
    CancelLimitWait(id = "i-CancelLimitWait", chatId = "c"),
    ContinueAfterLimit(id = "i-ContinueAfterLimit", chatId = "c"),
    SwitchAfterLimit(id = "i-SwitchAfterLimit", chatId = "c", target = SwitchTarget(Engine.CODEX, "a1")),
    DismissLimit(id = "i-DismissLimit", chatId = "c"),
    SetDefaultEngine(id = "i-SetDefaultEngine", engine = Engine.CLAUDE),
    SetEngineDefault(id = "i-SetEngineDefault", engine = Engine.CLAUDE, model = "s", effort = "s"),
    SetLongContext(id = "i-SetLongContext", on = true),
    SetDefaultPermission(id = "i-SetDefaultPermission", level = PermissionLevel.FULL),
    RenameNode(id = "i-RenameNode", name = "s"),
    PrepareEngine(id = "i-PrepareEngine", engine = Engine.CLAUDE),
    StartSignIn(id = "i-StartSignIn", engine = Engine.CLAUDE),
    CompleteSignIn(id = "i-CompleteSignIn", engine = Engine.CLAUDE, code = "s"),
    CancelSignIn(id = "i-CancelSignIn", engine = Engine.CLAUDE),
    SignOut(id = "i-SignOut", engine = Engine.CLAUDE),
    AddCodexAccount(id = "i-AddCodexAccount"),
    SwitchCodexAccount(id = "i-SwitchCodexAccount", accountId = "s"),
    RemoveCodexAccount(id = "i-RemoveCodexAccount", accountId = "s"),
    RefreshAccount(id = "i-RefreshAccount", engine = Engine.CLAUDE),
    RefreshUsage(id = "i-RefreshUsage", engine = Engine.CLAUDE),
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
    id = id, title = "Title", homeNodeId = "node-1", engine = Engine.CLAUDE, createdAt = 10, lastActivityAt = 20,
    titlePending = true, folder = ChatFolder("C:/work/app", "app", missing = true), parentChatId = "p", pinned = true, pinOrder = 3,
    blank = true, status = ChatStatus.NEEDS_ANSWER, statusDetail = "question", statusSince = 30, resumesAt = 40,
    fromHelper = true, unread = true, preview = "Done.", queuedCount = 2, helperCount = 1,
    needsYou = true, inProgress = true,
)

internal val fullQueuedItem = QueuedItem(
    id = "q", chatId = "c", text = "next", attachments = listOf(sampleFile), engine = Engine.CLAUDE,
    model = "m", effort = "high", planMode = true, held = true,
)

internal val fullModel = ModelView(
    id = "m", engine = Engine.CLAUDE, displayName = "Model", efforts = listOf(EffortOption("high", "Thinks more")),
    defaultEffort = "high", description = "A model",
)

internal fun fullNodeState() = NodeState(
    phase = NodePhase.FAILED,
    problem = "Broken",
    chats = listOf(fullChatSummary()),
    queue = listOf(fullQueuedItem),
    engines = listOf(
        EngineState(
            kind = Engine.CLAUDE,
            runtime = RuntimeView(RuntimeStage.RUNNING, "Running", 0.5f, "1.2.3"),
            signIn = SignIn.SignedIn("me@example.com"),
            models = listOf(fullModel),
            usage = listOf(UsageLimitView("5h", 42.5, 100, 300)),
            usageReadAt = 50,
            busy = true,
        ),
    ),
    codexAccounts = CodexAccounts(
        accounts = listOf(AccountView("a1", "me@example.com", 5)),
        activeId = "a1",
        switching = true,
        resetCredits = mapOf("a1" to ResetCreditsView(1, listOf(ResetCreditView("r", "Reset", 1, 2)))),
    ),
    settings = NodeSettings(
        nodeName = "Desk", defaultEngine = Engine.CLAUDE,
        engineDefaults = mapOf(Engine.CODEX to EngineDefault("gpt", "low")),
        longContext = true, defaultPermission = PermissionLevel.FULL,
    ),
    memory = MemorySummary(enabled = true, autoLearn = true, nightlyHour = 3, busy = true, nextRunAt = 60, hasProfile = true),
    consent = Consent(accepted = true, acceptedAt = 70, textVersion = 2),
    recentFolders = listOf(RecentFolder("C:/work/app", "app", 80)),
    nodes = listOf(PairedNode("n2", "Phone", NodeKind.PHONE, reachable = true)),
    update = AppUpdate(UpdatePhase.DOWNLOADING, "2.0.0", 0.25f, "https://notes", "Downloading"),
)

internal val fullApprovalCard = ApprovalCard(
    id = "req", kind = ApprovalKind.COMMAND, title = "Run a command", summary = "ls", command = "ls -la",
    workingFolder = "C:/work/app", files = listOf("src/a.txt"), reason = "To look", choices = setOf(ApprovalChoice.ALLOW_FOR_CHAT),
    waitingSince = 7,
)

internal val fullLimitView = LimitView(
    plan = LimitPlanView(continueAtReset = true, switchTo = listOf(SwitchTarget(Engine.CODEX, "a1"))),
    stop = LimitStopView(
        target = SwitchTarget(Engine.CLAUDE), stoppedAt = 8, resetsAt = 9, stage = LimitStage.WAITING, continueAt = 10,
        reason = "None left",
    ),
    options = listOf(LimitOptionView(SwitchTarget(Engine.CODEX, "a1"), "me@example.com", 11, current = true)),
)

internal fun fullChatState() = ChatState(
    chatId = "c",
    gone = false,
    loading = true,
    summary = fullChatSummary(),
    messages = listOf(ChatMessageView("m1", "assistant", "Hi", 5, "streaming", listOf(sampleFile), steered = true)),
    run = RunView(
        stage = RunStage.TOOL, runId = "r", status = "Running a command", tool = "shell", startedAt = 6, delegated = true,
        approval = fullApprovalCard,
        question = QuestionCard("qq", "Which?", listOf("A", "B")),
        panel = PanelCard("p", "Panel", "Pick", listOf(PanelButtonView("b", "OK", primary = true))),
        result = RunResult.UNCERTAIN, stopConfirmed = false, failure = "Oops",
    ),
    composer = ComposerState(
        canSubmit = false, blocked = ComposerBlock.FOLDER_MISSING, delivery = Delivery.QUEUE,
        choices = setOf(Delivery.QUEUE, Delivery.STEER), forced = DeliveryForce.STOPPING, answersRequest = true,
        canStop = true, canCompact = true, canPlan = true, canRunEngineCommands = true, canChangeFolder = true,
    ),
    selection = ModelSelection(
        engine = Engine.CLAUDE, model = "m", effort = "high",
        pending = PendingPickView(Engine.CODEX, "gpt", "low", waitsForIdle = true),
        catalog = listOf(fullModel), loading = true,
    ),
    planMode = true,
    permission = PermissionLevel.FULL,
    usage = TokenUsageView(100, 60, 40, 10, 200_000, 50_000),
    limit = fullLimitView,
    staged = listOf(sampleFile),
    queued = listOf(fullQueuedItem),
    queueHeld = true,
    queueHoldReason = QueueHoldReason.RESTARTED,
    draft = Draft("draft", 4),
    compactingSince = 12,
    helpers = listOf(HelperView("h", "hc", "Helper", "task", HelperStatus.RUNNING, "half", "done", "m", "high", active = true,
        parentChatId = "c", engine = Engine.CLAUDE, createdAt = 1, startedAt = 2, endedAt = 3, checking = true, continuesAt = 4, repeatable = true)),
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

    private inline fun <reified T> assertRoundTrips(value: T) {
        assertEquals(value, ContractJson.decodeFromString<T>(ContractJson.encodeToString(value)))
    }

    @Test fun everyIntentSurvivesARoundTrip() = assertEveryClassRoundTrips(allIntents)

    @Test fun everyIntentResultSurvivesARoundTrip() = assertEveryClassRoundTrips<IntentResult>(
        listOf(IntentResult.Accepted("i", "v"), IntentResult.Refused("i", RefusalCode.LOCAL_ONLY, "Not from here."), IntentResult.Unrecognized("i")),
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
            QueryResult.Unrecognized,
        ),
    )

    @Test fun everyUiRequestSurvivesARoundTrip() = assertEveryClassRoundTrips<UiRequest>(
        listOf(
            UiRequest.OpenChat("r", "c"),
            UiRequest.SeedDraft("r", "c", "text"),
            UiRequest.OpenSettings("r", SettingsPage.ACCOUNTS),
            UiRequest.Notice("r", "The message could not be sent.", chatId = "c", intentId = "i"),
            UiRequest.Unrecognized("r"),
        ),
    )

    @Test fun everySignInSurvivesARoundTrip() = assertEveryClassRoundTrips<SignIn>(
        listOf(
            SignIn.Unknown,
            SignIn.SignedOut,
            SignIn.InProgress("https://x", "ABCD-1234", needsPastedCode = true),
            SignIn.SignedIn("me@example.com"),
            SignIn.Failed("The code expired."),
            SignIn.Unrecognized,
        ),
    )

    @Test fun theNewIntentsSurviveARoundTrip() {
        assertRoundTrips<Intent>(CheckStop(id = "i", chatId = "c"))
        assertRoundTrips<Intent>(ForceStop(id = "i", chatId = "c"))
        assertEquals("""{"type":"CheckStop","id":"i","chatId":"c"}""", ContractJson.encodeToString<Intent>(CheckStop("i", "c")))
        assertEquals("""{"type":"ForceStop","id":"i","chatId":"c"}""", ContractJson.encodeToString<Intent>(ForceStop("i", "c")))
    }

    @Test fun everyNewValueTypeSurvivesARoundTrip() {
        for (engine in Engine.entries) assertRoundTrips(engine)
        for (stage in RunStage.entries) assertRoundTrips(stage)
        for (result in RunResult.entries) assertRoundTrips(result)
        for (stage in RuntimeStage.entries) assertRoundTrips(stage)
        for (stage in LimitStage.entries) assertRoundTrips(stage)
        for (kind in ApprovalKind.entries) assertRoundTrips(kind)
        for (reason in QueueHoldReason.entries) assertRoundTrips(reason)
        assertRoundTrips(EffortOption("high", "Thinks more"))
        assertRoundTrips(fullModel)
        assertRoundTrips(ModelView("m", Engine.CODEX))
        assertRoundTrips(TokenUsageView(100, 60, 40, 10, 200_000, 50_000))
        assertRoundTrips(UsageLimitView("5h", null, 100, 300))
        assertRoundTrips(ResetCreditView("r", "Reset", 1, 2))
        assertRoundTrips(ResetCreditsView(1, listOf(ResetCreditView("r"))))
        assertRoundTrips(AccountView("a1", "me@example.com", 5))
        assertRoundTrips(QuestionCard("q", "Which?", listOf("A")))
        assertRoundTrips(SwitchTarget(Engine.CODEX, "a1"))
        assertRoundTrips(LimitPlanView(continueAtReset = true, switchTo = listOf(SwitchTarget(Engine.CLAUDE))))
        assertRoundTrips(fullLimitView.stop!!)
        assertRoundTrips(fullLimitView)
        assertRoundTrips(fullApprovalCard)
        assertRoundTrips(ApprovalCard(id = "a", title = "t", summary = "s"))
        assertRoundTrips(ChatFolder("C:/work/app", "app", missing = true))
        assertRoundTrips(ChatMessageView("m", MessageRole.USER, "go on", 1, steered = true))
    }

    @Test fun aModelShowsItsIdWhenItHasNoName() {
        val model = ContractJson.decodeFromString<ModelView>("""{"id":"gpt-5","engine":"CODEX"}""")
        assertEquals(ModelView("gpt-5", Engine.CODEX, displayName = "gpt-5"), model)
    }

    @Test fun anEncodedNodeInfoHoldsItsContractVersion() {
        val info = NodeInfo(id = "n", kind = NodeKind.DESKTOP, appVersion = "1.0", contractVersion = CONTRACT_VERSION)
        val json = ContractJson.parseToJsonElement(ContractJson.encodeToString(info)).jsonObject
        assertEquals(CONTRACT_VERSION.toString(), json["contractVersion"].toString())
        assertRoundTrips(info)
    }

    @Test fun aFullNodeStateSurvivesARoundTrip() = assertRoundTrips(fullNodeState())

    @Test fun aFullChatStateSurvivesARoundTrip() = assertRoundTrips(fullChatState())

    @Test fun aGoneChatStateSurvivesARoundTrip() = assertRoundTrips(ChatState("c", gone = true))

    @Test fun aFileRefAndAChatSummarySurviveARoundTripAtTheTopLevel() {
        assertRoundTrips(sampleFile)
        assertRoundTrips(fullChatSummary())
    }

    @Test fun anUnknownFieldIsIgnored() {
        assertEquals(ChatState(chatId = "c"), ContractJson.decodeFromString<ChatState>("""{"chatId":"c","futureField":1}"""))
    }

    @Test fun completeSignInDoesNotPrintTheCode() {
        val text = CompleteSignIn(id = "i", engine = Engine.CODEX, code = "SECRET-CODE").toString()
        assertEquals("CompleteSignIn(id=i, engine=CODEX)", text)
        assertFalse(text.contains("SECRET"))
        assertTrue(allIntents.any { it is CompleteSignIn })
    }
}
