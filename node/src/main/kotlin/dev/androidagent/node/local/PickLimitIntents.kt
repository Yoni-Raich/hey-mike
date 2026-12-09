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
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitBook
import dev.androidagent.core.LimitStop
import dev.androidagent.core.LimitTarget
import dev.androidagent.core.PendingPick
import dev.androidagent.core.UsageLimitRecovery
import dev.androidagent.core.capabilities
import dev.androidagent.core.label
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.ChatIntent
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LimitOptionView
import dev.androidagent.node.LimitView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.ModelView
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.SaveLimitPlan
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.SwitchTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/**
 * Model picks and usage limits, rows 29, 30 and 32–37 of facts §1 (task 12).
 *
 * **Picks** (ruling 28). A model the engine's catalog does not have, or an effort the model does
 * not offer, is `INVALID`; an engine the platform lacks (Antigravity included) is `UNSUPPORTED`.
 * A pick for the chat's own engine changes its model or effort at once: the next turn takes it,
 * a turn already queued keeps what it was queued with, and a waiting pick is dropped (the latest
 * pick wins). A pick for another engine applies at once when the chat is free and its queue empty
 * (`SessionRunQueue.ifIdle`); else it is saved as `ChatMeta.pendingPick`, a second one replacing
 * it, and applied the same way when a run ends or the queue changes, and at start-up ([settle]).
 * Applying moves the chat (`SessionStore.setEngine`), sets the model and effort, turns plan mode
 * off on an engine that cannot plan, and notes the move in a chat that has messages. A model
 * keeps its effort only when it offers it. No pick touches `NodeSettings.defaultEngine`.
 *
 * **Limits.** [recovery] is `:core`'s `UsageLimitRecovery` over [host] ([NodeLimitHost]), its book
 * `<dataRoot>/limit-recovery.json`, the node's scope and clock. It watches `AgentRuns.outcomes`,
 * and its due waits are dispatched once the node has started. The intents call it; those about a
 * stop need one (`CONFLICT` otherwise); a target must be among the chat's options ([views],
 * built by [LimitOptions]), else `INVALID`. A chat that is stopped by the person forgets its
 * limit stops and those of its family, and its recovery is revoked at once ([chatStopped]); a
 * deleted chat forgets its plan too.
 *
 * What this group adds to the state lives here, and `ChatStates` already reads it: [stops] is
 * each chat's `ChatFacts.limit`; [views] each chat's plan and options (`ChatState.limit`, whose
 * stop `ChatStates` takes from [stops]). Both are set from their sources under their own lock
 * ([syncStops], [refreshViews]), from a collector and again by each intent before it answers.
 *
 * State: [stops] under [stopLock], [views] under [viewLock], each written only from its source
 * read inside that lock. [recovery] is set once in [start]. No lock is held across a suspension.
 */
internal class PickLimitIntents(private val core: NodeCore) {
    private val platform = core.platform

    /** The usage limit each chat is stopped at. */
    val stops = MutableStateFlow<Map<String, LimitStop>>(emptyMap())

    /** Each chat's plan and options, as `ChatState.limit` without its stop. */
    val views = MutableStateFlow<Map<String, LimitView>>(emptyMap())

    val host = NodeLimitHost(core, { recovery }, ::moveTo)

    /** Made at start-up, once the node's other parts exist. */
    @Volatile
    lateinit var recovery: UsageLimitRecovery
        private set

    private val stopLock = Any()
    private val viewLock = Any()

    /** The limit's own sentence for a chat stopped at [stop]; null lets the run's own words say why it failed. */
    fun failureOf(stop: LimitStop): String? = null

