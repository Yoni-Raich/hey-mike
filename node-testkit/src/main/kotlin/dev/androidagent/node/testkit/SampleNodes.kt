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

import dev.androidagent.node.AccountView
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.Consent
import dev.androidagent.node.EffortOption
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.ModelView
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeSettings
import dev.androidagent.node.NodeState
import dev.androidagent.node.RecentFolder
import dev.androidagent.node.ResetCreditView
import dev.androidagent.node.ResetCreditsView
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.UsageLimitView
import kotlinx.coroutines.CoroutineScope

/**
 * Ready-made nodes for UI work and tests. Every name, folder and account in them is invented.
 * Their clock stands still at [NOW], so they look the same on every run. Every state they
 * show passes [nodeViolations].
 */
object SampleNodes {
    /** The samples' fixed time, epoch milliseconds. */
    const val NOW: Long = 1_765_800_000_000L
    internal const val MINUTE = 60_000L
    internal const val DAY = 24 * 60 * MINUTE
    internal const val NODE_ID = "node-sample"
    internal const val ACCOUNT = "personal"
    internal const val ACCOUNT_ID = "account-personal"
    internal const val WORK_ACCOUNT = "work"
    internal const val WORK_ACCOUNT_ID = "account-work"

    private val info = NodeInfo(
        id = NODE_ID, kind = NodeKind.DESKTOP, appVersion = "0.0.0-sample", contractVersion = CONTRACT_VERSION,
        capabilities = setOf(NodeCapability.PROJECT_FOLDERS),
    )
    internal val catalog = listOf(
        ModelView(id = "codex-standard", displayName = "Codex standard", engine = Engine.CODEX, efforts = efforts("low", "medium", "high", "xhigh")),
        ModelView(id = "claude-standard", displayName = "Claude standard", engine = Engine.CLAUDE),
        ModelView(id = "codex-fast", displayName = "Codex fast", engine = Engine.CODEX, efforts = efforts("low", "medium")),
        ModelView(id = "claude-deep", displayName = "Claude deep", engine = Engine.CLAUDE, efforts = efforts("low", "medium", "high", "xhigh")),
    )

    /** Ready, signed in, no chats. */
    fun empty(): ScriptedNode = ScriptedNode(info, readyState(), clock = { NOW })

    /** Consent not accepted, no engine signed in. */
    fun firstRun(): ScriptedNode = ScriptedNode(
        info,
        NodeState(
            phase = NodePhase.READY,
            engines = listOf(
                EngineState(kind = Engine.CODEX, runtime = RuntimeView(stage = RuntimeStage.MISSING), signIn = SignIn.SignedOut),
                EngineState(kind = Engine.CLAUDE, runtime = RuntimeView(stage = RuntimeStage.MISSING), signIn = SignIn.SignedOut),
            ),
        ),
        clock = { NOW },
    )

    /** The node itself is starting: an engine's runtime is being prepared, and no chat is read yet. */
    fun starting(): ScriptedNode = ScriptedNode(
        info,
        NodeState(
            phase = NodePhase.STARTING,
            engines = listOf(
                EngineState(kind = Engine.CODEX, runtime = RuntimeView(stage = RuntimeStage.PREPARING, message = "Preparing Codex", progress = 0.4f)),
                EngineState(kind = Engine.CLAUDE, runtime = RuntimeView(stage = RuntimeStage.READY, version = "1.0.0")),
            ),
        ),
        clock = { NOW },
    )

    /** The node itself failed to start, and says why. */
    fun failed(): ScriptedNode = ScriptedNode(
        info,
        NodeState(phase = NodePhase.FAILED, problem = "The node could not open its data folder. Check that the disk has free space."),
        clock = { NOW },
    )

    /**
     * Every chat state the design draws: one chat or more in every [ChatStatus], one approval
     * of each kind, folders (one missing), Hebrew and mixed-direction text, helpers, a pending
     * model pick, skills and commands. The node has an update available, an engine whose
     * sign-in failed, usage limits, and two Codex accounts with reset credits.
     * The chat waiting for a reset has no live run (`canStop = false`): its way out is `CancelLimitWait`.
     */
    fun busy(): ScriptedNode = busyNode(scope = null)

    /**
     * [busy], answering by itself in [scope]: a turn sent to an idle chat thinks, shows one
     * step and streams a short reply, and a stop or a compact settles after a moment, the
     * sample chat that starts STOPPING included. For running the UI on sample data.
     */
    fun live(scope: CoroutineScope): ScriptedNode = busyNode(scope).apply {
        autoReply = { _, _ ->
            ScriptedRun.build {
                thinking(800)
                step("Read the project notes", millis = 600)
                reply("Done. I read the notes and the plan still holds: start with the first bed, then water twice a week.", chunks = 6)
            }
        }
    }

