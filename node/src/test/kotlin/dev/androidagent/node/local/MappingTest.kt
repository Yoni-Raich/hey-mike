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

package dev.androidagent.node.local

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AccountVaultState
import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentModel
import dev.androidagent.core.AgentPanel
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.AgentTaskStatus
import dev.androidagent.core.ButtonStyle
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.LimitPlan
import dev.androidagent.core.LimitReached
import dev.androidagent.core.LimitStop
import dev.androidagent.core.LimitTarget
import dev.androidagent.core.PanelBlock
import dev.androidagent.core.PanelButton
import dev.androidagent.core.PendingPick
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.ReasoningEffortOption
import dev.androidagent.core.ResetCredit
import dev.androidagent.core.ResetCredits
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.SavedAccount
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.TokenUsage
import dev.androidagent.core.UsageLimit
import dev.androidagent.core.UserMemoryConfig
import dev.androidagent.core.UserMemorySnapshot
import dev.androidagent.core.UserQuestion
import dev.androidagent.node.AccountView
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.CommandView
import dev.androidagent.node.EffortOption
import dev.androidagent.node.Engine
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.HelperView
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.LimitStage
import dev.androidagent.node.LimitStopView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.ModelView
import dev.androidagent.node.PanelButtonView
import dev.androidagent.node.PanelCard
import dev.androidagent.node.PendingPickView
import dev.androidagent.node.QuestionCard
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.ResetCreditView
import dev.androidagent.node.ResetCreditsView
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.SkillView
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.TokenUsageView
import dev.androidagent.node.UsageLimitView
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.androidagent.core.MemoryBackup as CoreMemoryBackup
import dev.androidagent.node.MemoryBackup as NodeMemoryBackup

class MappingTest {
    @Test
    fun `seconds become milliseconds`() {
        assertEquals(UsageLimitView("5h", 42.5, 1_700_000_000_000, 300), UsageLimit("5h", 42.5, 1_700_000_000, 300).toView())
        assertEquals(UsageLimitView("weekly", null, null, null), UsageLimit("weekly", null).toView())
        assertEquals(ResetCreditView("c1", "Bonus", 1_700_000_000_000, 1_700_086_400_000), ResetCredit("c1", "Bonus", 1_700_000_000, 1_700_086_400).toView())
        assertEquals(ResetCreditView("c2"), ResetCredit("c2").toView())
        assertEquals(1_700_000_123_000, LimitReached(resetsAt = 1_700_000_123).resetsAtMillis())
        assertNull(LimitReached().resetsAtMillis())
    }

    @Test
    fun `reset credits that expired are dropped, by a clock in milliseconds`() {
        val credits = ResetCredits(2, listOf(ResetCredit("old", expiresAt = 1_000), ResetCredit("new", expiresAt = 3_000)))
        assertEquals(ResetCreditsView(1, listOf(ResetCreditView("new", expiresAt = 3_000_000))), credits.toView(nowMillis = 2_000_000))
    }

    @Test
    fun `milliseconds stay`() {
        val stop = LimitStop(
            sessionId = "chat", target = LimitTarget(EngineKind.CODEX, "acc-2"), resetsAt = 1_700_000_500_000,
            stoppedAt = 1_700_000_000_000, phase = LimitPhase.WAITING, continueAt = 1_700_000_600_000,
            tried = listOf("CODEX:acc-1"), attempts = 2, reason = "Every account is out of usage.",
        )
        assertEquals(
            LimitStopView(SwitchTarget(Engine.CODEX, "acc-2"), 1_700_000_000_000, 1_700_000_500_000, LimitStage.WAITING, 1_700_000_600_000, "Every account is out of usage."),
            stop.toView(),
        )
        assertEquals(AccountView("acc-1", "dana@example.com", 1_700_000_000_000), SavedAccount("acc-1", "dana@example.com", 1_700_000_000_000).toView())
    }

    @Test
    fun `an unknown outcome is UNCERTAIN`() {
        assertEquals(RunResult.UNCERTAIN, RunOutcome.UNKNOWN.toResult())
        assertEquals(RunResult.COMPLETED, RunOutcome.COMPLETED.toResult())
        assertEquals(RunResult.FAILED, RunOutcome.FAILED.toResult())
        assertEquals(RunResult.STOPPED, RunOutcome.STOPPED.toResult())
    }