    /** Called once at start-up, after the node fixed the runs Mike closed under, before the first projection. */
    suspend fun start() {
        recovery = UsageLimitRecovery(core.scope, LimitBook(File(platform.dataRoot, BOOK_FILE)), host, core.clock)
        core.stopHooks += ::chatStopped
        recovery.watch(core.runs.outcomes)
        val scope = core.scope
        scope.launch { recovery.stops.collect { syncStops(); refreshViews() } }
        scope.launch { recovery.plans.collect { refreshViews() } }
        scope.launch {
            val engines = platform.sessions.sessions.map { list -> list.associate { it.id to it.engine } }.distinctUntilChanged()
            combine(engines, core.engineIntents.engines, core.engineIntents.accounts) { _, _, _ -> }.collect { refreshViews() }
        }
        scope.launch {
            // A deleted chat leaves nothing behind: its plan, stop and wait go.
            var known: Set<String>? = null
            platform.sessions.sessions.collect { list ->
                val ids = list.mapTo(HashSet()) { it.id }
                known?.minus(ids)?.forEach { gone ->
                    host.forget(gone)
                    quietly { recovery.forget(gone) }
                }
                known = ids
            }
        }
        scope.launch {
            // A run ended or started, the queue moved, or a pick was saved: settle what waits.
            val picks = platform.meta.meta.map { all -> all.mapValues { it.value.pendingPick }.filterValues { it != null } }.distinctUntilChanged()
            combine(core.runs.sessionStates, core.queue.turns, picks) { runs, _, _ -> runs }.conflate().collect { runs ->
                for ((chatId, run) in runs) if (run.active) recordRun(chatId, run.runId)
                settle()
            }
        }
        scope.launch {
            core.awaitStarted()
            quietly { recovery.dispatchDue() }
        }
    }

    /** Called once by `LocalMikeNode.close`, before the node's scope ends. */
    suspend fun close() = Unit

    suspend fun perform(intent: Intent, origin: Origin): IntentResult = when (intent) {
        is PickModel -> pickModel(intent)
        is PickEffort -> pickEffort(intent)
        is SaveLimitPlan -> savePlan(intent)
        is ContinueAtReset -> withStop(intent) { recovery.continueAtReset(it) }
        is CancelLimitWait -> withStop(intent) { recovery.cancelWait(it) }
        is ContinueAfterLimit -> withStop(intent) { recovery.continueNow(it) }
        is SwitchAfterLimit -> switchAfter(intent)
        is DismissLimit -> withStop(intent) { recovery.dismiss(it) }
        else -> notThisGroup(intent)
    }

    // ---- Picks ----

    private suspend fun pickModel(intent: PickModel): IntentResult {
        val kind = intent.engine.toKind()?.takeIf { it in platform.engines }
            ?: return refused(intent, RefusalCode.UNSUPPORTED, "This engine is not on this computer.")
        val session = platform.sessions.getSession(intent.chatId) ?: return gone(intent)
        val catalog = catalogOf(kind)
        if (intent.model != null && catalog.none { it.id == intent.model }) {
            return refused(intent, RefusalCode.INVALID, "This engine has no model by that name.")
        }
        val pending = platform.meta.meta.value[intent.chatId]?.pendingPick
        val effort = (pending?.effort ?: session.reasoningEffort)?.takeIf { offers(catalog, intent.model, it) }
        pick(session, PendingPick(kind, intent.model, effort))
        return IntentResult.Accepted(intent.id)
    }

    private suspend fun pickEffort(intent: PickEffort): IntentResult {
        val session = platform.sessions.getSession(intent.chatId) ?: return gone(intent)
        val pending = platform.meta.meta.value[intent.chatId]?.pendingPick
        val kind = pending?.engine ?: session.engine
        val model = if (pending != null) pending.model else session.model
        val effort = intent.effort
        if (effort != null && !offers(catalogOf(kind), model, effort)) {
            return refused(intent, RefusalCode.INVALID, "This model does not offer that effort.")
        }
        pick(session, pending?.copy(effort = effort) ?: PendingPick(session.engine, session.model, effort))
        return IntentResult.Accepted(intent.id)
    }

    /** [pick] for [session]: at once for its own engine, or when free; else it waits as the pending pick. */
    private suspend fun pick(session: ChatSession, pick: PendingPick) {
        val chatId = session.id
        if (pick.engine == session.engine) {
            platform.sessions.setModelChoice(chatId, pick.model, pick.effort)
            core.editMeta(chatId) { if (it.pendingPick == null) it else it.copy(pendingPick = null) }
            return
        }
        val applied = core.queue.ifIdle(chatId) {
            apply(chatId, pick)
            core.editMeta(chatId) { it.copy(pendingPick = null) }
        }
        if (!applied) core.editMeta(chatId) { it.copy(pendingPick = pick) }
    }