    /**
     * [busy] plus the chats of [EdgeChats]: every state the design draws that [busy] does not hold.
     * Their ids are in [SampleIds]. The files their messages and the working chat's folder name are
     * not on disk until [SampleFiles.install] writes them, and the search results come from
     * [SampleSearch.install].
     */
    fun edgeCases(): ScriptedNode = busyNode(scope = null).apply {
        for (chat in EdgeChats.all()) setChat(chat.chatId) { chat }
    }

    /** A ready node where Codex is signed out, and Claude is found but signed out. No chats. */
    fun signedOut(): ScriptedNode = ScriptedNode(
        info,
        readyState().copy(
            engines = listOf(
                readyEngine(Engine.CODEX).copy(signIn = SignIn.SignedOut),
                readyEngine(Engine.CLAUDE).copy(signIn = SignIn.SignedOut),
            ),
        ),
        clock = { NOW },
    )

    /** A ready node whose Codex runtime is in ERROR with the checksum message; Claude is ready. No chats. */
    fun runtimeError(): ScriptedNode = ScriptedNode(
        info,
        readyState().copy(
            engines = listOf(
                readyEngine(Engine.CODEX).copy(
                    runtime = RuntimeView(stage = RuntimeStage.ERROR, message = "The Codex package did not pass its checksum. Download it again."),
                ),
                readyEngine(Engine.CLAUDE),
            ),
        ),
        clock = { NOW },
    )

    private fun efforts(vararg values: String): List<EffortOption> = values.map { EffortOption(it) }

    private fun busyNode(scope: CoroutineScope?): ScriptedNode {
        val ready = readyState()
        val state = ready.copy(
            engines = listOf(
                readyEngine(Engine.CODEX).copy(
                    usage = listOf(
                        UsageLimitView(name = "5-hour", usedPercent = 82.0, resetsAt = NOW + 95 * MINUTE, windowMinutes = 300),
                        UsageLimitView(name = "weekly", usedPercent = 41.5, resetsAt = NOW + 3 * DAY, windowMinutes = 7 * 24 * 60),
                    ),
                    usageReadAt = NOW - MINUTE,
                ),
                readyEngine(Engine.CLAUDE),
                EngineState(
                    kind = Engine.ANTIGRAVITY, runtime = RuntimeView(stage = RuntimeStage.READY, version = "0.9.0"),
                    signIn = SignIn.Failed("The sign-in page did not answer. Try again."),
                ),
            ),
            codexAccounts = ready.codexAccounts.copy(
                accounts = ready.codexAccounts.accounts + AccountView(id = WORK_ACCOUNT_ID, label = WORK_ACCOUNT, addedAt = NOW - 10 * DAY),
                resetCredits = mapOf(
                    ACCOUNT_ID to ResetCreditsView(
                        available = 1,
                        credits = listOf(ResetCreditView(id = "credit-1", title = "Weekly reset", grantedAt = NOW - 2 * DAY, expiresAt = NOW + 5 * DAY)),
                    ),
                    WORK_ACCOUNT_ID to ResetCreditsView(available = 0),
                ),
            ),
            recentFolders = listOf(
                RecentFolder(path = SampleChats.recipes.path, name = SampleChats.recipes.name, lastUsedAt = NOW - MINUTE),
                RecentFolder(path = SampleChats.garden.path, name = SampleChats.garden.name, lastUsedAt = NOW - 2 * MINUTE),
            ),
            update = AppUpdate(phase = UpdatePhase.AVAILABLE, version = "2.5.0", notesUrl = "https://example.invalid/notes/2.5.0"),
        )
        val node = ScriptedNode(info, state, clock = { NOW }, scope = scope, settleMillis = if (scope == null) 0 else 1_500)
        for (chat in SampleChats.busy()) node.setChat(chat.chatId) { chat }
        // A sample chat that starts STOPPING finishes its stop, as a live node's would.
        if (scope != null) node.locked { node.settleWaitingChats() }
        return node
    }

    private fun readyState(): NodeState = NodeState(
        phase = NodePhase.READY,
        engines = listOf(readyEngine(Engine.CODEX), readyEngine(Engine.CLAUDE)),
        codexAccounts = CodexAccounts(accounts = listOf(AccountView(id = ACCOUNT_ID, label = ACCOUNT, addedAt = NOW - 30 * DAY)), activeId = ACCOUNT_ID),
        settings = NodeSettings(nodeName = "Desk"),
        consent = Consent(accepted = true, acceptedAt = NOW - 30 * DAY, textVersion = 1),
    )

    private fun readyEngine(kind: Engine) = EngineState(
        kind = kind,
        runtime = RuntimeView(stage = RuntimeStage.READY, version = "1.0.0"),
        signIn = SignIn.SignedIn(ACCOUNT),
        models = catalog.filter { it.engine == kind },
    )
}
