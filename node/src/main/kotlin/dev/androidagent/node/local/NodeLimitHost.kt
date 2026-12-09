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

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.LimitReached
import dev.androidagent.core.LimitStop
import dev.androidagent.core.LimitRecoveryHost
import dev.androidagent.core.LimitTarget
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RunState
import dev.androidagent.core.UsageLimit
import dev.androidagent.core.UsageLimitRecovery
import dev.androidagent.core.label
import dev.androidagent.node.MessageRole
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * What `UsageLimitRecovery` does through the node (facts §4.14, the phone's `AppLimitRecoveryHost`):
 * - [current]: what the chat runs as. Claude; or Codex with the vault account that was live when
 *   the chat's latest run started ([runStarted]), else the live one. So two chats stopped at the
 *   same moment both name the account they ran out on, even when the first already moved.
 * - [canRun]: the engine is on the platform and ready; a saved Codex account, when it is in the vault.
 * - [readings]: the usage books of `EngineStates` (Codex by account, Claude's last reading).
 * - [switchTo]: an engine change is a model pick (`PickLimitIntents.moveTo`); an account is
 *   `NodeCore.switchCodexAccount`. That switch is refused while a Codex chat runs; then the
 *   recovery is kept ([waiting]) and tried again by [retryWaiting] once no Codex chat runs (a run
 *   ended or the queue moved), once. Any other failure throws, and the recovery notes it.
 * - [continueChat]: one `QueuedTurn` with the continue prompt, `agentContext`, a live guard and
 *   the recovery's own permission as its dispatch guard, so a stop or a restart revokes it. The
 *   run reads the chat's permission level when it starts, like any run.
 * - [note]: a note message. [wakeAt]: one timer in the node's scope, and `platform.wake`; the
 *   node also keeps them on the earliest wait it shows ([follow]).
 *
 * Every suspending call waits for the node's start-up first: the recovery may act as soon as it
 * has read its book, before the other groups (accounts, the queue) have started.
 *
 * State: [timer] and [armedAt] and [waiting] are guarded by [lock], which is never held across a
 * suspension or a call out; [runAccounts] is a concurrent map written by one collector.
 */
internal class NodeLimitHost(
    private val core: NodeCore,
    private val recovery: () -> UsageLimitRecovery,
    /** Move the chat to the engine: at once when it is free and its queue empty, else as its pending pick. */
    private val moveTo: suspend (chatId: String, engine: EngineKind) -> Unit,
) : LimitRecoveryHost {
    private val platform = core.platform
    private val lock = Any()
    private var timer: Job? = null

    /** When the timer fires, epoch milliseconds; null when nothing is armed. For tests and the report. */
    @Volatile
    var armedAt: Long? = null
        private set

    /** A recovery whose account switch waits for the running Codex chats to end; by chat. */
    private class Waiting(val target: LimitTarget, val allowed: () -> Boolean) {
        /** The engine of the continue turn, once the recovery asked for it. */
        @Volatile var engine: EngineKind? = null
    }

    private val waiting = LinkedHashMap<String, Waiting>()

    /** The Codex account that was live when each chat's latest run started. */
    private val runAccounts = ConcurrentHashMap<String, String>()

    override suspend fun current(sessionId: String): LimitTarget? {
        core.awaitStarted()
        val session = platform.sessions.getSession(sessionId) ?: return null
        return when (session.engine) {
            EngineKind.CODEX -> LimitTarget(EngineKind.CODEX, runAccounts[sessionId] ?: liveAccount())
            EngineKind.CLAUDE -> LimitTarget(EngineKind.CLAUDE)
            else -> null
        }
    }

    override suspend fun canRun(sessionId: String, target: LimitTarget): Boolean {
        core.awaitStarted()
        if (target.engine !in platform.engines) return false
        val account = target.accountId
        return if (target.engine == EngineKind.CODEX && account != null) {
            platform.codexAccounts?.let { vault -> runCatching { vault.state().accounts.any { it.id == account } }.getOrDefault(false) } ?: false
        } else {
            ready(target.engine)
        }
    }

    override fun readings(target: LimitTarget): List<UsageLimit> = runCatching {
        val states = core.engineIntents.states
        when (target.engine) {
            EngineKind.CODEX -> states.codexBook.all()[target.accountId ?: states.codexKey()]?.limits
            EngineKind.CLAUDE -> states.claudeBook.read()?.limits
            else -> null
        }
    }.getOrNull().orEmpty()

    override suspend fun switchTo(sessionId: String, target: LimitTarget, allowed: () -> Boolean) {
        core.awaitStarted()
        val session = platform.sessions.getSession(sessionId) ?: throw IllegalStateException(CHAT_GONE)
        if (target.engine !in platform.engines) throw IllegalStateException("${label(target)} is not on this computer.")
        if (session.engine != target.engine) fixedText("Mike could not move the chat to ${label(target)}.") { moveTo(sessionId, target.engine) }
        val account = target.accountId ?: return
        if (target.engine != EngineKind.CODEX || account == liveAccount() || !allowed()) return
        if (core.switchCodexAccount(account)) return
        if (codexChatsRun()) {
            // Not now: kept, and tried again when no Codex chat runs. The continue turn waits with it.
            synchronized(lock) { waiting[sessionId] = Waiting(target, allowed) }
            return
        }
        throw IllegalStateException(SWITCH_FAILED)
    }

    override suspend fun continueChat(sessionId: String, engine: EngineKind, allowed: () -> Boolean) {
        core.awaitStarted()
        val held = synchronized(lock) { waiting[sessionId] }
        if (held != null) {
            held.engine = engine
            return
        }
        fixedText("Mike could not queue the turn.") { queueContinue(sessionId, engine, allowed) }
    }

    override suspend fun note(sessionId: String, text: String) {
        core.awaitStarted()
        if (!core.chatExists(sessionId)) return
        platform.sessions.append(ChatMessage(UUID.randomUUID().toString(), sessionId, MessageRole.NOTE, text, core.clock()))
    }

    override fun wakeAt(atMillis: Long?) {
        synchronized(lock) {
            timer?.cancel()
            armedAt = atMillis
            timer = atMillis?.let { at ->
                core.scope.launch {
                    core.awaitStarted()
                    delay((at - core.clock()).coerceAtLeast(0L))
                    recovery().dispatchDue()
                }
            }
        }
        try {
            platform.wake(WAKE_ID, atMillis)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The in-process timer still runs; a platform that cannot wake its process misses a wait only while Mike is closed.
        }
    }

    /**
     * Keep the timer and `platform.wake` on the earliest wait of [stops]. The recovery calls
     * [wakeAt] when a wait is armed or a stop goes, but not when a wait is cancelled
     * (`cancelWait` leaves the stop), so the node follows the stops as well.
     */
    fun follow(stops: Map<String, LimitStop>) {
        val at = stops.values.filter { it.phase == LimitPhase.WAITING }.mapNotNull { it.continueAt }.minOrNull()
        val same = synchronized(lock) { armedAt == at && (at == null || timer?.isActive == true) }
        if (!same) wakeAt(at)
    }

    override fun label(target: LimitTarget): String = when (target.engine) {
        EngineKind.CODEX -> target.accountId
            ?.let { id -> platform.codexAccounts?.let { vault -> runCatching { vault.state().accounts.firstOrNull { it.id == id }?.label }.getOrNull() } }
            ?.let { "Codex ($it)" } ?: EngineKind.CODEX.label
        else -> target.engine.label
    }

    /** A run of [chatId] started: remember the Codex account it runs on. */
    fun runStarted(chatId: String, engine: EngineKind) {
        if (engine != EngineKind.CODEX) return
        val live = liveAccount()
        if (live != null) runAccounts[chatId] = live else runAccounts.remove(chatId)
    }

    /** Drop the waiting switches of [chats], or every one for null: a stop revoked them. */
    fun dropWaiting(chats: Collection<String>?) {
        synchronized(lock) { if (chats == null) waiting.clear() else waiting.keys.removeAll(chats.toSet()) }
    }

    /** The chat is gone: nothing of it is kept. */
    fun forget(chatId: String) {
        dropWaiting(listOf(chatId))
        runAccounts.remove(chatId)
    }

    /**
     * Once no Codex chat runs, carry out each waiting switch, once: it leaves [waiting] before it
     * is tried. One whose recovery was revoked (a stop), dismissed, or whose chat is gone is
     * dropped. A switch refused again because a Codex chat started meanwhile waits again. A switch
     * that fails otherwise is noted, and the chat is stopped at its limit again, where its plan
     * decides what comes next.
     */
    suspend fun retryWaiting() {
        if (synchronized(lock) { waiting.isEmpty() } || codexChatsRun()) return
        val due = synchronized(lock) { waiting.toMap().also { waiting.clear() } }
        for ((chatId, held) in due) {
            try {
                retry(chatId, held)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // One chat's failure must not keep the others waiting.
            }
        }
    }

    private suspend fun retry(chatId: String, held: Waiting) {
        val stop = recovery().stops.value[chatId]
        if (!held.allowed() || stop?.phase != LimitPhase.CONTINUING || !core.chatExists(chatId)) return
        val account = held.target.accountId ?: return
        val switched = account == liveAccount() || core.switchCodexAccount(account)
        if (!switched && codexChatsRun()) {
            synchronized(lock) { waiting.putIfAbsent(chatId, held) }
            return
        }
        if (switched && held.allowed()) {
            try {
                queueContinue(chatId, held.engine ?: held.target.engine, held.allowed)
                return
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                note(chatId, "Could not continue the chat.")
            }
        } else if (!switched) {
            note(chatId, "Could not move to ${label(held.target)}.")
        } else {
            return
        }
        // Stopped at the limit again: the recovery acts on the chat's plan, as after the limit itself.
        recovery().finished(
            chatId,
            RunState(sessionId = chatId, runId = "limit-switch-${UUID.randomUUID()}", limit = LimitReached(stop.resetsAt?.div(1_000), EngineKind.CODEX)),
        )
    }

    private suspend fun queueContinue(chatId: String, engine: EngineKind, allowed: () -> Boolean) {
        val session = platform.sessions.getSession(chatId) ?: throw IllegalStateException(CHAT_GONE)
        if (!allowed()) return
        // The chat's own model stays when the engine does; another engine starts on its default.
        val same = session.engine == engine
        core.queue.submit(
            QueuedTurn(
                sessionId = chatId,
                prompt = UsageLimitRecovery.CONTINUE_PROMPT,
                model = session.model?.takeIf { same },
                effort = session.reasoningEffort?.takeIf { same },
                engine = engine,
                displayPrompt = UsageLimitRecovery.CONTINUE_SHOWN,
                agentContext = true,
                requiresLiveGuard = true,
                dispatchGuard = allowed,
            ),
        )
    }

    /**
     * [block], whose failures reach the chat as a note (the recovery writes "Could not ...: <message>"):
     * only this host's own sentences and the queue's go through; any other error says [sentence].
     */
    private suspend fun fixedText(sentence: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            // `check` failures of the queue and this host's own: short sentences with no path.
            throw if (e.message in OWN_SENTENCES || e.message in QUEUE_SENTENCES) e else IllegalStateException(sentence)
        } catch (_: Exception) {
            throw IllegalStateException(sentence)
        }
    }

    private fun ready(kind: EngineKind): Boolean =
        core.engineIntents.engines.value.firstOrNull { it.kind == kind.toEngine() }?.ready == true

    private fun liveAccount(): String? = platform.codexAccounts?.let { runCatching { it.state().activeId }.getOrNull() }

    private fun codexChatsRun(): Boolean =
        platform.sessions.sessions.value.any { it.engine == EngineKind.CODEX && core.runs.stateOf(it.id)?.active == true }

    internal companion object {
        /** The id `platform.wake` is called with. */
        const val WAKE_ID = "limit-recovery"
        const val CHAT_GONE = "Chat no longer exists."
        const val SWITCH_FAILED = "Mike could not switch the account."
        private val OWN_SENTENCES = setOf(CHAT_GONE, SWITCH_FAILED)

        /** What `SessionRunQueue.submit` refuses a turn with. */
        private val QUEUE_SENTENCES = setOf(
            "Chat no longer exists.",
            "The queue is full. Cancel a queued task first.",
        )
    }
}