    /** Apply each waiting pick whose chat is free and has nothing queued, then the waiting account switches. */
    private suspend fun settle() {
        for ((chatId, meta) in platform.meta.meta.value) {
            if (meta.pendingPick == null || core.runs.stateOf(chatId) != null) continue
            quietly {
                core.queue.ifIdle(chatId) {
                    // Read again under the queue's lock: applied once, and only the pick still saved.
                    val pick = platform.meta.meta.value[chatId]?.pendingPick ?: return@ifIdle
                    apply(chatId, pick)
                    core.editMeta(chatId) { if (it.pendingPick == pick) it.copy(pendingPick = null) else it }
                }
            }
        }
        quietly { host.retryWaiting() }
    }

    /** Move [chatId] to [pick]'s engine, model and effort. Run again, it changes nothing more. */
    private suspend fun apply(chatId: String, pick: PendingPick) {
        val session = platform.sessions.getSession(chatId) ?: return
        if (session.engine != pick.engine) {
            platform.sessions.setEngine(chatId, pick.engine)
            val canPlan = (core.engineIntents.capabilities.value[pick.engine] ?: pick.engine.capabilities).supportsPlanMode
            if (!canPlan) core.editMeta(chatId) { if (it.planMode) it.copy(planMode = false) else it }
            if (session.hasMessages) {
                val model = pick.model?.let { " · $it" }.orEmpty()
                val text = "Switched to ${pick.engine.label}$model. It is told what was said in this chat with your next message."
                platform.sessions.append(ChatMessage(UUID.randomUUID().toString(), chatId, MessageRole.NOTE, text, core.clock()))
            }
        }
        platform.sessions.setModelChoice(chatId, pick.model, pick.effort)
    }

    /** For the recovery: move [chatId] to [engine] on its default model, as a pick would. */
    private suspend fun moveTo(chatId: String, engine: EngineKind) {
        val session = platform.sessions.getSession(chatId) ?: return
        if (session.engine == engine) return
        pick(session, PendingPick(engine))
    }

    private fun catalogOf(kind: EngineKind): List<ModelView> =
        core.engineIntents.engines.value.firstOrNull { it.kind == kind.toEngine() }?.models.orEmpty()

    /** [model] (null: the engine's first, as `Submit` takes for plan mode) offers [effort]. */
    private fun offers(catalog: List<ModelView>, model: String?, effort: String): Boolean {
        val chosen = if (model == null) catalog.firstOrNull() else catalog.firstOrNull { it.id == model }
        return chosen?.efforts?.any { it.value == effort } == true
    }

    // ---- Limits ----

    private suspend fun savePlan(intent: SaveLimitPlan): IntentResult {
        val plan = intent.plan.toPlan() ?: return notOffered(intent)
        if (!offered(intent.chatId, intent.plan.switchTo)) return notOffered(intent)
        recovery.setPlan(intent.chatId, plan)
        shown()
        return IntentResult.Accepted(intent.id)
    }

    private suspend fun switchAfter(intent: SwitchAfterLimit): IntentResult {
        if (recovery.stops.value[intent.chatId] == null) return noStop(intent)
        val target = intent.target.toTarget() ?: return notOffered(intent)
        if (!offered(intent.chatId, listOf(intent.target))) return notOffered(intent)
        recovery.switchNow(intent.chatId, target)
        shown()
        return IntentResult.Accepted(intent.id)
    }

    private suspend fun withStop(intent: ChatIntent, act: suspend (String) -> Unit): IntentResult {
        if (recovery.stops.value[intent.chatId] == null) return noStop(intent)
        act(intent.chatId)
        shown()
        return IntentResult.Accepted(intent.id)
    }

    /** Every target is among [chatId]'s options, read now. */
    private fun offered(chatId: String, targets: List<SwitchTarget>): Boolean {
        val options = optionsOf(chatId)?.map { it.target } ?: return false
        return targets.all { it in options }
    }

    private fun optionsOf(chatId: String): List<LimitOptionView>? {
        val session = platform.sessions.sessions.value.firstOrNull { it.id == chatId } ?: return null
        return LimitOptions.of(session.engine, core.engineIntents.engines.value, core.engineIntents.accounts.value, freeAt())
    }