    @Test
    fun `the run stage`() {
        assertEquals(RunStage.STARTING, RunState(RunPhase.STARTING).stage())
        assertEquals(RunStage.THINKING, RunState(RunPhase.THINKING).stage())
        assertEquals(RunStage.TOOL, RunState(RunPhase.TOOL, toolName = "read_file").stage())
        assertEquals(RunStage.TOOL, RunState(RunPhase.TOOL).stage())
        // A name left behind by an earlier call is not a tool running now.
        assertEquals(RunStage.THINKING, RunState(RunPhase.THINKING, toolName = "read_file").stage())
        assertEquals(RunStage.CONTROLLING, RunState(RunPhase.TOOL, toolName = "tap", controlling = true).stage())
        assertEquals(RunStage.CONTROLLING, RunState(RunPhase.CONTROLLING, controlling = true).stage())
        assertEquals(RunStage.STOPPING, RunState(RunPhase.STOPPING).stage())
        assertEquals(RunStage.ERROR, RunState(RunPhase.ERROR, controlling = true).stage())
        assertEquals(RunStage.IDLE, RunState().stage())
        assertEquals(RunStage.IDLE, RunState(RunPhase.IDLE, controlling = true).stage())
    }

    @Test
    fun `every EngineKind has its Engine and back - Engine UNKNOWN has none`() {
        for (kind in EngineKind.entries) {
            val engine = kind.toEngine()
            assertEquals(kind.name, engine.name)
            assertEquals(kind, engine.toKind())
        }
        assertNull(Engine.UNKNOWN.toKind())
        assertEquals(EngineKind.entries.size, Engine.entries.count { it.toKind() != null })
        assertEquals(LimitTarget(EngineKind.CLAUDE), SwitchTarget(Engine.CLAUDE).toTarget())
        assertNull(SwitchTarget(Engine.UNKNOWN, "x").toTarget())
    }

    @Test
    fun `a role or state string the contract does not know maps to its UNKNOWN value, never throws`() {
        // A message's role and state are open strings in the contract, kept as stored: they have no
        // UNKNOWN value, and a UI draws a value it does not know as its neutral case.
        val odd = ChatMessage("m", "chat", "hologram", "hi", 5, state = "sparkling")
        assertEquals("hologram", odd.toView(steered = false) { null }.role)
        assertEquals("sparkling", odd.toView(steered = false) { null }.state)
        assertEquals(MessageRole.ASSISTANT, ChatMessage("m", "chat", "assistant", "hi", 5).toView(false) { null }.role)
        // A helper's status has one.
        assertEquals(HelperStatus.UNKNOWN, task(status = "levitating").toView().status)
        assertEquals(HelperStatus.STOPPING, task(status = "cancelling").toView().status)
        for (status in AgentTaskStatus.entries) assertEquals(status.wire, task(status = status.wire).toView().status)
        // A word this build does not know is work in progress: it must not look finished.
        assertTrue(task(status = "levitating").toView().active)
        for (phase in RuntimePhase.entries) assertEquals(phase.name, RuntimeStatus(phase).toView().stage.name)
        for (phase in LimitPhase.entries) assertEquals(phase.name, phase.toStage().name)
    }

    @Test
    fun `the runtime view`() {
        assertEquals(RuntimeView(RuntimeStage.PREPARING, "Downloading", 0.5f, "1.2.3"), RuntimeStatus(RuntimePhase.PREPARING, "Downloading", 0.5f, "1.2.3").toView())
    }

    @Test
    fun `AccountStatus signed in, signed out, waiting with a URL and a code`() {
        assertEquals(SignIn.SignedIn("dana@example.com"), AccountStatus(true, "dana@example.com").toSignIn(EngineKind.CODEX))
        assertEquals(SignIn.SignedOut, AccountStatus(false, "Sign in to Codex").toSignIn(EngineKind.CODEX))
        assertEquals(
            SignIn.InProgress("https://auth.example.com/device", "ABCD-1234", needsPastedCode = false),
            AccountStatus(false, "Complete sign-in in your browser", "https://auth.example.com/device", "ABCD-1234").toSignIn(EngineKind.CODEX),
        )
        // Claude's browser sign-in gives a link and wants the code pasted back.
        assertEquals(
            SignIn.InProgress("https://claude.example.com/oauth", null, needsPastedCode = true),
            AccountStatus(false, "Sign in to Claude", loginUrl = "https://claude.example.com/oauth").toSignIn(EngineKind.CLAUDE),
        )
        // The label of a signed-in account is all that travels: an empty one is still signed in.
        assertEquals(SignIn.SignedIn(""), AccountStatus(true, "").toSignIn(EngineKind.CLAUDE))
    }

    @Test
    fun `AgentModel to ModelView`() {
        val model = AgentModel(
            id = "claude-opus", displayName = "Opus", description = "The largest",
            reasoningEfforts = listOf(ReasoningEffortOption("low", "Fast"), ReasoningEffortOption("high")),
            defaultReasoningEffort = "high", engine = EngineKind.CLAUDE,
        )
        assertEquals(
            ModelView("claude-opus", Engine.CLAUDE, "Opus", listOf(EffortOption("low", "Fast"), EffortOption("high", "")), "high", "The largest"),
            model.toView(),
        )
    }

    @Test
    fun `AgentSkill to SkillView, with no path`() {
        val skill = AgentSkill(
            name = "pdf", description = "Long description", path = "C:\\Users\\dana\\.codex\\skills\\pdf\\SKILL.md", scope = "user",
            enabled = false, displayName = "PDF tools", shortDescription = "Read PDFs", brandColor = "#FF0000", defaultPrompt = "Read this PDF",
        )
        assertEquals(SkillView("pdf", "PDF tools", "Read PDFs", false, "#FF0000", "Read this PDF"), skill.toView())
        assertEquals(SkillView("pdf", "pdf", "Long description"), AgentSkill("pdf", "Long description", "/x", "user").toView())
        assertFalse(skill.toView().toString().contains(".codex"))
    }

    @Test
    fun `AgentCommand to CommandView - aliases dropped, builtIn`() {
        val command = AgentCommand("context", "Show the context", "[full]", aliases = listOf("ctx", "c"))
        assertEquals(CommandView("context", "Show the context", "[full]", builtIn = false), command.toView(builtIn = false))
        assertEquals(CommandView("compact", "Compact", "", builtIn = true), AgentCommand("compact", "Compact").toView(builtIn = true))
    }

    @Test
    fun `SessionAgentTask to HelperView`() {
        val running = task(status = "running").copy(sessionId = "child", progress = "Reading", result = null, model = "codex-small", reasoningEffort = "low")
        fun view(chatId: String?, status: String) = HelperView("t1", chatId, "Read plan", "Read plan A", status, parentChatId = running.parentSessionId,
            engine = Engine.CODEX, createdAt = running.createdAt)
        assertEquals(view("child", "running").copy(progress = "Reading", model = "codex-small", effort = "low", active = true), running.toView())
        val done = task(status = "completed").copy(result = "Done: 3 issues", progress = "")
        assertEquals(view(null, "completed").copy(result = "Done: 3 issues", repeatable = true), done.toView())
        // The last step while it works, the question while it asks, the reason at its end.
        assertEquals("Opened a.txt", running.copy(activity = "Opened a.txt").toView().progress)
        assertEquals("Which one?", running.copy(status = "waiting_for_user", question = "Which one?", activity = "Opened a.txt").toView().progress)
        assertEquals("No access", done.copy(status = "failed", progress = "No access", activity = "Opened a.txt").toView().progress)
        // Not to be repeated while its end is being looked for.
        assertEquals(false, done.copy(status = "unknown", checking = true).toView().repeatable)
        // A limit it waits for; one it only stopped at gives no time.
        val stop = LimitStop("child", LimitTarget(EngineKind.CODEX), stoppedAt = 1, phase = LimitPhase.WAITING, continueAt = 9)
        assertEquals(9L, done.toView(stop = stop).continuesAt)
        assertNull(done.toView(stop = stop.copy(phase = LimitPhase.STOPPED)).continuesAt)
        // The engine and model its own chat has now.
        val chat = ChatSession("child", "Plan A, prices", 0, 0, engine = EngineKind.CLAUDE, model = "claude-opus")
        val moved = running.toView(chat)
        assertEquals(listOf("Plan A, prices", Engine.CLAUDE, "claude-opus", null), listOf(moved.title, moved.engine, moved.model, moved.effort))
    }

    @Test
    fun `LimitStop, LimitPlan and back`() {
        val plan = LimitPlan(continueAtReset = true, switchTo = listOf(LimitTarget(EngineKind.CODEX, "acc-2"), LimitTarget(EngineKind.CLAUDE)))
        val view = LimitPlanView(true, listOf(SwitchTarget(Engine.CODEX, "acc-2"), SwitchTarget(Engine.CLAUDE)))
        assertEquals(view, plan.toView())
        assertEquals(plan, view.toPlan())
        assertNull(LimitPlanView(false, listOf(SwitchTarget(Engine.UNKNOWN))).toPlan())
        assertEquals(LimitStage.STOPPED, LimitStop("c", LimitTarget(EngineKind.CLAUDE), stoppedAt = 1).toView().stage)
    }