    /** When each target frees up, read once per target. */
    private fun freeAt(): (LimitTarget) -> Long? {
        val known = HashMap<LimitTarget, Long?>()
        return { target -> if (target in known) known[target] else recovery.freeAt(target).also { known[target] = it } }
    }

    /**
     * The person stopped [chatId] (null: every chat). Called by `AgentRuns.stop` under its monitor,
     * so it must not suspend: the recovery of the chat and its family is revoked now (a turn it
     * queued cannot start, a switch under way does not continue), and its limit stops are
     * forgotten in the node's scope. `RunStops` waits for that before it answers ([forgetStopped]).
     */
    private fun chatStopped(chatId: String?) {
        if (!::recovery.isInitialized) return
        val chats = chatId?.let(::familyOf)
        if (chats == null) recovery.stop() else chats.forEach(recovery::stop)
        host.dropWaiting(chats)
        core.scope.launch { quietly { forget(chats) } }
    }

    /** As [chatStopped], waited for: the stops are gone from the state when this returns. */
    suspend fun forgetStopped(chatId: String?) {
        if (!::recovery.isInitialized) return
        val chats = chatId?.let(::familyOf)
        if (chats == null) recovery.stop() else chats.forEach(recovery::stop)
        host.dropWaiting(chats)
        forget(chats)
        shown()
    }

    private suspend fun forget(chats: Collection<String>?) {
        for (id in chats ?: recovery.stops.value.keys) recovery.dismiss(id)
    }

    /** [chatId], its helpers as the runs link them, and every chat below it in the store. */
    private fun familyOf(chatId: String): Set<String> {
        val family = LinkedHashSet(core.runs.family(chatId))
        val children = platform.sessions.sessions.value.groupBy({ it.parentSessionId }, { it.id })
        val next = ArrayDeque(family)
        while (next.isNotEmpty()) children[next.removeFirst()].orEmpty().forEach { if (family.add(it)) next += it }
        return family
    }

    private fun recordRun(chatId: String, runId: String?) {
        if (runId == null || !seenRuns.add(runId)) return
        val engine = platform.sessions.sessions.value.firstOrNull { it.id == chatId }?.engine ?: return
        host.runStarted(chatId, engine)
    }

    /** Run ids [recordRun] has seen; only the collector touches it. */
    private val seenRuns = object : LinkedHashSet<String>() {
        override fun add(element: String): Boolean = super.add(element).also { if (size > MAX_SEEN_RUNS) remove(first()) }
    }

    // ---- The state ----

    /** [stops] from the recovery, read inside the lock, so a later write never puts back an older map. */
    private fun syncStops() {
        val now = synchronized(stopLock) { recovery.stops.value.also { stops.value = it } }
        host.follow(now)
    }

    /** [views] from their sources, read inside the lock. */
    private fun refreshViews() {
        if (!::recovery.isInitialized) return
        synchronized(viewLock) {
            val plans = recovery.plans.value
            val engines = core.engineIntents.engines.value
            val accounts = core.engineIntents.accounts.value
            val freeAt = freeAt()
            views.value = platform.sessions.sessions.value.associate { session ->
                session.id to LimitView(plan = plans[session.id]?.toView(), options = LimitOptions.of(session.engine, engines, accounts, freeAt))
            }
        }
    }

    /** What an intent changed is in [stops] and [views] before it answers. */
    private fun shown() {
        syncStops()
        refreshViews()
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // One chat's failure must not end the node's watch over the others.
        }
    }

    private fun refused(intent: Intent, code: RefusalCode, message: String) = IntentResult.Refused(intent.id, code, message)
    private fun gone(intent: Intent) = refused(intent, RefusalCode.NOT_FOUND, "This chat does not exist.")
    private fun noStop(intent: Intent) = refused(intent, RefusalCode.CONFLICT, "This chat is not stopped at a usage limit.")
    private fun notOffered(intent: Intent) = refused(intent, RefusalCode.INVALID, "That is not one of this chat's options.")

    internal companion object {
        const val BOOK_FILE = "limit-recovery.json"
        private const val MAX_SEEN_RUNS = 1_000
    }
}