    @Test
    fun `PendingPick to PendingPickView`() {
        assertEquals(PendingPickView(Engine.CLAUDE, "claude-opus", "high", waitsForIdle = true), PendingPick(EngineKind.CLAUDE, "claude-opus", "high").toView(waitsForIdle = true))
        assertEquals(PendingPickView(Engine.CODEX, null, null, waitsForIdle = false), PendingPick(EngineKind.CODEX).toView(waitsForIdle = false))
    }

    @Test
    fun `QueuedTurn to QueuedItem, with held`() {
        val ref = FileRef("chat", FileRoot.CHAT, "attachments/a.png", "a.png", 10)
        val turn = QueuedTurn(
            id = "q1", sessionId = "chat", prompt = "context for the agent\n\nfix it", imagePaths = listOf("/data/a.png", "/elsewhere/b.png"),
            model = "codex-large", effort = "high", planMode = true, engine = EngineKind.CODEX, displayPrompt = "fix it",
        )
        val item = turn.toItem(held = true) { path -> ref.takeIf { path == "/data/a.png" } }
        assertEquals(QueuedItem("q1", "chat", "fix it", listOf(ref), Engine.CODEX, "codex-large", "high", planMode = true, held = true), item)
        assertEquals(QueuedItem("q2", "chat", "plain", held = false), QueuedTurn(id = "q2", sessionId = "chat", prompt = "plain").toItem(held = false) { null })
    }

    @Test
    fun `ChatMessage to ChatMessageView`() {
        val ref = FileRef("chat", FileRoot.CHAT, "images/one.png", "one.png", 3)
        val message = ChatMessage("m1", "chat", "user", "look", 1_700_000_000_000, "complete", listOf("/x/one.png", "/outside/two.png"))
        val view = message.toView(steered = true) { path -> ref.takeIf { path == "/x/one.png" } }
        assertEquals("m1", view.id)
        assertEquals(MessageRole.USER, view.role)
        assertEquals("look", view.text)
        assertEquals(1_700_000_000_000, view.createdAt)
        assertEquals(MessageState.COMPLETE, view.state)
        assertEquals(listOf(ref), view.attachments)
        assertTrue(view.steered)
    }

    @Test
    fun `tokens, accounts, question, panel and memory`() {
        assertEquals(TokenUsageView(10, 6, 4, 2, 200_000, 9), TokenUsage(10, 6, 4, 2, 200_000, 9).toView())
        assertEquals(QuestionCard("q", "Which month?", listOf("May", "June")), UserQuestion("q", "Which month?", listOf("May", "June")).toCard())

        val vault = AccountVaultState(listOf(SavedAccount("a", "dana@example.com", 5), SavedAccount("b", "work@example.com", 6)), activeId = "b")
        val credits = mapOf("a" to ResetCredits(1, listOf(ResetCredit("c", expiresAt = 10))))
        assertEquals(
            CodexAccounts(
                listOf(AccountView("a", "dana@example.com", 5), AccountView("b", "work@example.com", 6)), "b", switching = true,
                resetCredits = mapOf("a" to ResetCreditsView(1, listOf(ResetCreditView("c", expiresAt = 10_000)))),
            ),
            vault.toView(switching = true, credits = credits, nowMillis = 0),
        )

        val panel = AgentPanel(
            "p", "Lights",
            listOf(PanelBlock.Text("Pick a scene"), PanelBlock.Status("Now", "Evening"), PanelBlock.Field("name", "Name")),
            listOf(PanelButton("ok", "Apply"), PanelButton("cancel", "Cancel", ButtonStyle.CANCEL)),
        )
        assertEquals(PanelCard("p", "Lights", "Pick a scene\nNow: Evening", listOf(PanelButtonView("ok", "Apply", primary = true), PanelButtonView("cancel", "Cancel", primary = false))), panel.toCard())

        assertEquals(NodeMemoryBackup("b1", 77), CoreMemoryBackup("b1", 77, 10, "preview").toView())
        val snapshot = UserMemorySnapshot("I like tea", UserMemoryConfig(enabled = true, autoLearn = false, nightlyHour = 4))
        val summary = snapshot.toSummary(nightlyOff = false, busy = true, nextRunAt = 99)
        assertTrue(summary.enabled); assertFalse(summary.autoLearn); assertEquals(4, summary.nightlyHour)
        assertTrue(summary.busy); assertEquals(99L, summary.nextRunAt); assertTrue(summary.hasProfile)
        assertNull(snapshot.toSummary(nightlyOff = true, busy = false, nextRunAt = null).nightlyHour)
        assertFalse(UserMemorySnapshot().toSummary(false, false, null).hasProfile)
    }

    @Test
    fun `an approval offers ALLOW and DENY for every engine, never ALLOW_FOR_CHAT`() {
        val codex = EngineEvent.Approval("r1", "item/commandExecution/requestApproval", buildJsonObject {
            put("command", JsonArray(listOf(JsonPrimitive("gradle"), JsonPrimitive("test"))))
            put("cwd", "/projects/site")
            put("reason", "Run the tests")
        })
        val claude = EngineEvent.Approval("r2", "claude/can_use_tool", buildJsonObject {
            put("tool", "Edit"); put("kind", "file"); put("path", "/projects/site/src/a.kt"); put("cwd", "/projects/site")
        })
        val shown = { path: String -> path.removePrefix("/projects/site").removePrefix("/").takeIf { path.startsWith("/projects/site") } }
        for ((approval, kind) in listOf(codex to EngineKind.CODEX, claude to EngineKind.CLAUDE)) {
            assertEquals(setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY), approval.toCard(kind, 5, shown).choices)
        }
        val card = codex.toCard(EngineKind.CODEX, waitingSince = 5, shown = shown)
        assertEquals("r1", card.id)
        assertEquals(ApprovalKind.COMMAND, card.kind)
        assertEquals("gradle test", card.command)
        assertEquals("", card.workingFolder)
        assertEquals("Run the tests", card.reason)
        assertEquals(5L, card.waitingSince)

        val file = claude.toCard(EngineKind.CLAUDE, null, shown)
        assertEquals(ApprovalKind.FILE_CHANGE, file.kind)
        assertEquals(listOf("src/a.kt"), file.files)
        assertFalse(file.summary.contains("/projects/site"))
    }

    @Test
    fun `an approval path outside the chat's folders is left out, also from the summary`() {
        val approval = EngineEvent.Approval("r", "item/commandExecution/requestApproval", buildJsonObject {
            put("command", "type secrets.txt"); put("cwd", "C:\\Users\\dana\\.codex"); put("reason", "Look")
        })
        val card = approval.toCard(EngineKind.CODEX, null) { null }
        assertNull(card.workingFolder)
        assertTrue(card.files.isEmpty())
        assertFalse(card.summary.contains(".codex"))
        assertFalse(card.title.contains(".codex"))
    }

    @Test
    fun `approval kinds by method`() {
        fun kind(method: String, engine: EngineKind = EngineKind.CODEX, build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {}) =
            EngineEvent.Approval("r", method, buildJsonObject(build)).toCard(engine, null) { null }.kind
        assertEquals(ApprovalKind.FILE_CHANGE, kind("item/fileChange/requestApproval"))
        assertEquals(ApprovalKind.TOOL, kind("mcpServer/elicitation/request"))
        assertEquals(ApprovalKind.NETWORK, kind("item/permissions/requestApproval") {
            put("permissions", buildJsonObject { put("network", buildJsonObject { put("enabled", true) }) })
        })
        assertEquals(ApprovalKind.OTHER, kind("item/permissions/requestApproval"))
        assertEquals(ApprovalKind.COMMAND, kind("claude/can_use_tool", EngineKind.CLAUDE) { put("kind", "command"); put("command", "ls") })
        assertEquals(ApprovalKind.TOOL, kind("claude/can_use_tool", EngineKind.CLAUDE) { put("kind", "tool") })
        assertEquals(ApprovalKind.OTHER, kind("something/new"))
    }

    @Test
    fun `an approval choice is an answer, and an unknown one is none`() {
        assertEquals(true, ApprovalChoice.ALLOW.allows())
        assertEquals(false, ApprovalChoice.DENY.allows())
        assertNull(ApprovalChoice.ALLOW_FOR_CHAT.allows())
        assertNull(ApprovalChoice.UNKNOWN.allows())
    }

    private fun task(status: String) = SessionAgentTask(
        id = "t1", requestId = "r1", parentSessionId = "parent", title = "Read plan", task = "Read plan A",
        engine = EngineKind.CODEX, createdAt = 1, status = status,
    )
}
