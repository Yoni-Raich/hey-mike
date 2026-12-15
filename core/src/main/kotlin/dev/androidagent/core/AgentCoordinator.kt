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

package dev.androidagent.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class AgentCoordinator(
    private val scope: CoroutineScope,
    private val engine: AgentEngine,
    private val sessions: SessionStore,
    private val tools: DeviceToolGateway,
    screenOverlay: ControlOverlay,
    /** Standing "always allow" answers to send approvals. */
    private val sendGrants: SendGrantStore = InMemorySendGrantStore(),
    /**
     * Bring the app's own window to the front.
     *
     * An approval card only exists inside the app, and during device control
     * the app is by definition not the foreground window — the agent is
     * driving another app. Without this the user sees a floating card that
     * says "waiting" and has nothing to tap, while the tool call sits unanswered
     * until it expires. Best-effort and optional: a host that has no window
     * leaves it a no-op.
     *
     * Declared before [adbStatus] on purpose: [adbStatus] stays the trailing
     * parameter, so the `AgentCoordinator(...) { adb.status.value }` form every
     * existing caller uses keeps binding to the parameter it always did.
     */
    private val bringToForeground: () -> Unit = {},
    /**
     * The monotonic clock every duration in [RunMetrics] is measured against.
     *
     * Injected for the same reason the runner's is: a summary that says where a
     * run's time went is only worth what it can be tested against, and a test
     * driving a virtual clock cannot verify a real one. Declared before
     * [adbStatus] so that stays the trailing parameter.
     */
    private val nowNanos: () -> Long = System::nanoTime,
    /** The phone shared with other chats' runs; on its own by default. */
    private val share: PhoneShare = PhoneShare(),
    /**
     * What a message should hold to show an address `show_media` was given, as
     * `copy_file` reads addresses: a path to a file in the chat's folder, or a
     * [RemoteMediaRef] for one that stays on a computer. Null on a host with
     * nowhere to read from; the tool then says so.
     */
    private val chatMedia: (suspend (address: String, workspace: File) -> String)? = null,
    private val chatTitles: ChatTitleManager = ChatTitleManager(sessions, engine),
    private val sessionAgents: (() -> SessionAgents)? = null,
    /**
     * Whether the user gave this chat full access: every approval it would
     * have asked for is answered Allow without a card. The host decides, and
     * must keep the answer where the agent cannot write it. Also given to the
     * engine in [ChatContext] when a turn opens the thread; an engine that
     * takes its sandbox from the chat reads it there.
     */
    private val fullAccess: (String) -> Boolean = { false },
    /** Runs panels that outlive their turn; without it, show_ui refuses them. */
    private val panelHost: PanelHost? = null,
    /** The wall clock, epoch millis, a run's [RunState.startedAt] is read from. */
    private val now: () -> Long = System::currentTimeMillis,
    /**
     * Keep a run in STOPPING with stopConfirmed = false when its interrupt was
     * not confirmed, instead of ending it; see [checkStop] and [forceStop].
     * Declared before [adbStatus] so that stays the trailing parameter.
     */
    private val keepUnconfirmedStop: Boolean = false,
    /**
     * Called with the chat and the id of the user message a steer appended,
     * after it is in the store and, for [trySteer], after it has answered;
     * never when nothing was appended. It may run while the queue still holds
     * its lock for a moment longer, so it must not wait on the queue. A
     * failure of it does not undo the steer; it is written to the trace.
     * Declared before [adbStatus] so that stays the trailing parameter.
     */
    private val onSteered: suspend (sessionId: String, messageId: String) -> Unit = { _, _ -> },
    /**
     * Like [chatMedia], with the folder a fetched file goes to apart from the one an address is
     * read in: `show_media` reads addresses in the run's folder ([source]) and passes the chat's
     * private folder ([SessionStore.privateFolder]) as [target], so nothing fetched lands in a
     * project folder. When set it is used instead of [chatMedia]; null keeps [chatMedia].
     * Declared before [adbStatus] so that stays the trailing parameter.
     */
    private val chatMediaInto: (suspend (sessionId: String, address: String, source: File, target: File) -> String)? = null,
    private val adbStatus: () -> AdbStatus = { AdbStatus() },
) : TurnRunner {
    // The card on the screen belongs to whichever run holds the phone. A chat
    // that is only thinking leaves it alone, so it never finishes or relabels
    // another chat's control card.
    private val overlay: ControlOverlay = object : ControlOverlay {
        private fun mine(): Boolean = share.lease.holder.let { it == null || it === this@AgentCoordinator }
        override suspend fun show(status: String) { if (mine()) screenOverlay.show(status) }
        override fun update(status: String) { if (mine()) screenOverlay.update(status) }
        override fun hide() { if (mine()) screenOverlay.hide() }
        override suspend fun showState(state: OverlayState) { if (mine()) screenOverlay.showState(state) }
        override fun updateState(state: OverlayState) { if (mine()) screenOverlay.updateState(state) }
        override fun finish(state: OverlayState) { if (mine()) screenOverlay.finish(state) }
        override fun say(text: String) { if (mine()) screenOverlay.say(text) }
        override fun avoidTouch(x: Int, y: Int) { if (mine()) screenOverlay.avoidTouch(x, y) }
        override suspend fun setCaptureHidden(hidden: Boolean) { if (mine()) screenOverlay.setCaptureHidden(hidden) }
    }
    private val mutableState = MutableStateFlow(RunState())
    val state: StateFlow<RunState> = mutableState.asStateFlow()
    private val mutableOutcomes = MutableStateFlow<Map<String, RunState>>(emptyMap())
    /** Retained after a coordinator is reused, and only after history is flushed. */
    val outcomes: StateFlow<Map<String, RunState>> = mutableOutcomes.asStateFlow()
    private val availableState = MutableStateFlow(true)
    val available = availableState.asStateFlow()
    private val epoch = AtomicLong()
    private val lifecycleLock = Any()
    private val toolLock = Mutex()
    private val assistantFlushLock = Mutex()
    private var runJob: Job? = null
    /** The engine of the chat the current run belongs to, for the words the run shows. */
    @Volatile private var runEngine: EngineKind = EngineKind.CODEX
    private val toolJobs = mutableSetOf<Job>()
    private val controlJobs = mutableSetOf<Job>()
    private var completion: CompletableDeferred<Unit>? = null
    private var thread: String? = null
    private var turn: String? = null
    private var assistantItemId: String? = null
    private var lastMessageWasFinal = false
    private var runStartedNanos = 0L
    private var firstResponseMs: Long? = null
    private var toolCalls = 0
    private var toolMs = 0L

    /**
     * Time a person was being waited on, kept apart from [toolMs].
     *
     * A send approval happens inside the tool call that asks for it, so without
     * this the summary would report 20 seconds of "the phone" for 20 seconds of
     * someone deciding whether to send a message. Atomic because the wait is
     * counted where it happens and read where the run ends.
     */
    private val approvalNanos = java.util.concurrent.atomic.AtomicLong(0)
    private val metricsState = MutableStateFlow<Map<String, RunMetrics>>(emptyMap())
    val metrics = metricsState.asStateFlow()
    private var assistantId: String? = null
    private var tracedAssistantId: String? = null
    private var tracedAssistantText: String? = null
    private val traceFailureReported = AtomicBoolean(false)
    private val assistantText = StringBuilder()
    private var assistantOutcome = "complete"
    private var awaitingTurn = false
    private var voiceMode = false
    private val startupEvents = ArrayDeque<EngineEvent>()
    private val remoteItems = mutableSetOf<String>()
    private var textRevision = 0L
    private var textFlushJob: Job? = null
    /** The agent's words already mirrored onto the overlay, so the same line is not resent. */
    private var overlaySpeech: String? = null
    private var pendingLocalApproval: PendingLocalApproval? = null
    /** One accepted engine answer, claimed before asynchronous transport work starts. */
    private var answeringApproval: ApprovalRequest? = null
    /** The `ask_user` call waiting for the user. Changed only under [lifecycleLock]. */
    private var pendingQuestion: PendingQuestion? = null
    private var pendingPanel: PendingPanel? = null
    /** Tool calls the engine waits on, by request id. Each is answered at most once. */
    private val inFlightCalls = java.util.concurrent.ConcurrentHashMap<String, InFlightCall>()
    /** Where this run's tool calls work; the gateway is armed with it when the phone is taken. */
    private var runWorkspace: File? = null
    /** This run holds [PhoneShare.lease] and armed the gateway. Changed only under [lifecycleLock]. */
    private var deviceHeld = false
    /**
     * This run has read or acted on the screen, so it keeps the phone to its
     * end. Re-arming the gateway clears the handles a read returned, and a tap
     * needs the screen it was planned on.
     */
    private var screenSticky = false
    /** The stop under way or left unconfirmed; only with [keepUnconfirmedStop]. Changed only under [lifecycleLock]. */
    private var pendingStop: PendingStop? = null

    init { if (!share.routed) scope.launch { engine.events.collect { deliver(it) } } }

    /** One engine event for this coordinator; [AgentRuns] calls it for the thread this run owns. */
    internal suspend fun deliver(event: EngineEvent) {
        try { handleEvent(event) } catch (cancelled: CancellationException) {
            // A local stop can invalidate an event while its storage write suspends.
            // Keep collecting for the next run unless the app scope itself ended.
            currentCoroutineContext().ensureActive()
        }
    }

    /** Whether events of [threadId] belong to this coordinator's run. */
    internal fun ownsThread(threadId: String): Boolean = synchronized(lifecycleLock) { thread == threadId }

    /** A new turn must not be mistaken for a retained result from an older one. */
    internal fun clearOutcome(sessionId: String) = synchronized(lifecycleLock) {
        mutableOutcomes.value = mutableOutcomes.value - sessionId
    }

    override val freed: Flow<*> get() = available
    override fun canStart(): Boolean = availableState.value && !state.value.active
    override fun phaseOf(sessionId: String): RunPhase? = state.value.takeIf { it.active && it.sessionId == sessionId }?.phase
    override fun steer(sessionId: String, prompt: String) { if (phaseOf(sessionId) != null) steer(prompt) }
    /** [trySteer] for [sessionId]'s run only: false when this coordinator runs another chat or none. */
    override suspend fun trySteer(sessionId: String, prompt: String): Boolean = trySteerRun(prompt, sessionId)

    override fun send(
        sessionId: String,
        prompt: String,
        images: List<File>,
        model: String?,
        reasoningEffort: String?,
        skill: AgentSkill?,
        planMode: Boolean,
        engineKind: EngineKind?,
    ) { sendRequest(sessionId, prompt, images, model, reasoningEffort, skill, planMode, engineKind, null) }

    override fun send(turn: QueuedTurn) { sendTurn(turn, steerIfRunning = true) }

    override fun start(turn: QueuedTurn): Boolean = sendTurn(turn, steerIfRunning = false)

    private fun sendTurn(turn: QueuedTurn, steerIfRunning: Boolean) = sendRequest(turn.sessionId, turn.prompt,
        turn.imagePaths.map(::File), turn.model, turn.effort, turn.skill, turn.planMode, turn.engine, turn.displayPrompt,
        turn.agentContext, steerIfRunning)

    /**
     * Start a run, or, with [steerIfRunning], steer this chat's run. True when
     * the turn was taken; false when it was not, so a queued turn can stay queued
     * rather than become steering input for a run it was never meant for.
     */
    private fun sendRequest(
        sessionId: String, prompt: String, images: List<File>, model: String?, reasoningEffort: String?,
        skill: AgentSkill?, planMode: Boolean, engineKind: EngineKind?, displayPrompt: String?, agentContext: Boolean = false,
        steerIfRunning: Boolean = true,
    ): Boolean {
        if (prompt.isBlank() && images.isEmpty()) return true
        synchronized(lifecycleLock) {
            if (state.value.active) {
                if (!steerIfRunning) return false
                if (state.value.sessionId == sessionId && state.value.phase != RunPhase.STOPPING) steer(prompt)
                return true
            }
            if (!availableState.value) return false
            availableState.value = false
            mutableOutcomes.value = mutableOutcomes.value - sessionId
            val token = epoch.incrementAndGet()
            val runCompletion = CompletableDeferred<Unit>()
            // The chat's engine names every message this run shows; run() reads
            // it again from the store before anything is checked.
            runEngine = engineKind ?: sessions.sessions.value.firstOrNull { it.id == sessionId }?.engine ?: EngineKind.CODEX
            mutableState.value = RunState(RunPhase.STARTING, sessionId, "Starting ${runEngine.label}", runId = UUID.randomUUID().toString(), startedAt = now())
            completion = runCompletion
            thread = null
            turn = null
            assistantId = null
            assistantItemId = null
            lastMessageWasFinal = false
            runStartedNanos = nowNanos()
            firstResponseMs = null
            toolCalls = 0
            toolMs = 0L
            approvalNanos.set(0)
            assistantText.clear()
            assistantOutcome = "complete"
            awaitingTurn = false
            startupEvents.clear()
            remoteItems.clear()
            textRevision = 0L
            overlaySpeech = null
            runWorkspace = null
            screenSticky = false
            runJob = scope.launch { run(token, runCompletion, sessionId, prompt, images, model, reasoningEffort, skill, planMode, engineKind, displayPrompt, agentContext) }
            return true
        }
    }

    /**
     * Attach the device-tool gateway to turns delegated by a realtime voice
     * session. Realtime owns the conversation transport; this coordinator owns
     * only local tool safety and the delegated turn identity.
     */
    fun beginVoice(sessionId: String, threadId: String, workspace: File) {
        require(threadId.isNotBlank()) { "Voice thread ID is required." }
        synchronized(lifecycleLock) {
            check(availableState.value && !state.value.active) { "Another agent run is already active." }
            availableState.value = false
            epoch.incrementAndGet()
            mutableOutcomes.value = mutableOutcomes.value - sessionId
            // The phone is taken at the first tool call, as for a typed turn.
            runWorkspace = workspace
            screenSticky = false
            voiceMode = true
            thread = threadId
            turn = null
            assistantId = null
            assistantText.clear()
            assistantOutcome = "complete"
            awaitingTurn = false
            startupEvents.clear()
            overlaySpeech = null
            completion = null
            runJob = null
            mutableState.value = RunState(RunPhase.THINKING, sessionId, "Voice ready", runId = UUID.randomUUID().toString(), startedAt = now())
        }
    }

    /**
     * Give a turn the engine started by itself ([EngineEvent.TurnStarted.wake])
     * a run of its own in the chat whose thread it is, as if it had been sent:
     * its reply and tool calls are shown, and Stop ends it. Without this, such
     * a turn worked on unseen and its tools were refused.
     *
     * @param running whether a chat already has a run elsewhere.
     */
    internal suspend fun adoptTurn(threadId: String, turnId: String, wake: String, running: (String) -> Boolean): Adoption {
        val session = sessions.sessions.value.firstOrNull { it.engineThreadId == threadId } ?: return Adoption.NO_CHAT
        if (running(session.id)) return Adoption.CHAT_RUNNING
        val (token, runCompletion) = synchronized(lifecycleLock) {
            if (!availableState.value || state.value.active) return Adoption.BUSY
            availableState.value = false
            mutableOutcomes.value = mutableOutcomes.value - session.id
            val token = epoch.incrementAndGet()
            val runCompletion = CompletableDeferred<Unit>()
            runEngine = session.engine
            completion = runCompletion
            thread = threadId
            turn = turnId
            assistantId = null
            assistantItemId = null
            lastMessageWasFinal = false
            runStartedNanos = nowNanos()
            firstResponseMs = null
            toolCalls = 0
            toolMs = 0L
            approvalNanos.set(0)
            assistantText.clear()
            assistantOutcome = "complete"
            awaitingTurn = false
            startupEvents.clear()
            remoteItems.clear()
            textRevision = 0L
            overlaySpeech = null
            runWorkspace = sessions.workspace(session.id)
            screenSticky = false
            mutableState.value = RunState(RunPhase.THINKING, session.id, "Working", runId = UUID.randomUUID().toString(), startedAt = now())
            token to runCompletion
        }
        // Before the turn's first words, so the chat shows why it woke.
        runCatching {
            sessions.append(message(session.id, "note", wake))
            trace(session.id, "engine_wake", buildJsonObject { put("text", wake); put("threadId", threadId); put("turnId", turnId) })
        }
        synchronized(lifecycleLock) {
            runJob = scope.launch {
                try {
                    overlay.updateState(OverlayState(OverlayPhase.THINKING))
                    runCompletion.await()
                } finally {
                    finalizeRun(token, session.id)
                }
            }
        }
        return Adoption.ADOPTED
    }

    /**
     * Take the phone for a standing rule's own actions, run [block], release it.
     *
     * A rule that drives the screen needs the same exclusive ownership a turn
     * has — one phone screen cannot be shared, and an automation firing
     * underneath a person's run would fight them for it. It claims that
     * ownership the way [beginVoice] does, and waits at most [waitMs] for it:
     * `null` means the device stayed busy, and a rule whose moment has passed
     * is better reported than run half an hour later behind someone else's
     * work.
     *
     * The wait exists because the common case is not a collision at all — it is
     * the agent firing a rule from inside a turn, which by definition already
     * owns the device. Refusing there would make "run my evening rule now"
     * always answer "the phone is busy", with the busy run being the one that
     * asked. A short wait covers that and the ordinary case of a trigger
     * landing mid-task; anything longer is the staleness `validUntil` is for.
     *
     * No model is involved. This arms the gateways and shows the control card;
     * what runs inside is a workflow or an intent the rule named, decided
     * before anything was claimed.
     *
     * Stop still works throughout: [stop] sees an active state, revokes the
     * tools — which is what aborts a workflow between steps — and owns the
     * teardown from there, so the epoch is re-checked here before releasing
     * anything a stop has already released.
     */
    suspend fun <T> runAutomation(
        label: String,
        workspace: File,
        waitMs: Long = DEFAULT_AUTOMATION_WAIT_MS,
        block: suspend () -> T,
    ): T? {
        if (waitMs > 0 && !availableState.value) {
            // Losing the race after the wait is fine: the claim below is what
            // decides, and it refuses rather than double-claiming.
            withTimeoutOrNull(waitMs) { availableState.first { it } }
        }
        val token = synchronized(lifecycleLock) {
            if (!availableState.value || state.value.active) return null
            availableState.value = false
            mutableState.value = RunState(RunPhase.STARTING, null, label, startedAt = now())
            epoch.incrementAndGet()
        }
        // Another chat may be driving the phone; the rule waits for it as long
        // as it would have waited for a busy coordinator.
        val leased = withTimeoutOrNull(waitMs.coerceAtLeast(1)) { share.lease.acquire(this@AgentCoordinator) } != null
        val armed = synchronized(lifecycleLock) {
            val ours = epoch.get() == token
            if (leased && ours) {
                deviceHeld = true
                tools.beginRun(token.toString(), workspace)
                mutableState.value = RunState(RunPhase.CONTROLLING, null, label, controlling = true, startedAt = state.value.startedAt)
            } else if (ours) {
                mutableState.value = RunState(status = "Ready")
                availableState.value = true
            }
            leased && ours
        }
        if (!armed) {
            if (leased) share.lease.release(this)
            return null
        }
        // A rule drives the screen: a browser page shown for a chat steps aside.
        runCatching { overlay.showState(OverlayState(OverlayPhase.CONTROLLING, label)) }
        return try {
            tools.screenInUse(token.toString(), workspace)
            block()
        } finally {
            val stillOurs = synchronized(lifecycleLock) {
                val ours = epoch.get() == token
                if (ours) {
                    tools.revoke()
                    deviceHeld = false
                    mutableState.value = RunState(status = "Ready")
                }
                ours
            }
            if (stillOurs) {
                runCatching { overlay.finish(OverlayState(OverlayPhase.DONE, label)) }
                share.lease.release(this)
                availableState.value = true
            }
        }
    }

    /** Revoke local voice-delegated work without closing the shared app-server. */
    fun endVoice() {
        val context = synchronized(lifecycleLock) {
            if (!voiceMode) return
            val stoppingEpoch = epoch.incrementAndGet()
            cancelLocalApprovalLocked()
            voiceMode = false
            val controls = controlJobs.toList().also { jobs ->
                jobs.forEach { it.cancel() }
                controlJobs.clear()
            }
            val toolsInFlight = toolJobs.toList().also { jobs ->
                jobs.forEach { it.cancel() }
                toolJobs.clear()
            }
            val result = VoiceStopContext(
                stoppingEpoch = stoppingEpoch,
                sessionId = state.value.sessionId,
                threadId = thread,
                turnId = turn,
                controls = controls,
                toolsInFlight = toolsInFlight,
                device = deviceHeld.also { deviceHeld = false },
            )
            turn = null
            mutableState.value = state.value.copy(
                phase = RunPhase.STOPPING,
                status = "Ending voice",
                controlling = false,
                approval = null,
                question = null,
            )
            result
        }
        tools.revokeIndependentTools()
        if (context.device) tools.revoke()
        runCatching { overlay.updateState(OverlayState(OverlayPhase.STOPPING, "Voice")) }
        scope.launch {
            withContext(NonCancellable) {
                context.controls.forEach { job -> runCatching { withTimeout(2_000) { job.join() } } }
                val deviceStop = async { if (context.device) runCatching { withTimeout(2_000) { tools.cancel() } } }
                val engineStop = async {
                    runCatching {
                        withTimeout(2_000) {
                            if (context.threadId != null && context.turnId != null) {
                                engine.interrupt(context.threadId, context.turnId)
                            }
                        }
                    }
                }
                deviceStop.await()
                context.toolsInFlight.forEach { job -> runCatching { withTimeout(2_000) { job.join() } } }
                engineStop.await()
                synchronized(lifecycleLock) {
                    if (epoch.get() == context.stoppingEpoch) {
                        thread = null
                        assistantId = null
                        assistantText.clear()
                        completion = null
                        mutableState.value = RunState(sessionId = context.sessionId, status = "Voice ended", runId = state.value.runId)
                        context.sessionId?.let { id -> mutableOutcomes.value = mutableOutcomes.value + (id to mutableState.value) }
                    }
                }
                runCatching { overlay.finish(OverlayState(OverlayPhase.DONE, "Voice ended")) }
                if (context.device) share.lease.release(this@AgentCoordinator)
                availableState.value = true
            }
        }
    }

    private suspend fun run(
        token: Long,
        runCompletion: CompletableDeferred<Unit>,
        sessionId: String,
        prompt: String,
        images: List<File>,
        model: String?,
        reasoningEffort: String?,
        skill: AgentSkill?,
        planMode: Boolean,
        engineKind: EngineKind?,
        displayPrompt: String?,
        agentContext: Boolean,
    ) {
        try {
            traceFailureReported.set(false)
            // Read-only chat does not take over the user's screen. The first
            // device action checks and shows the overlay before dispatch.
            overlay.updateState(OverlayState(OverlayPhase.STARTING))
            // The turn names its engine, and the chat moves to it first.
            val before = sessions.getSession(sessionId) ?: error("Chat no longer exists")
            if (engineKind != null && before.engine != engineKind) sessions.setEngine(sessionId, engineKind)
            val sent = message(sessionId, if (agentContext) "note" else "user", displayPrompt ?: prompt, attachments = images.map { it.absolutePath })
            sessions.append(sent)
            // The chat's level for this turn, read once: given to the engine when the
            // thread opens and written here, so it can be found afterwards. A level
            // that cannot be read is ASK, never FULL.
            val full = runCatching { fullAccess(sessionId) }.getOrDefault(false)
            trace(sessionId, if (agentContext) "child_update" else "user", buildJsonObject {
                put("text", prompt)
                displayPrompt?.let { put("displayText", it) }
                put("attachments", buildJsonArray { images.forEach { add(it.absolutePath) } })
                put("fullAccess", full)
            })
            if (!agentContext) chatTitles.seed(sessionId, displayPrompt ?: prompt)
            val session = sessions.getSession(sessionId) ?: error("Chat no longer exists")
            val work = sessions.workspace(sessionId)
            // The phone is taken at the first tool call, so a chat that only
            // thinks never waits for one that is driving it.
            // Sign-in is per engine: a Claude chat needs Claude, not Codex.
            val kind = session.engine
            synchronized(lifecycleLock) { if (isCurrentLocked(token)) { runWorkspace = work; runEngine = kind } }
            engine.connect(kind, work)
            check(engine.account(kind, work).signedIn) { "Sign in to ${kind.label} in Settings first." }
            ensureCurrent(token)
            // The engine learns the chat and its level each time a turn opens the thread.
            val openedThread = engine.openSession(ChatContext(sessionId, kind, full), work, session.engineThreadId, model, tools.definitions)
            synchronized(lifecycleLock) {
                ensureCurrentLocked(token)
                thread = openedThread
            }
            sessions.setThread(sessionId, openedThread)
            ensureCurrent(token)
            // What this engine's thread has not seen: everything since it was
            // last used in this chat, or the whole chat for a thread that is
            // new although the chat is not (first time on this engine, or a
            // thread the engine lost).
            val lostThread = session.engineThreadId != null && session.engineThreadId != openedThread
            val missedSince = if (lostThread) 0L else session.catchUpFrom
            val handoff = missedSince?.let { since ->
                val missed = sessions.messages(sessionId).first().filter { it.createdAt > since && it.id != sent.id }
                // Into the engine's own history where it can take it, as a
                // model switch within one engine; text before the prompt where not.
                if (!engine.seedHistory(openedThread, ChatHandoff.turns(missed))) ChatHandoff.build(missed)
                else {
                    // Given once: a turn that then fails to start must not add it again.
                    if (session.catchUpFrom != null) sessions.markCaughtUp(sessionId)
                    null
                }
            }
            ensureCurrent(token)
            synchronized(lifecycleLock) {
                ensureCurrentLocked(token)
                mutableState.value = state.value.copy(phase = RunPhase.THINKING, status = "Working")
            }
            overlay.updateState(OverlayState(OverlayPhase.THINKING))
            beginTurn(token)
            val startedTurn = engine.startTurn(
                openedThread, handoff.orEmpty() + prompt, images, reasoningEffort, skill,
                DeviceCapabilities.of(tools, adbStatus()),
                planModel = if (planMode) model else null,
            )
            if (!activateTurn(token, startedTurn)) {
                // Some transports finish a sent request after cancellation.
                // The returned ID still belongs to the original turn, so stop
                // it without activating its tools or affecting another chat.
                withContext(NonCancellable) {
                    runCatching { withTimeout(2_000) { engine.interrupt(openedThread, startedTurn) } }
                }
                return
            }
            if (session.catchUpFrom != null) sessions.markCaughtUp(sessionId)
            ensureCurrent(token)
            if (session.engineThreadId != openedThread) chatTitles.nameNewThread(sessionId, openedThread)
            ensureCurrent(token)
            runCompletion.await()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (isCurrent(token)) {
                sessions.append(message(sessionId, "system", error.message ?: "Run failed"))
                synchronized(lifecycleLock) {
                    if (isCurrentLocked(token)) {
                        assistantOutcome = "error"
                        mutableState.value = state.value.copy(
                            phase = RunPhase.ERROR, status = error.message ?: "Run failed", controlling = false,
                            outcomeUnknown = awaitingTurn || turn != null, startedAt = null,
                            limit = UsageLimitText.recognize(error.message)?.copy(engine = runEngine),
                        )
                    }
                }
            }
        } finally {
            finalizeRun(token, sessionId)
        }
    }

    /**
     * Answer the waiting approval with the user's own words, spoken or typed.
     *
     * Returns true when [reply] was a plain yes or no and an approval was
     * waiting, so the caller does not also send it to the agent. Anything else
     * returns false and is left for the agent: "yes, but at 7pm" is an
     * instruction. Callers must pass only text the user produced.
     *
     * @param record add the reply to the chat. A voice transcript is recorded
     *   by the voice path already, so it passes false.
     */
    fun answerApprovalByReply(reply: String, record: Boolean = true): Boolean {
        val allow = ApprovalReply.parse(reply) ?: return false
        val (approval, sessionId) = synchronized(lifecycleLock) {
            val approval = state.value.pendingApproval
            approval to state.value.sessionId
        }
        if (approval == null) return false
        if (!answerApproval(approval.requestId, allow, ApprovalScope.ONCE)) return false
        if (record && sessionId != null) {
            scope.launch {
                runCatching {
                    sessions.append(message(sessionId, "user", reply.trim()))
                    trace(sessionId, "user", buildJsonObject { put("text", reply.trim()); put("source", "approval_reply") })
                }
            }
        }
        return true
    }

    /**
     * Answer the question `ask_user` is waiting on.
     *
     * @param reply an option, an option's number, or the user's own words;
     *   null when the user chose not to answer.
     * @return false when [questionId] is not the question waiting, or the
     *   reply is blank. Callers must pass only what the user chose or typed.
     */
    fun answerQuestion(questionId: String, reply: String?): Boolean {
        synchronized(lifecycleLock) {
            val pending = pendingQuestion ?: return false
            if (pending.question.id != questionId || state.value.pendingQuestion?.id != questionId) return false
            val answer = if (reply == null) null else pending.question.resolve(reply) ?: return false
            return pending.reply.complete(QuestionReply(answer))
        }
    }

    /** Take [reply] as the answer to the waiting question, if one waits; or as words that set an open panel aside. */
    fun answerQuestionByReply(reply: String): Boolean {
        val id = synchronized(lifecycleLock) { pendingQuestion?.question?.id }
            ?: return dismissPanelByReply(reply)
        return answerQuestion(id, reply)
    }

    /**
     * What the user did with the `show_ui` panel waiting in this chat.
     *
     * @param button the pressed button's id, or null when the user closed it.
     * @return false when [panelId] is not the panel waiting, or the values do
     *   not fit it (a required field empty, an unknown option).
     */
    fun answerPanel(panelId: String, button: String?, values: Map<String, String>): Boolean {
        synchronized(lifecycleLock) {
            val pending = pendingPanel ?: return false
            if (pending.panel.id != panelId || state.value.pendingPanel?.id != panelId) return false
            val reply = pending.panel.accept(button, values) ?: return false
            return pending.reply.complete(reply)
        }
    }

    /**
     * The user tapped an action tile on the waiting panel: run its tool call
     * now, as Mike would, and keep the panel open.
     *
     * The call does not take [toolLock]: the `show_ui` call that waits for
     * this panel holds it, and no other call of this run can start meanwhile.
     * One action runs at a time; a tap while one runs is refused.
     *
     * @param turnOn a switch's new position; ignored for a button.
     * @return false when the panel or action is not the one waiting, the run
     *   is stopping, or another action still runs.
     */
    fun runPanelAction(panelId: String, actionId: String, turnOn: Boolean): Boolean =
        startPanelCall(panelId) { panel ->
            val action = panel.actions.firstOrNull { it.id == actionId } ?: return@startPanelCall null
            val on = !action.switch || turnOn
            PanelRun(action.id, action.label, action.callFor(on) ?: return@startPanelCall null, on = if (action.switch) on else null, value = null)
        }

    /**
     * The user let go of a live slider on the waiting panel: run its call with
     * [value], snapped to the slider's steps, like an action tile.
     *
     * @return false for the same reasons as [runPanelAction], or when [value]
     *   is not a number.
     */
    fun runPanelSlider(panelId: String, sliderId: String, value: Double): Boolean {
        if (!value.isFinite()) return false
        return startPanelCall(panelId) { panel ->
            val slider = panel.liveSliders.firstOrNull { it.id == sliderId } ?: return@startPanelCall null
            val snapped = slider.snap(value)
            PanelRun(slider.id, slider.label, slider.callAt(snapped) ?: return@startPanelCall null, on = null, value = slider.format(snapped))
        }
    }

    /** One call a panel makes for the user: a tile's tap or a slider's release. */
    private class PanelRun(val id: String, val label: String, val call: PanelCall, val on: Boolean?, val value: String?)

    private fun startPanelCall(panelId: String, resolve: (AgentPanel) -> PanelRun?): Boolean {
        val pending: PendingPanel
        val run: PanelRun
        synchronized(lifecycleLock) {
            pending = pendingPanel ?: return false
            if (pending.panel.id != panelId || pending.reply.isCompleted || state.value.pendingPanel?.id != panelId) return false
            if (!isCurrentTurnLocked(pending.token, pending.threadId, pending.turnId)) return false
            run = resolve(pending.panel) ?: return false
            if (!pending.actionLock.tryLock()) return false
            pending.touched.incrementAndGet()
            setPanelAction(pending, run.id) { it.copy(running = true, message = "") }
        }
        scope.launch {
            try {
                runPanelCall(pending, run)
            } finally {
                pending.touched.incrementAndGet()
                pending.actionLock.unlock()
            }
        }
        return true
    }

    /** Call under [lifecycleLock]. Changes only the live panel's tile. */
    private fun setPanelAction(pending: PendingPanel, actionId: String, change: (PanelActionState) -> PanelActionState) {
        if (pendingPanel !== pending || state.value.panel?.id != pending.panel.id) return
        val now = state.value.panelActions
        mutableState.value = state.value.copy(panelActions = now + (actionId to change(now[actionId] ?: PanelActionState())))
    }

    private suspend fun runPanelCall(pending: PendingPanel, run: PanelRun) {
        val call = run.call
        val requestId = "panel-${UUID.randomUUID()}"
        val threadId = pending.threadId
        val turnId = pending.turnId
        val sessionId = pending.sessionId
        val epochToken = pending.token
        var held = false
        val started = nowNanos()
        withContext(NonCancellable) { trace(sessionId, "tool_call", buildJsonObject {
            put("threadId", threadId); put("turnId", turnId); put("requestId", requestId)
            put("name", call.tool); put("arguments", call.arguments)
            put("source", "panel_action"); put("panelId", pending.panel.id); put("actionId", run.id)
        }) }
        val result = try {
            ensureCurrentTurn(epochToken, threadId, turnId)
            if (tools.requiresDeviceLease(call.tool)) {
                if (!claimDevice(epochToken, threadId, turnId)) throw CancellationException("Run stopped")
                held = true
            } else synchronized(lifecycleLock) {
                val work = runWorkspace
                if (!isCurrentTurnLocked(epochToken, threadId, turnId) || work == null) throw CancellationException("Run stopped")
                tools.beginIndependentTool(call.tool, epochToken.toString(), work)
            }
            toolCalls++
            tools.invoke(call.tool, call.arguments)
        } catch (cancelled: CancellationException) {
            ToolResult("Run stopped. The action did not run.", success = false)
        } catch (error: Exception) {
            ToolResult(error.message ?: "${call.tool} failed", success = false)
        } finally {
            if (held) handBackUnlessOnScreen()
        }
        val ok = result.success && !refused(result.text)
        withContext(NonCancellable) {
            trace(sessionId, "tool_result", buildJsonObject {
                put("threadId", threadId); put("turnId", turnId); put("requestId", requestId)
                put("name", call.tool); put("success", ok); put("text", result.text)
                put("elapsedMs", (nowNanos() - started).coerceAtLeast(0) / 1_000_000)
                put("source", "panel_action")
            })
            sessions.append(message(sessionId, "tool", "${call.tool}: ${result.text.take(4_000)}"))
        }
        val shown = if (ok) "" else panelMessage(result.text)
        synchronized(lifecycleLock) {
            pending.log += PanelActionLog(run.id, run.label, call.tool, run.on, ok, result.text, run.value)
            setPanelAction(pending, run.id) {
                it.copy(
                    running = false, ok = ok, message = shown, runs = it.runs + 1,
                    on = if (run.on != null && ok) run.on else it.on,
                    value = if (run.value != null && ok) run.value else it.value,
                )
            }
        }
    }

    /** A gateway can answer with success but an `{"ok":false}` body. */
    private fun refused(text: String): Boolean = runCatching {
        (Json.parseToJsonElement(text).jsonObject["ok"] as? JsonPrimitive)?.contentOrNull == "false"
    }.getOrDefault(false)

    /** The short reason a tile shows when its call failed. */
    private fun panelMessage(text: String): String = runCatching {
        Json.parseToJsonElement(text).jsonObject["message"]?.jsonPrimitive?.contentOrNull
    }.getOrNull()?.takeIf(String::isNotBlank)?.take(160) ?: text.take(160)

    private fun dismissPanelByReply(reply: String): Boolean {
        val text = reply.trim().takeIf(String::isNotEmpty) ?: return false
        synchronized(lifecycleLock) {
            val pending = pendingPanel ?: return false
            if (state.value.pendingPanel?.id != pending.panel.id) return false
            return pending.reply.complete(PanelReply(null, pending.panel.accept(null, emptyMap())?.values.orEmpty(), typed = text))
        }
    }

    fun steer(prompt: String) = steer(prompt, userReply = true)

    /**
     * Steer the current run and say whether the engine took it. True only when
     * the run was current and could take a steer, `engine.steer` returned, and
     * the steered user message was appended to the chat ([onSteered] is called
     * with its id after the answer). False, with nothing written to the chat, when
     * there is no run, it is starting, stopping or ended, the turn changed, or
     * the engine threw.
     *
     * Unlike [steer], typed text is never taken as the answer to a waiting
     * approval or question: the caller decides that before steering.
     *
     * Answers within [TRY_STEER_BOUND_MS] of waiting for the engine, false when
     * that passes. The engine may still take the text after that; nothing is
     * then written to the chat, so a caller that tries again may deliver it
     * twice, never lose it. Once the engine has taken it, the answer waits for
     * the message to be written to the store, and for nothing else; that write
     * is the one wait that can outlast the bound.
     */
    suspend fun trySteer(prompt: String): Boolean = trySteerRun(prompt, onlyFor = null)

    /** [trySteer]; with [onlyFor], false unless the run is that chat's, checked in the same lock that reads the turn. */
    private suspend fun trySteerRun(prompt: String, onlyFor: String?): Boolean {
        if (prompt.isBlank()) return false
        val request = synchronized(lifecycleLock) {
            val current = state.value
            val currentThread = thread
            val currentTurn = turn
            if (!current.active || current.phase == RunPhase.STARTING || current.phase == RunPhase.STOPPING ||
                currentThread.isNullOrBlank() || currentTurn.isNullOrBlank()) return false
            if (onlyFor != null && current.sessionId != onlyFor) return false
            SteerRequest(epoch.get(), current.sessionId ?: return false, currentThread, currentTurn, prompt)
        }
        val sessionId = request.sessionId!!
        // Whoever sets it first decides: the steer, to write its message, or the
        // caller, to answer false. A steer that loses writes nothing.
        val decided = AtomicBoolean(false)
        val answer = CompletableDeferred<Boolean>()
        val job = launchControl {
            try {
                if (!isCurrentTurn(request.token, request.threadId, request.turnId)) return@launchControl
                engine.steer(request.threadId, request.turnId, request.prompt)
                val write = synchronized(lifecycleLock) {
                    isCurrentTurnLocked(request.token, request.threadId, request.turnId) && decided.compareAndSet(false, true)
                }
                if (!write) return@launchControl
                // Taken: the message is written even if a stop comes now.
                withContext(NonCancellable) {
                    val steered = message(sessionId, "user", request.prompt)
                    val written = runCatching { sessions.append(steered) }.isSuccess
                    // Answered first: the report and the trace below can
                    // neither change nor delay it.
                    answer.complete(written)
                    if (written) {
                        reportSteered(sessionId, steered.id)
                        trace(sessionId, "user", buildJsonObject { put("text", request.prompt); put("source", "steer") })
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The engine refused it: nothing is written, not even a system line.
            }
        }
        job.invokeOnCompletion { answer.complete(false) }
        val inTime = try {
            withTimeoutOrNull(TRY_STEER_BOUND_MS) { answer.await() }
        } catch (cancelled: CancellationException) {
            // The caller gave up: unless the steer already won, it now never writes.
            decided.compareAndSet(false, true)
            throw cancelled
        }
        if (inTime != null) return inTime
        // The bound passed. Unless the steer won just now, it never writes.
        if (decided.compareAndSet(false, true)) return false
        // It won: the engine took the text and its message is being written.
        return answer.await()
    }

    /**
     * Tell [onSteered] about a steered message already in the store. A handler
     * that fails does not undo the steer: the failure is written to the trace.
     */
    private suspend fun reportSteered(sessionId: String, messageId: String) {
        val failure = try {
            onSteered(sessionId, messageId)
            null
        } catch (failed: Throwable) {
            failed
        } ?: return
        trace(sessionId, "steer_report_failed", buildJsonObject {
            put("messageId", messageId)
            put("error", failure.message ?: failure::class.java.simpleName)
        })
    }

    internal fun steerAgentMessage(prompt: String) = steer(prompt, userReply = false)

    private fun steer(prompt: String, userReply: Boolean) {
        if (prompt.isBlank()) return
        // Typing "yes" while an approval waits answers it. Steering it to the
        // agent instead would leave the tool call blocked on a card the user
        // may not be looking at.
        if (userReply && answerApprovalByReply(prompt)) return
        // The same for a question: what the user types while one waits is its answer.
        if (userReply && answerQuestionByReply(prompt)) return
        val request = synchronized(lifecycleLock) {
            val current = state.value
            val currentThread = thread
            val currentTurn = turn
            if (!current.active || current.phase == RunPhase.STOPPING || currentThread.isNullOrBlank() || currentTurn.isNullOrBlank()) {
                null
            } else {
                SteerRequest(epoch.get(), current.sessionId, currentThread, currentTurn, prompt)
            }
        } ?: return
        launchControl {
            try {
                if (!isCurrentTurn(request.token, request.threadId, request.turnId)) return@launchControl
                engine.steer(request.threadId, request.turnId, request.prompt)
                if (isCurrentTurn(request.token, request.threadId, request.turnId)) {
                    request.sessionId?.let {
                        val steered = message(it, "user", request.prompt)
                        sessions.append(steered)
                        // The message is in the store: report it even if a stop comes now.
                        withContext(NonCancellable) { reportSteered(it, steered.id) }
                        trace(it, "user", buildJsonObject { put("text", request.prompt); put("source", "steer") })
                    }
                }
            } catch (error: Exception) {
                if (error !is CancellationException && isCurrent(request.token)) {
                    request.sessionId?.let { sessions.append(message(it, "system", error.message ?: "Could not send instruction")) }
                }
            }
        }
    }

    internal fun acceptsAgentMessage(): Boolean = synchronized(lifecycleLock) {
        state.value.active && state.value.phase !in setOf(RunPhase.STARTING, RunPhase.STOPPING) && thread != null && turn != null
    }

    /** Background child data never goes through the user's approval/question reply parser. */
    internal suspend fun receiveAgentContext(prompt: String, allowed: () -> Boolean): Boolean {
        val request = synchronized(lifecycleLock) {
            val current = state.value
            if (!allowed() || voiceMode || !current.active || current.phase in setOf(RunPhase.STARTING, RunPhase.STOPPING) ||
                current.waitingForUser || thread == null || turn == null) null
            else SteerRequest(epoch.get(), current.sessionId, thread!!, turn!!, prompt)
        } ?: return false
        val delivered = CompletableDeferred<Boolean>()
        val job = launchControl {
            try {
                if (!allowed() || !isCurrentTurn(request.token, request.threadId, request.turnId)) {
                    delivered.complete(false)
                    return@launchControl
                }
                engine.steer(request.threadId, request.turnId, request.prompt)
                request.sessionId?.let { id ->
                    trace(id, "child_update", buildJsonObject { put("text", prompt); put("source", "live_child") })
                }
                delivered.complete(true)
            } catch (cancelled: CancellationException) {
                delivered.complete(true) // Stop consumes the pending dispatch; it must not resume later.
                throw cancelled
            } catch (error: Exception) { delivered.completeExceptionally(error) }
        }
        job.invokeOnCompletion { if (!delivered.isCompleted) delivered.complete(true) }
        return delivered.await()
    }

    fun stop() {
        if (synchronized(lifecycleLock) { voiceMode }) {
            endVoice()
            return
        }
        if (keepUnconfirmedStop && stopUnconfirmed()) {
            // A second Stop on a stop the engine did not confirm asks it again.
            scope.launch { checkStop() }
            return
        }
        val context = synchronized(lifecycleLock) {
            val snapshot = state.value
            if (!snapshot.active || snapshot.phase == RunPhase.STOPPING || completion?.isCompleted == true) return
            val stoppingEpoch = epoch.incrementAndGet()
            cancelLocalApprovalLocked()
            val controls = controlJobs.toList().also { jobs ->
                jobs.forEach { it.cancel() }
                controlJobs.clear()
            }
            val toolsInFlight = toolJobs.toList().also { jobs ->
                jobs.forEach { it.cancel() }
                toolJobs.clear()
            }
            val flush = textFlushJob.also { it?.cancel() }
            textFlushJob = null
            val result = StopContext(
                stoppingEpoch = stoppingEpoch,
                snapshot = snapshot,
                threadId = thread,
                turnId = turn,
                dispatchPending = awaitingTurn,
                assistantId = assistantId,
                text = assistantText.toString(),
                controls = controls,
                toolsInFlight = toolsInFlight,
                flush = flush,
                runJob = runJob,
                device = deviceHeld.also { deviceHeld = false },
            )
            awaitingTurn = false
            startupEvents.clear()
            if (keepUnconfirmedStop) pendingStop = PendingStop(snapshot.sessionId, snapshot.runId, thread, turn)
            mutableState.value = snapshot.copy(phase = RunPhase.STOPPING, status = "Stopping", controlling = false, approval = null, question = null)
            result
        }
        tools.revokeIndependentTools()
        if (context.device) tools.revoke()
        runCatching { overlay.updateState(OverlayState(OverlayPhase.STOPPING)) }
        context.runJob?.cancel()
        scope.launch {
            withContext(NonCancellable) {
                context.controls.forEach { job -> runCatching { withTimeout(2_000) { job.join() } } }
                val deviceStop = async { if (context.device) runCatching { withTimeout(2_000) { tools.cancel() } } }
                // Closing the engine ends every chat on it. With another chat
                // running, a turn that cannot be interrupted is left to finish
                // instead: no run owns its thread, so its tool calls are refused.
                val engineStop = async {
                    // Only an interrupt the engine answered confirms; closing it is forceStop's.
                    if (keepUnconfirmedStop) {
                        // The turn id read now: a TurnStarted may have named it since Stop.
                        val (threadId, turnId) = synchronized(lifecycleLock) {
                            val pending = pendingStop
                            pending?.interruptedTurn = pending?.turnId
                            (pending?.threadId ?: context.threadId) to (pending?.turnId ?: context.turnId)
                        }
                        return@async interruptAnswered(threadId, turnId, context.dispatchPending)
                    }
                    val interrupted = runCatching {
                        withTimeout(2_000) {
                            when {
                                context.threadId != null && context.turnId != null -> {
                                    engine.interrupt(context.threadId, context.turnId)
                                    true
                                }
                                !context.dispatchPending -> true // No turn/start was sent.
                                !share.othersActive() -> { engine.close(); true }
                                else -> false
                            }
                        }
                    }.getOrDefault(false)
                    interrupted || (!share.othersActive() && runCatching { withTimeout(2_000) { engine.close() } }.isSuccess)
                }
                deviceStop.await()
                context.toolsInFlight.forEach { job -> runCatching { withTimeout(2_000) { job.join() } } }
                val stopConfirmed = engineStop.await()
                context.flush?.let { job -> runCatching { withTimeout(1_000) { job.join() } } }
                context.assistantId?.let { id ->
                    runCatching {
                        assistantFlushLock.withLock {
                            sessions.updateMessage(id, context.text.ifBlank { "Stopped." }, "interrupted")
                        }
                    }
                }
                runCatching { overlay.setCaptureHidden(false) }
                var recheck = false
                val keptUnconfirmed = synchronized(lifecycleLock) {
                    // With the switch: the turn's own end seen meanwhile ends it
                    // too; without either, the run stays STOPPING, its slot taken.
                    val own = pendingStop.takeIf { keepUnconfirmedStop }
                    val pending = own.takeIf { epoch.get() == context.stoppingEpoch }
                    if (pending != null && !stopConfirmed && !pending.turnEnded) {
                        pending.unconfirmed = true
                        // A turn id learned after this stop's interrupt was sent: ask once more.
                        if (pending.turnId != null && pending.turnId != pending.interruptedTurn) {
                            pending.autoChecked = true
                            recheck = true
                        }
                        mutableState.value = RunState(
                            phase = RunPhase.STOPPING,
                            sessionId = context.snapshot.sessionId,
                            status = STOP_NOT_CONFIRMED,
                            stopConfirmed = false,
                            runId = context.snapshot.runId,
                            // Still the same run: it keeps its start until it ends.
                            startedAt = context.snapshot.startedAt,
                        )
                        return@synchronized true
                    }
                    if (own != null) pendingStop = null
                    // An uncertain failure ended the turn: what it did is not known.
                    val endedUnknown = !stopConfirmed && pending?.turnEnded == true && pending.endUncertain
                    val confirmed = stopConfirmed || (pending?.turnEnded == true && !endedUnknown)
                    if (epoch.get() == context.stoppingEpoch) {
                        thread = null
                        turn = null
                        assistantId = null
                        assistantText.clear()
                        assistantOutcome = "complete"
                        completion = null
                        mutableState.value = RunState(
                            sessionId = context.snapshot.sessionId,
                            status = if (confirmed) "Stopped" else if (endedUnknown) STOP_FORCED else "Stopped locally; computer interruption could not be confirmed",
                            stopConfirmed = confirmed,
                            runId = context.snapshot.runId,
                            stopped = true,
                        )
                        context.snapshot.sessionId?.let { id -> mutableOutcomes.value = mutableOutcomes.value + (id to mutableState.value) }
                    }
                    false
                }
                if (keptUnconfirmed) {
                    // Its tools stay revoked and its calls are refused, so the phone
                    // goes to whoever needs it; the slot stays taken until the end.
                    if (context.device) share.lease.release(this@AgentCoordinator)
                    if (recheck) scope.launch { checkStop() }
                    return@withContext
                }
                runCatching { overlay.finish(OverlayState(OverlayPhase.DONE, "Stopped")) }
                if (context.device) share.lease.release(this@AgentCoordinator)
                availableState.value = true
            }
        }
    }

    /**
     * For a stop that is not confirmed: ask the engine again. True when the run
     * has now ended. Sends the interrupt again when the thread and turn are
     * known and waits the same grace as [stop]; otherwise only reports. False,
     * and nothing is sent, when there is no unconfirmed stop. A [forceStop]
     * under way wins: an answer that comes during it ends nothing, and this
     * says false until the force has ended the run.
     */
    suspend fun checkStop(): Boolean {
        val (pending, threadId, turnId) = synchronized(lifecycleLock) {
            val pending = pendingStop?.takeIf { it.unconfirmed && !it.forcing } ?: return false
            Triple(pending, pending.threadId, pending.turnId)
        }
        if (threadId != null && turnId != null && interruptAnswered(threadId, turnId, dispatchPending = true)) {
            endUnconfirmed(pending, confirmed = true)
        }
        return synchronized(lifecycleLock) { pendingStop !== pending }
    }

    /**
     * For a stop that is not confirmed: end the engine's process and end the
     * run with an unknown outcome. Always carried out once begun, even when the
     * engine does not answer or blocks, and also after this coordinator's scope
     * was cancelled; does nothing when there is no unconfirmed stop or its turn
     * has already ended. The engine is given [FORCE_WAIT_MS] to end the
     * process; after that its call is cancelled, so a late `close()` cannot
     * close a connection a new turn has opened meanwhile.
     */
    suspend fun forceStop() {
        val pending = synchronized(lifecycleLock) {
            pendingStop?.takeIf { it.unconfirmed && !it.forcing && !it.turnEnded }?.also { it.forcing = true }
        } ?: return
        // Once forcing, nothing else ends the run: the end must come whatever
        // happens on the way to it.
        withContext(NonCancellable) {
            try {
                // Its own job, so an engine that blocks a thread cannot hold the end
                // back, in a scope of its own on the same dispatcher: the
                // coordinator's scope may be cancelled, and then would never run it.
                val end = CoroutineScope(scope.coroutineContext.minusKey(Job) + Job()).launch {
                    runCatching { pending.threadId?.let { engine.endProcess(it) } ?: engine.close() }
                }
                try {
                    withTimeoutOrNull(FORCE_WAIT_MS) { end.join() }
                } finally {
                    end.cancel()
                }
            } finally {
                endUnconfirmed(pending, confirmed = false)
            }
        }
    }

    /** A stop of this run was sent and not confirmed, and the run has not ended. */
    internal fun stopUnconfirmed(): Boolean = synchronized(lifecycleLock) { pendingStop?.unconfirmed == true }

    /**
     * Interrupt and say whether the engine answered within the grace. With no
     * turn, true only when none was sent. Any failure is false; only the
     * caller's own cancellation is passed on.
     */
    private suspend fun interruptAnswered(threadId: String?, turnId: String?, dispatchPending: Boolean): Boolean = try {
        withTimeout(2_000) {
            if (threadId != null && turnId != null) { engine.interrupt(threadId, turnId); true } else !dispatchPending
        }
    } catch (failed: Throwable) {
        currentCoroutineContext().ensureActive()
        false
    }

    /**
     * What [event] tells a stop of this run: the id of a turn that started
     * after it, or that turn's end. A `Failure` of that turn, of its thread, or
     * of no thread at all (the engine's connection died) is an end too; an
     * uncertain one, and any one that names no thread and no turn, ends it as
     * [forceStop] does, without ending the process. An unconfirmed stop ends here,
     * in the same lock block that saw the end.
     */
    private fun noteStopEvent(event: EngineEvent) {
        var ended = false
        var recheck = false
        synchronized(lifecycleLock) {
            val pending = pendingStop ?: return
            val eventThread = threadIdOf(event)
            val eventTurn = turnIdOf(event)
            val engineWide = event is EngineEvent.Failure && eventThread.isNullOrBlank() && eventTurn.isNullOrBlank()
            if (!engineWide && (pending.threadId == null || eventThread != pending.threadId)) return
            when (event) {
                is EngineEvent.TurnStarted -> if (pending.turnId == null) {
                    pending.turnId = event.turnId
                    // Learned after the stop gave up: ask the engine once, unasked.
                    if (pending.unconfirmed && !pending.autoChecked) {
                        pending.autoChecked = true
                        recheck = true
                    }
                }
                is EngineEvent.TurnFinished, is EngineEvent.Failure ->
                    if (!pending.turnEnded && (engineWide || pending.turnId == null || eventTurn.isNullOrBlank() || eventTurn == pending.turnId)) {
                        pending.turnEnded = true
                        // A failure that names no thread ("Sign-in failed") does not
                        // say the turn stopped: never claimed as a confirmed stop.
                        pending.endUncertain = engineWide || (event is EngineEvent.Failure && event.uncertain)
                    }
                else -> Unit
            }
            // While a force is under way only the force ends the run: the end is noted, nothing more.
            if (pending.turnEnded && pending.unconfirmed && !pending.forcing) {
                ended = endUnconfirmedLocked(pending, confirmed = !pending.endUncertain)
            }
        }
        if (ended) afterUnconfirmedEnd()
        if (recheck) scope.launch { checkStop() }
    }

    /** End an unconfirmed stop, once: as confirmed, or with an unknown outcome. */
    private fun endUnconfirmed(pending: PendingStop, confirmed: Boolean) {
        if (synchronized(lifecycleLock) { endUnconfirmedLocked(pending, confirmed) }) afterUnconfirmedEnd()
    }

    /** Under [lifecycleLock]. A forced stop is never ended as confirmed. True when it ended here. */
    private fun endUnconfirmedLocked(pending: PendingStop, confirmed: Boolean): Boolean {
        if (pendingStop !== pending || !pending.unconfirmed || (confirmed && pending.forcing)) return false
        pendingStop = null
        thread = null
        turn = null
        assistantId = null
        assistantText.clear()
        assistantOutcome = "complete"
        completion = null
        mutableState.value = RunState(
            sessionId = pending.sessionId,
            status = if (confirmed) "Stopped" else STOP_FORCED,
            stopConfirmed = confirmed,
            runId = pending.runId,
            stopped = true,
        )
        pending.sessionId?.let { id -> mutableOutcomes.value = mutableOutcomes.value + (id to mutableState.value) }
        return true
    }

    private fun afterUnconfirmedEnd() {
        runCatching { overlay.finish(OverlayState(OverlayPhase.DONE, "Stopped")) }
        availableState.value = true
    }

    /**
     * @param scope for an allowed send, whether to remember the answer. Only a
     *   user action can pass anything but [ApprovalScope.ONCE]; a spoken "yes"
     *   never grants a standing permission.
     */
    fun approve(requestId: String, allow: Boolean, scope: ApprovalScope = ApprovalScope.ONCE) {
        answerApproval(requestId, allow, scope)
    }

    private fun answerApproval(requestId: String, allow: Boolean, scope: ApprovalScope): Boolean {
        val handledLocally = synchronized(lifecycleLock) {
            val pending = pendingLocalApproval
            if (
                pending != null && pending.id == requestId &&
                state.value.pendingApproval?.requestId == requestId && !pending.decision.isCompleted &&
                isCurrentTurnLocked(pending.token, pending.threadId, pending.turnId)
            ) {
                val send = pending.send
                if (allow && send != null) {
                    val grant = when (scope) {
                        ApprovalScope.ONCE -> null
                        // No recipient on screen means nothing to pin the grant
                        // to; never widen it to the whole app on the user's behalf.
                        ApprovalScope.CONTACT -> send.recipient?.let { SendGrant(send.packageName, send.appLabel, it) }
                        ApprovalScope.APP -> SendGrant(send.packageName, send.appLabel, null)
                    }
                    grant?.let { runCatching { sendGrants.add(it) } }
                }
                pending.decision.complete(allow)
                true
            } else {
                false
            }
        }
        if (handledLocally) return true
        val request = synchronized(lifecycleLock) {
            val approval = state.value.pendingApproval
            if (
                approval == null || approval.requestId != requestId || pendingLocalApproval != null ||
                state.value.phase == RunPhase.STOPPING || !approvalMatchesLocked(approval)
            ) {
                null
            } else {
                ApprovalRequest(epoch.get(), approval).takeUnless { it == answeringApproval }
                    ?.also { answeringApproval = it }
            }
        } ?: return false
        launchControl {
            try {
                if (!isCurrentApproval(request)) return@launchControl
                engine.answerApproval(request.approval.requestId, allow)
                synchronized(lifecycleLock) {
                    if (isCurrentApprovalLocked(request)) mutableState.value = state.value.copy(approval = null)
                }
            } catch (error: Exception) {
                if (error !is CancellationException && isCurrent(request.token)) {
                    state.value.sessionId?.let { sessions.append(message(it, "system", error.message ?: "Approval failed")) }
                }
            } finally {
                synchronized(lifecycleLock) {
                    if (answeringApproval == request) answeringApproval = null
                }
            }
        }
        return true
    }

    /**
     * Wait for one app-owned approval and dispatch exactly the request that was
     * shown. The model cannot mint, persist, or replay this permission.
     */
    suspend fun authorizeLocalIntent(
        request: LocalIntentRequest,
        dispatch: () -> ToolResult,
    ): ToolResult {
        if (autoApproved("open_intent", request.action)) return dispatch()
        val pending = openLocalApproval(
            prefix = "local-intent",
            method = "open_intent",
            details = buildJsonObject {
                put("reason", request.reason)
                put("action", request.action)
                request.uri?.let { put("uri", it) }
                request.packageName?.let { put("package", it) }
            },
            send = null,
        )
        return when (awaitLocalApproval(pending)) {
            LocalOutcome.STOPPED -> toolRefusal("intent_not_approved", "Run stopped before the intent was approved.")
            LocalOutcome.TIMED_OUT -> toolRefusal(
                "approval_timeout",
                "Nobody answered the approval within ${LOCAL_APPROVAL_TIMEOUT_MS / 1_000} seconds. " +
                    "It was shown in the Hey Mike app above the message box. Ask the user again: " +
                    "they can tap Allow or just say \"yes\". Call open_intent again once they agree.",
            )
            LocalOutcome.DENIED -> toolRefusal(
                "intent_denied",
                "The user denied this intent. Do not retry it; ask what they want instead.",
            )
            LocalOutcome.ALLOWED -> dispatch()
        }
    }

    /**
     * Gate the tap that sends a message from another app.
     *
     * A standing grant the user gave ("always for this contact" or "always in
     * this app") dispatches at once. Otherwise the user sees who gets what and
     * answers; [dispatch] runs only after an Allow, and is responsible for
     * getting back to the app it sends from, because asking raised this one.
     */
    suspend fun authorizeSend(
        request: SendRequest,
        dispatch: suspend () -> ToolResult,
    ): ToolResult {
        if (runCatching { sendGrants.covers(request) }.getOrDefault(false)) return dispatch()
        if (autoApproved("send_message", request.appLabel)) return dispatch()
        val pending = openLocalApproval(
            prefix = "send",
            method = "send_message",
            details = buildJsonObject {
                put("kind", "send")
                put("app", request.appLabel)
                put("package", request.packageName)
                request.recipient?.let { put("recipient", it) }
                request.message?.let { put("message", it) }
            },
            send = request,
        )
        return when (awaitLocalApproval(pending)) {
            LocalOutcome.STOPPED -> toolRefusal("send_not_approved", "Run stopped before the send was approved. Nothing was sent.")
            LocalOutcome.TIMED_OUT -> toolRefusal(
                "approval_timeout",
                "Nobody answered the send approval within ${LOCAL_APPROVAL_TIMEOUT_MS / 1_000} seconds, so " +
                    "nothing was sent. Ask the user again: they can tap Allow or just say \"yes\".",
            )
            LocalOutcome.DENIED -> toolRefusal(
                "send_denied",
                "The user did not approve sending this. Nothing was sent. Do not retry; ask what they want instead.",
            )
            LocalOutcome.ALLOWED -> dispatch()
        }
    }

    /**
     * Gate one sensitive step of a workflow.
     *
     * The runner performs a whole sequence inside a single tool call, so
     * nothing else gets a chance to stop it. Turning on wireless debugging,
     * sending, paying, deleting or changing a permission is therefore marked in
     * the definition and asked about here, with the same card and the same
     * spoken "yes" as a send.
     *
     * Unlike a send there is no standing grant: a workflow step is approved for
     * the run in front of the user, never for every later run of that workflow.
     */
    suspend fun authorizeWorkflowStep(request: WorkflowConfirmation): WorkflowConfirmationOutcome {
        // The card can contain private values from earlier steps. Keep them out of the trace.
        if (autoApproved("workflow_step", "${request.workflowId}/${request.stepId} ${request.action}")) return WorkflowConfirmationOutcome.ALLOWED
        val pending = try {
            openLocalApproval(
                prefix = "workflow",
                method = "workflow_step",
                details = buildJsonObject {
                    put("kind", "workflow_step")
                    put("workflow", request.workflowId)
                    put("step", request.stepId)
                    put("action", request.action)
                    put("what", request.summary)
                    put("package", request.packageName)
                    request.appLabel?.let { put("app", it) }
                },
                send = null,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (unavailable: IllegalStateException) {
            // Another approval already holds the card. Refusing is the safe
            // answer: the step is skipped, not run unattended.
            return WorkflowConfirmationOutcome.UNAVAILABLE
        }
        return when (awaitLocalApproval(pending)) {
            LocalOutcome.ALLOWED -> WorkflowConfirmationOutcome.ALLOWED
            LocalOutcome.DENIED -> WorkflowConfirmationOutcome.DENIED
            LocalOutcome.TIMED_OUT -> WorkflowConfirmationOutcome.TIMED_OUT
            LocalOutcome.STOPPED -> WorkflowConfirmationOutcome.DENIED
        }
    }

    private enum class LocalOutcome { ALLOWED, DENIED, TIMED_OUT, STOPPED }

    /** The chat this coordinator runs has full access, and it may use it. */
    private fun hasFullAccess(): Boolean {
        val sessionId = state.value.sessionId ?: return false
        return runCatching { fullAccess(sessionId) }.getOrDefault(false)
    }

    /**
     * True when full access answers this approval, so no card is shown. The
     * answer is written to the chat's trace: nobody saw it, so it has to be
     * findable afterwards.
     */
    private suspend fun autoApproved(method: String, what: String): Boolean {
        if (!hasFullAccess()) return false
        val token = synchronized(lifecycleLock) {
            if (!state.value.active || state.value.phase == RunPhase.STOPPING) throw CancellationException("Run stopped")
            epoch.get()
        }
        state.value.sessionId?.let { sessionId ->
            trace(sessionId, "approval_auto_allowed", buildJsonObject {
                put("method", method); put("what", what.take(200))
            })
        }
        ensureCurrent(token)
        return true
    }

    private fun openLocalApproval(
        prefix: String,
        method: String,
        details: kotlinx.serialization.json.JsonObject,
        send: SendRequest?,
    ): PendingLocalApproval {
        val pending = synchronized(lifecycleLock) {
            val token = epoch.get()
            val currentThread = thread ?: throw CancellationException("Run stopped")
            val currentTurn = turn ?: throw CancellationException("Run stopped")
            if (!isCurrentTurnLocked(token, currentThread, currentTurn)) {
                throw CancellationException("Run stopped")
            }
            check(state.value.approval == null && pendingLocalApproval == null) {
                "Another approval is already waiting for the user."
            }
            val id = "$prefix-${UUID.randomUUID()}"
            val approval = EngineEvent.Approval(
                requestId = id,
                method = method,
                details = details,
                threadId = currentThread,
                turnId = currentTurn,
            )
            PendingLocalApproval(
                id = id,
                token = token,
                threadId = currentThread,
                turnId = currentTurn,
                decision = CompletableDeferred(),
                send = send,
            ).also {
                pendingLocalApproval = it
                mutableState.value = state.value.copy(
                    approval = approval,
                    status = "Waiting for your approval",
                )
                // Name where the card is. The floating card is all the user can
                // see while another app is in front, so "waiting for approval"
                // on its own tells them nothing they can act on.
                overlay.updateState(OverlayState(OverlayPhase.RUNNING, "Approve in Hey Mike"))
            }
        }
        // Outside the lock: this hands control to the host's UI thread.
        runCatching { bringToForeground() }
        return pending
    }

    private suspend fun awaitLocalApproval(pending: PendingLocalApproval): LocalOutcome {
        // null means nobody answered; false means the user said no. They are
        // different outcomes and the model has to be able to tell them apart.
        val askedAt = nowNanos()
        val decision = try {
            withTimeoutOrNull(LOCAL_APPROVAL_TIMEOUT_MS) { pending.decision.await() }
        } catch (cancelled: CancellationException) {
            approvalNanos.addAndGet(nowNanos() - askedAt)
            clearLocalApproval(pending)
            throw cancelled
        }
        approvalNanos.addAndGet(nowNanos() - askedAt)
        return synchronized(lifecycleLock) {
            val stillCurrent = pendingLocalApproval === pending &&
                isCurrentTurnLocked(pending.token, pending.threadId, pending.turnId)
            clearLocalApprovalLocked(pending)
            when {
                !stillCurrent -> LocalOutcome.STOPPED
                decision == null -> LocalOutcome.TIMED_OUT
                decision == false -> LocalOutcome.DENIED
                else -> LocalOutcome.ALLOWED
            }
        }
    }

    private fun beginTurn(token: Long) {
        synchronized(lifecycleLock) {
            ensureCurrentLocked(token)
            awaitingTurn = true
            turn = null
            startupEvents.clear()
        }
    }

    private suspend fun activateTurn(token: Long, startedTurn: String): Boolean {
        val replay = synchronized(lifecycleLock) {
            if (!isCurrentLocked(token) || startedTurn.isBlank()) {
                // A late reply may arrive after this coordinator was reused.
                // Only the old turn's interruption may run; its reply must not
                // clear the new turn's buffered calls or startup marker.
                if (epoch.get() == token) {
                    startupEvents.clear()
                    awaitingTurn = false
                }
                null
            } else {
                turn = startedTurn
                awaitingTurn = false
                val events = startupEvents.filter { turnIdOf(it) == startedTurn }
                startupEvents.clear()
                events
            }
        } ?: return false
        replay.forEach { handleEvent(it) }
        return true
    }

    private fun bufferStartupEvent(event: EngineEvent): Boolean = synchronized(lifecycleLock) {
        if (!awaitingTurn) return@synchronized false
        // A lost connection also loses the start reply; waiting for that reply
        // before handling its failure would strand the whole run.
        if (event is EngineEvent.Failure && event.uncertain) return@synchronized false
        val expectedThread = thread
        val eventThread = threadIdOf(event)
        val eventTurn = turnIdOf(event)
        if (expectedThread.isNullOrBlank() || eventThread != expectedThread || eventTurn.isNullOrBlank()) {
            false
        } else {
            // Keep the started ID only for Stop. All startup events still wait
            // for the turn/start reply before any text or tool can be handled.
            if (event is EngineEvent.TurnStarted) turn = eventTurn
            startupEvents.addLast(event)
            true
        }
    }

    private fun matches(threadId: String?, turnId: String?): Boolean = synchronized(lifecycleLock) {
        state.value.active && state.value.phase != RunPhase.STOPPING &&
            !threadId.isNullOrBlank() && !turnId.isNullOrBlank() &&
            threadId == thread && turnId == turn
    }

    private fun approvalMatchesLocked(approval: EngineEvent.Approval): Boolean =
        state.value.active && state.value.phase != RunPhase.STOPPING &&
            !approval.threadId.isNullOrBlank() && !approval.turnId.isNullOrBlank() &&
            approval.threadId == thread && approval.turnId == turn

    private fun failureMatches(event: EngineEvent.Failure): Boolean = synchronized(lifecycleLock) {
        if (!state.value.active || state.value.phase == RunPhase.STOPPING) return@synchronized false
        if (event.threadId.isNullOrBlank() && event.turnId.isNullOrBlank()) true
        else event.threadId == thread && (event.turnId == turn || (event.uncertain && event.turnId.isNullOrBlank()))
    }

    private fun isCurrent(token: Long): Boolean = synchronized(lifecycleLock) { isCurrentLocked(token) }

    private fun isCurrentLocked(token: Long): Boolean =
        epoch.get() == token && state.value.active && state.value.phase != RunPhase.STOPPING

    private fun isCurrentTurn(token: Long, threadId: String, turnId: String): Boolean = synchronized(lifecycleLock) {
        isCurrentTurnLocked(token, threadId, turnId)
    }

    private fun isCurrentTurnLocked(token: Long, threadId: String, turnId: String): Boolean =
        isCurrentLocked(token) && thread == threadId && turn == turnId

    private fun isCurrentApproval(request: ApprovalRequest): Boolean = synchronized(lifecycleLock) { isCurrentApprovalLocked(request) }

    private fun isCurrentApprovalLocked(request: ApprovalRequest): Boolean =
        isCurrentLocked(request.token) && state.value.approval == request.approval && approvalMatchesLocked(request.approval)

    private fun ensureCurrent(token: Long) {
        synchronized(lifecycleLock) { ensureCurrentLocked(token) }
    }

    private fun ensureCurrentLocked(token: Long) {
        if (!isCurrentLocked(token)) throw CancellationException("Run stopped")
    }

    private fun clearLocalApproval(pending: PendingLocalApproval) {
        synchronized(lifecycleLock) { clearLocalApprovalLocked(pending) }
    }

    private fun clearLocalApprovalLocked(pending: PendingLocalApproval) {
        if (pendingLocalApproval !== pending) return
        pendingLocalApproval = null
        if (state.value.approval?.requestId == pending.id) {
            mutableState.value = state.value.copy(approval = null, status = "Working")
        }
    }

    private fun cancelLocalApprovalLocked() {
        val pending = pendingLocalApproval ?: return
        pending.decision.complete(false)
        pendingLocalApproval = null
        // The waiter clears its own card, but only while it still owns the
        // pending slot. It no longer does, so leaving the card in the state
        // would strand it: every later approval, local or engine, is refused
        // while one is already showing.
        if (state.value.approval?.requestId == pending.id) {
            mutableState.value = state.value.copy(approval = null)
        }
    }

    private suspend fun handleEvent(event: EngineEvent) {
        if (keepUnconfirmedStop) noteStopEvent(event)
        if (bufferStartupEvent(event)) return
        when (event) {
            is EngineEvent.TurnStarted -> synchronized(lifecycleLock) {
                if (voiceMode && event.threadId == thread && event.turnId.isNotBlank()) {
                    turn = event.turnId
                    mutableState.value = state.value.copy(
                        phase = RunPhase.THINKING,
                        status = "Working from voice",
                        controlling = false,
                    )
                }
            }
            is EngineEvent.TextDelta -> if (matches(event.threadId, event.turnId) && !isVoiceMode()) {
                appendAssistant(event.text, event.itemId)
            }
            is EngineEvent.MessageCompleted -> if (matches(event.threadId, event.turnId) && !isVoiceMode()) {
                if (assistantItemId != event.itemId || assistantText.toString() != event.text) {
                    if (assistantItemId == event.itemId) {
                        synchronized(lifecycleLock) { assistantText.clear(); textRevision++ }
                    }
                    appendAssistant(event.text, event.itemId)
                }
                lastMessageWasFinal = event.phase == "final_answer"
                flushAssistantSegment(clear = false)
            }
            is EngineEvent.GeneratedImage -> if (matches(event.threadId, event.turnId)) {
                val token = epoch.get()
                val sessionId = state.value.sessionId ?: return
                flushAssistantSegment()
                val image = try { withContext(Dispatchers.IO) {
                    // Mike's own copy goes to the chat's private folder, never into a project.
                    // On the phone that is the working folder: one ask per file, as before.
                    val private = sessions.privateFolder(sessionId).canonicalFile
                    val saved = event.savedPath?.let(::File)?.canonicalFile?.takeIf { file ->
                        // The working folder is asked for only when the saved file is not in the private one.
                        (file.toPath().startsWith(private.toPath()) ||
                            file.toPath().startsWith(sessions.workspace(sessionId).canonicalFile.toPath())) &&
                            file.isFile && file.length() <= 20L * 1024 * 1024
                    }
                    saved ?: run {
                        require(event.base64.length <= 28 * 1024 * 1024) { "Generated image exceeds the preview limit." }
                        val bytes = java.util.Base64.getDecoder().decode(event.base64)
                        require(bytes.isNotEmpty()) { "Generated image is empty." }
                        val ext = if (bytes.size > 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte()) "jpg" else "png"
                        File(private, "images/${UUID.randomUUID()}.$ext").apply { parentFile!!.mkdirs(); writeBytes(bytes) }
                    }
                } } catch (cancelled: CancellationException) { throw cancelled }
                catch (failure: Exception) {
                    sessions.append(message(sessionId, "system", "Could not show the generated image: ${failure.message}"))
                    return
                }
                ensureCurrent(token)
                sessions.append(message(sessionId, "assistant", "Generated image", listOf(image.absolutePath)))
                trace(sessionId, "assistant", buildJsonObject {
                    put("text", "Generated image")
                    put("attachment", image.absolutePath)
                    put("threadId", event.threadId)
                    put("turnId", event.turnId)
                })
            }
            is EngineEvent.ToolCall -> {
                if (!matches(event.threadId, event.turnId)) {
                    runCatching { engine.answerTool(event.requestId, ToolResult("Run stopped. No device action was performed.", success = false)) }
                    return
                }
                val receivedAt = nowNanos()
                val token = synchronized(lifecycleLock) { epoch.get() }
                val sessionId = synchronized(lifecycleLock) { state.value.sessionId } ?: run {
                    runCatching { engine.answerTool(event.requestId, ToolResult("No chat owns this call. No device action was performed.", success = false)) }
                    return
                }
                flushAssistantSegment()
                lastMessageWasFinal = false
                val call = InFlightCall(event.threadId.orEmpty(), event.turnId.orEmpty())
                inFlightCalls[event.requestId] = call
                call.job = launchTool {
                    try { toolLock.withLock {
                        if (!isCurrentTurn(token, event.threadId.orEmpty(), event.turnId.orEmpty())) return@withLock
                        // The chat's own tools leave the phone alone, so they do not wait for it.
                        if (event.name in ChatTools.NAMES) {
                            serveChatTool(token, sessionId, event, receivedAt, call)
                            return@withLock
                        }
                        val independent = !tools.requiresDeviceLease(event.name)
                        if (independent) {
                            synchronized(lifecycleLock) {
                                val work = runWorkspace
                                if (!isCurrentTurnLocked(token, event.threadId.orEmpty(), event.turnId.orEmpty()) || work == null) return@withLock
                                tools.beginIndependentTool(event.name, token.toString(), work)
                            }
                        } else if (!claimDevice(token, event.threadId.orEmpty(), event.turnId.orEmpty())) return@withLock
                        val visible = usesScreen(event.name, event.arguments)
                        if (visible) {
                            synchronized(lifecycleLock) { if (deviceHeld) screenSticky = true }
                        }
                        val capture = tools.hidesOverlayDuringCapture(event.name)
                        // act_and_observe wraps the real action, so report that
                        // instead: callers care that a tap is happening, not
                        // which envelope carried it.
                        val toolName = if (event.name == "act_and_observe") {
                            runCatching { event.arguments["action"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                                ?.takeIf { it.isNotBlank() } ?: event.name
                        } else {
                            event.name
                        }
                        val status = toolName.replace('_', ' ')
                        val overlayState = if (visible) {
                            OverlayState(OverlayPhase.CONTROLLING, status)
                        } else {
                            OverlayState(OverlayPhase.RUNNING, status)
                        }
                        var captureHidden = false
                        var result: ToolResult
                        var callTraced = false
                        val callStarted = nowNanos()
                        var dispatchStarted: Long? = null
                        var dispatchFinished: Long? = null
                        var waitedNanos = 0L
                        try {
                            if (visible) runWorkspace?.let { tools.screenInUse(token.toString(), it) }
                            if (visible) {
                                // Idempotent show also checks a replaced/reconnected window host.
                                overlay.showState(overlayState)
                            } else if (!independent) {
                                overlay.updateState(overlayState)
                            }
                            // Attach before hiding: a first screen read must not create
                            // a visible card after the capture has already hidden it.
                            if (capture) {
                                captureHidden = true
                                overlay.setCaptureHidden(true)
                            }
                            ensureCurrentTurn(token, event.threadId.orEmpty(), event.turnId.orEmpty())
                            synchronized(lifecycleLock) {
                                mutableState.value = state.value.copy(phase = if (visible) RunPhase.CONTROLLING else RunPhase.TOOL, controlling = visible, status = status, toolName = toolName)
                            }
                            withContext(NonCancellable) { trace(sessionId, "tool_call", buildJsonObject {
                                put("threadId", event.threadId.orEmpty())
                                put("turnId", event.turnId.orEmpty())
                                put("requestId", event.requestId)
                                put("name", event.name)
                                put("arguments", event.arguments)
                            }); callTraced = true }
                            ensureCurrentTurn(token, event.threadId.orEmpty(), event.turnId.orEmpty())
                            val toolStart = nowNanos()
                            dispatchStarted = toolStart
                            // Any approval this call raises is subtracted below,
                            // so tool time stays device time.
                            val approvalsBefore = approvalNanos.get()
                            toolCalls++
                            try { result = tools.invoke(event.name, event.arguments) }
                            finally {
                                val waited = approvalNanos.get() - approvalsBefore
                                waitedNanos = waited
                                dispatchFinished = nowNanos()
                                toolMs += ((nowNanos() - toolStart) - waited).coerceAtLeast(0) / 1_000_000
                            }
                        } catch (cancelled: CancellationException) {
                            if (callTraced) traceToolCancelled(sessionId, event, callStarted, cancelled)
                            throw cancelled
                        } catch (error: Exception) {
                            result = ToolResult(error.message ?: "Device action failed", success = false)
                        } finally {
                            if (captureHidden) withContext(NonCancellable) {
                                runCatching { overlay.setCaptureHidden(false) }
                            }
                            synchronized(lifecycleLock) {
                                if (isCurrentTurnLocked(token, event.threadId.orEmpty(), event.turnId.orEmpty())) {
                                    mutableState.value = state.value.copy(phase = RunPhase.THINKING, controlling = false, status = "Working")
                                    if (!independent) overlay.updateState(OverlayState(OverlayPhase.THINKING))
                                }
                            }
                            handBackUnlessOnScreen()
                        }
                        val resultStarted = nowNanos()
                        withContext(NonCancellable) {
                            val imagePath = result.imageBase64?.let { persistTraceImage(sessionId, it) }
                            trace(sessionId, "tool_result", buildJsonObject {
                                put("threadId", event.threadId.orEmpty())
                                put("turnId", event.turnId.orEmpty())
                                put("requestId", event.requestId)
                                put("name", event.name)
                                put("success", result.success)
                                put("elapsedMs", (nowNanos() - callStarted).coerceAtLeast(0) / 1_000_000)
                                put("text", result.text)
                                put("attachments", buildJsonArray { result.attachmentPaths.forEach { add(it) } })
                                imagePath?.let { put("imageArtifact", it) }
                                if (result.imageBase64 != null && imagePath == null) put("imageArtifactError", "Image could not be saved")
                            })
                        }
                        if (isCurrentTurn(token, event.threadId.orEmpty(), event.turnId.orEmpty())) {
                            sessions.append(message(sessionId, "tool", "${event.name}: ${result.text.take(4_000)}", attachments = result.attachmentPaths))
                            if (answerCall(event.requestId, call, result)) {
                                traceToolTiming(sessionId, event, receivedAt, dispatchStarted, dispatchFinished, resultStarted, waitedNanos)
                            }
                        }
                    } } finally {
                        inFlightCalls.remove(event.requestId, call)
                        withContext(NonCancellable) { settleCall(token, sessionId, event, call) }
                    }
                }
            }
            is EngineEvent.Activity -> synchronized(lifecycleLock) {
                if (isCurrentLocked(epoch.get()) && !state.value.controlling &&
                    (event.threadId == null || (event.threadId == thread &&
                        (event.turnId == turn || (event.connectionStatus && event.turnId == null))))) {
                    mutableState.value = state.value.copy(status = event.text)
                    overlay.updateState(OverlayState(OverlayPhase.RUNNING, event.text))
                }
            }
            is EngineEvent.ItemActivity -> if (event.remote && matches(event.threadId, event.turnId) && !isVoiceMode()) {
                val sessionId = state.value.sessionId ?: return
                val key = "remote:${event.threadId}:${event.turnId}:${event.itemId}"
                val visible = SecretRedactor.redact("${event.title}\n\n${event.detail.take(4_000)}")
                if (remoteItems.add(key)) {
                    flushAssistantSegment()
                    sessions.append(message(sessionId, "remote_activity", visible).copy(id = key, state = event.state))
                } else {
                    sessions.updateMessage(key, visible, event.state)
                }
                if (event.state == "streaming") synchronized(lifecycleLock) {
                    if (isCurrentTurnLocked(epoch.get(), event.threadId, event.turnId)) {
                        mutableState.value = state.value.copy(status = event.title)
                    }
                }
            }
            is EngineEvent.ApprovalResolved -> synchronized(lifecycleLock) {
                val approval = state.value.approval
                if (approval?.requestId == event.requestId && approval.threadId == event.threadId && approval.turnId == event.turnId) {
                    mutableState.value = state.value.copy(approval = null, status = "Working")
                    overlay.updateState(OverlayState(OverlayPhase.RUNNING, "Working"))
                }
                // A tool call the engine gave up on: nobody reads its answer now, and
                // a panel or question left waiting would hold every later call.
                inFlightCalls[event.requestId]?.takeIf { it.threadId == event.threadId.orEmpty() && it.turnId == event.turnId.orEmpty() }
                    ?.close(CALL_CANCELLED_BY_ENGINE)
            }
            is EngineEvent.Approval -> {
                if (synchronized(lifecycleLock) { approvalMatchesLocked(event) } && autoApproved(event.method, event.requestId)) {
                    // Trace writing can suspend while Stop revokes the run.
                    if (synchronized(lifecycleLock) { approvalMatchesLocked(event) }) {
                        engine.answerApproval(event.requestId, true)
                    }
                    return
                }
                val accepted = synchronized(lifecycleLock) {
                    if (approvalMatchesLocked(event) && state.value.approval == null && pendingLocalApproval == null) {
                        mutableState.value = state.value.copy(approval = event, status = "Waiting for your approval")
                        overlay.updateState(OverlayState(OverlayPhase.RUNNING, "Waiting for approval"))
                        true
                    } else {
                        false
                    }
                }
                if (!accepted) {
                    runCatching { engine.answerApproval(event.requestId, false) }
                }
            }
            is EngineEvent.TurnFinished -> if (matches(event.threadId, event.turnId)) {
                state.value.sessionId?.let { sessionId -> trace(sessionId, "turn_finished", buildJsonObject {
                    put("threadId", event.threadId); put("turnId", event.turnId); put("status", event.status)
                }) }
                if (isVoiceMode()) {
                    if (event.status == "failed") {
                        state.value.sessionId?.let { sessions.append(message(it, "system", event.error ?: "Voice task failed")) }
                    }
                    synchronized(lifecycleLock) {
                        if (voiceMode && thread == event.threadId && turn == event.turnId) {
                            turn = null
                            mutableState.value = state.value.copy(
                                phase = RunPhase.THINKING,
                                status = "Listening",
                                controlling = false,
                                approval = null,
                            )
                            screenSticky = false
                        }
                    }
                    // The voice conversation keeps listening between tasks;
                    // only its delegated turn owns these screen handles.
                    handBackUnlessOnScreen()
                } else when (event.status) {
                    "failed" -> {
                        val error = event.error ?: "${runEngine.label} could not finish"
                        synchronized(lifecycleLock) {
                            assistantOutcome = "error"
                            mutableState.value = state.value.copy(
                                phase = RunPhase.ERROR, status = error, startedAt = null,
                                limit = (event.limitReached ?: UsageLimitText.recognize(error))?.copy(engine = runEngine),
                            )
                        }
                        state.value.sessionId?.let { sessions.append(message(it, "system", error)) }
                    }
                    "interrupted" -> synchronized(lifecycleLock) {
                        assistantOutcome = "interrupted"
                        mutableState.value = state.value.copy(status = "Interrupted")
                    }
                    "completed" -> if (event.backgroundTasks.isNotEmpty()) state.value.sessionId?.let { sessionId ->
                        // Said in the chat, so later output is not a surprise.
                        sessions.append(message(sessionId, "system",
                            "${runEngine.label} is still running in the background: ${event.backgroundTasks.joinToString("; ")}. " +
                                "When it finishes, the follow-up shows here as a new run you can stop."))
                    }
                }
                if (!isVoiceMode()) completion?.complete(Unit)
            }
            is EngineEvent.Failure -> if (failureMatches(event)) {
                state.value.sessionId?.let { sessions.append(message(it, "system", event.message)) }
                if (isVoiceMode()) {
                    synchronized(lifecycleLock) {
                        if (voiceMode) {
                            turn = null
                            mutableState.value = state.value.copy(
                                phase = RunPhase.THINKING,
                                status = "Voice task failed",
                                controlling = false,
                                approval = null,
                            )
                        }
                    }
                } else {
                    synchronized(lifecycleLock) {
                        assistantOutcome = "error"
                        mutableState.value = state.value.copy(
                            phase = RunPhase.ERROR, status = event.message, outcomeUnknown = event.uncertain, startedAt = null,
                            limit = (event.limitReached ?: UsageLimitText.recognize(event.message))?.copy(engine = runEngine),
                        )
                    }
                    completion?.complete(Unit)
                }
            }
            is EngineEvent.AccountChanged, is EngineEvent.UsageChanged, EngineEvent.SkillsChanged -> Unit
        }
    }

    /**
     * Answer the chat's own tools. None takes the phone: a question
     * can wait minutes, and another chat's tools must not wait with it.
     */
    private suspend fun serveChatTool(token: Long, sessionId: String, event: EngineEvent.ToolCall, receivedAt: Long, call: InFlightCall) {
        val threadId = event.threadId.orEmpty()
        val turnId = event.turnId.orEmpty()
        withContext(NonCancellable) { trace(sessionId, "tool_call", buildJsonObject {
            put("threadId", threadId)
            put("turnId", turnId)
            put("requestId", event.requestId)
            put("name", event.name)
            put("arguments", event.arguments)
        }) }
        toolCalls++
        val started = nowNanos()
        val waitedBefore = approvalNanos.get()
        // A panel's secret values go to the engine but never into the trace.
        var traceText: String? = null
        val result = try {
            ensureCurrentTurn(token, threadId, turnId)
            when (event.name) {
                ChatTools.ASK -> askUser(token, sessionId, threadId, turnId, event.arguments) { call.shown = true }
                AgentPanels.NAME -> showPanel(token, sessionId, threadId, turnId, event.arguments, { call.expiredInChat = true }) { call.shown = true }.let { (real, masked) ->
                    traceText = masked
                    real
                }
                ChatTools.TITLE -> {
                    ensureCurrentTurn(token, threadId, turnId)
                    val title = event.arguments["title"]?.let { it as? kotlinx.serialization.json.JsonPrimitive }
                        ?.takeIf { it.isString }?.contentOrNull.orEmpty()
                    chatTitles.refine(sessionId, threadId, title)
                }
                SessionAgentTools.NAME -> sessionAgents?.invoke()?.invoke(sessionId, event.arguments) {
                    isCurrentTurn(token, threadId, turnId)
                } ?: toolRefusal("not_available", "Session agents are not configured.")
                else -> showMedia(token, sessionId, threadId, turnId, event.arguments)
            }
        } catch (cancelled: CancellationException) {
            traceToolCancelled(sessionId, event, started, cancelled)
            throw cancelled
        } catch (error: Exception) {
            toolRefusal("failed", error.message ?: "${event.name} failed")
        } finally {
            // Waiting for a person is not tool time.
            toolMs += ((nowNanos() - started) - (approvalNanos.get() - waitedBefore)).coerceAtLeast(0) / 1_000_000
            synchronized(lifecycleLock) {
                if (isCurrentTurnLocked(token, threadId, turnId)) {
                    mutableState.value = state.value.copy(phase = RunPhase.THINKING, controlling = false, status = "Working")
                    overlay.updateState(OverlayState(OverlayPhase.THINKING))
                }
            }
        }
        val dispatchFinished = nowNanos()
        val waitedNanos = approvalNanos.get() - waitedBefore
        withContext(NonCancellable) { trace(sessionId, "tool_result", buildJsonObject {
            put("threadId", threadId)
            put("turnId", turnId)
            put("requestId", event.requestId)
            put("name", event.name)
            put("success", result.success)
            put("text", traceText ?: result.text)
            put("elapsedMs", (nowNanos() - started).coerceAtLeast(0) / 1_000_000)
        }) }
        if (!isCurrentTurn(token, threadId, turnId)) return
        if (answerCall(event.requestId, call, result)) {
            traceToolTiming(sessionId, event, receivedAt, started, dispatchFinished, dispatchFinished, waitedNanos)
        }
    }

    /** Answer the engine once. False when the call was already answered or given up. */
    private suspend fun answerCall(requestId: String, call: InFlightCall, result: ToolResult): Boolean {
        if (!call.settled.compareAndSet(false, true)) return false
        engine.answerTool(requestId, result)
        return true
    }

    /**
     * After a tool job ends. A call left unanswered while its turn still runs
     * gets a failure, so the model never waits on it or guesses its outcome.
     * A panel or question that closed without the user's answer says so in the chat.
     */
    private suspend fun settleCall(token: Long, sessionId: String, event: EngineEvent.ToolCall, call: InFlightCall) {
        val closedBy = call.closedBy
        if (closedBy != null && call.shown) {
            val what = if (event.name == ChatTools.ASK) "The question" else "The panel"
            val why = if (closedBy == CALL_CANCELLED_BY_ENGINE) "Mike stopped waiting for it" else "Mike's turn ended"
            runCatching {
                // A chat panel already says so on its own receipt.
                if (!call.expiredInChat) {
                    sessions.append(message(sessionId, "system", "$what closed: $why, so an answer there would not reach him. Taps already made stay done."))
                }
                trace(sessionId, "tool_closed", buildJsonObject {
                    put("requestId", event.requestId)
                    put("name", event.name)
                    put("reason", closedBy)
                })
            }
        }
        if (!isCurrentTurn(token, call.threadId, call.turnId)) return
        if (!call.settled.compareAndSet(false, true)) return
        runCatching {
            engine.answerTool(event.requestId, ToolResult(
                "Hey Mike ended this ${event.name} call without a result. Nothing it would have created exists. " +
                    "If it was a device action, it may or may not have run: check before you repeat it.",
                success = false,
            ))
        }
    }

    /** App-side boundaries only. No model-time or network-time attribution. */
    private suspend fun traceToolTiming(
        sessionId: String, event: EngineEvent.ToolCall, receivedAt: Long,
        dispatchStarted: Long?, dispatchFinished: Long?, resultStarted: Long, waitedNanos: Long,
    ) {
        val deliveredAt = nowNanos()
        fun ms(ns: Long) = ns.coerceAtLeast(0) / 1_000_000
        trace(sessionId, "tool_timing", buildJsonObject {
            put("threadId", event.threadId.orEmpty()); put("turnId", event.turnId.orEmpty())
            put("requestId", event.requestId); put("name", event.name)
            put("queueMs", ms((dispatchStarted ?: resultStarted) - receivedAt))
            put("dispatchMs", if (dispatchStarted != null && dispatchFinished != null) ms(dispatchFinished - dispatchStarted) else 0)
            put("approvalMs", ms(waitedNanos))
            put("resultDeliveryMs", ms(deliveredAt - (dispatchFinished ?: resultStarted)))
            put("totalMs", ms(deliveredAt - receivedAt))
        })
    }

    /**
     * Put a question in the chat and wait for the user. The host sees it in
     * [RunState.question]: it draws the card, and posts a notification the
     * user can answer from when the app is not in front.
     */
    suspend fun askConnectedApp(question: String, options: List<String>): String? {
        val snapshot = synchronized(lifecycleLock) {
            val id = state.value.sessionId ?: return null
            val th = thread ?: return null
            val tr = turn ?: return null
            Triple(id, th, tr)
        }
        val reply = askUser(epoch.get(), snapshot.first, snapshot.second, snapshot.third, buildJsonObject {
            put("question", question)
            put("options", JsonArray(options.map(::JsonPrimitive)))
        })
        return runCatching { Json.parseToJsonElement(reply.text).jsonObject["answer"]?.jsonPrimitive?.contentOrNull }.getOrNull()
    }

    private suspend fun askUser(
        token: Long, sessionId: String, threadId: String, turnId: String, arguments: JsonObject, onShown: () -> Unit = {},
    ): ToolResult {
        val question = ChatTools.question("ask-${UUID.randomUUID()}", arguments).getOrElse {
            return toolRefusal("bad_question", it.message ?: "The question could not be read.")
        }
        val pending = synchronized(lifecycleLock) {
            if (!isCurrentTurnLocked(token, threadId, turnId)) throw CancellationException("Run stopped")
            if (pendingPanel != null) {
                return toolRefusal("busy", "A panel already waits for the user. One question or panel at a time.")
            }
            PendingQuestion(question, CompletableDeferred()).also {
                pendingQuestion = it
                mutableState.value = state.value.copy(
                    phase = RunPhase.TOOL, controlling = false, status = "Waiting for your answer",
                    toolName = ChatTools.ASK, question = question,
                )
                overlay.updateState(OverlayState(OverlayPhase.RUNNING, "Waiting for your answer"))
            }
        }
        onShown()
        val askedAt = nowNanos()
        val reply = try {
            // In the chat as Mike's own words, so the history reads as asked and answered.
            sessions.append(message(sessionId, "assistant", question.question))
            withTimeoutOrNull(ChatTools.ASK_TIMEOUT_MS) { pending.reply.await() }
        } finally {
            approvalNanos.addAndGet(nowNanos() - askedAt)
            synchronized(lifecycleLock) {
                if (pendingQuestion === pending) pendingQuestion = null
                if (state.value.question?.id == question.id) mutableState.value = state.value.copy(question = null)
            }
        }
        ensureCurrentTurn(token, threadId, turnId)
        val answer = reply?.answer
        return when {
            reply == null -> toolRefusal(
                "no_answer",
                "Nobody answered within ${ChatTools.ASK_TIMEOUT_MS / 60_000} minutes. The question is in the chat. Do not ask " +
                    "it again now: say what you are waiting for and end your turn. The user will answer in the chat.",
            )
            answer == null -> toolRefusal(
                "skipped",
                "The user chose not to answer. Go on without it if you can; otherwise say what you need and end your turn.",
            )
            else -> {
                sessions.append(message(sessionId, "user", answer))
                trace(sessionId, "user", buildJsonObject { put("text", answer); put("source", "ask_reply") })
                ChatTools.answered(answer)
            }
        }
    }

    /**
     * Show a `show_ui` panel and wait, as [askUser] waits. Returns the
     * engine's result and the same result with secrets masked, for the trace.
     */
    private suspend fun showPanel(
        token: Long, sessionId: String, threadId: String, turnId: String, arguments: JsonObject,
        onExpired: () -> Unit = {}, onShown: () -> Unit = {},
    ): Pair<ToolResult, String> {
        val known = tools.definitions.map { it.name }.toSet()
        val check: (String, JsonObject) -> String? = { tool, args ->
            when {
                tool in ChatTools.NAMES || tool == SessionAgentTools.NAME -> "$tool is a chat tool, not a device action."
                tool !in known -> "$tool is not one of your device tools."
                // The panel sits in Mike's own window: a tap or a screen read would land on it.
                usesScreen(tool, args) -> "$tool uses the screen, and the panel is on it. Bind only tools that leave the screen alone."
                else -> null
            }
        }
        if (arguments.containsKey("panel_id")) {
            // A saved panel, read or changed from any chat. A new definition passes this turn's checks first.
            val definition = JsonObject(arguments.filterKeys { it != "panel_id" && it != "ops" && it != "state" })
            if (definition.isNotEmpty()) {
                AgentPanels.parse("panel-${UUID.randomUUID()}", definition, created = true, checkCall = check).exceptionOrNull()?.let {
                    val refusal = toolRefusal("bad_panel", "The panel did not change: ${it.message ?: "it could not be read."}")
                    return refusal to refusal.text
                }
            }
            val result = panelHost?.manage(sessionId, arguments)
                ?: toolRefusal("unsupported", "This build keeps no saved panels.")
            return result to result.text
        }
        val panel = AgentPanels.parse("panel-${UUID.randomUUID()}", arguments, created = true, checkCall = check).getOrElse {
            val refusal = toolRefusal("bad_panel", it.message ?: "The panel could not be read.")
            return refusal to refusal.text
        }
        if (panel.placement.detached) {
            // It outlives the turn: the host keeps it, and the user approves it there, not here.
            val result = panelHost?.propose(sessionId, arguments)
                ?: toolRefusal("unsupported", "This build cannot keep panels outside the chat. Use the chat, lifetime turn.")
            return result to result.text
        }
        val pending = synchronized(lifecycleLock) {
            if (!isCurrentTurnLocked(token, threadId, turnId)) throw CancellationException("Run stopped")
            if (pendingPanel != null || pendingQuestion != null) {
                val busy = toolRefusal("busy", "Something already waits for the user. One question or panel at a time.")
                return busy to busy.text
            }
            PendingPanel(panel, CompletableDeferred(), token, threadId, turnId, sessionId).also {
                pendingPanel = it
                mutableState.value = state.value.copy(
                    phase = RunPhase.TOOL, controlling = false, status = "Waiting for you",
                    toolName = AgentPanels.NAME, panel = panel,
                    panelActions = panel.actions.associate { action -> action.id to PanelActionState(on = if (action.switch) action.on else null) } +
                        panel.liveSliders.associate { slider -> slider.id to PanelActionState(value = slider.initial) },
                )
                overlay.updateState(OverlayState(OverlayPhase.RUNNING, "Waiting for you"))
            }
        }
        onShown()
        val askedAt = nowNanos()
        var titleId: String? = null
        var answer: PanelReply? = null
        val reply = try {
            titleId = message(sessionId, "assistant", panel.title).also { sessions.append(it) }.id
            // A tap on an action counts as use: the wait starts over while the user works the panel.
            while (answer == null) {
                val seen = pending.touched.get()
                answer = withTimeoutOrNull(ChatTools.ASK_TIMEOUT_MS) { pending.reply.await() }
                if (answer == null && pending.touched.get() == seen && !pending.actionLock.isLocked) break
            }
            answer
        } finally {
            synchronized(lifecycleLock) {
                if (pendingPanel === pending) pendingPanel = null
            }
            // An action still running finishes before Mike hears back, so his next call cannot race it.
            withContext(NonCancellable) { withTimeoutOrNull(PANEL_ACTION_DRAIN_MS) { pending.actionLock.withLock { } } }
            approvalNanos.addAndGet(nowNanos() - askedAt)
            synchronized(lifecycleLock) {
                if (state.value.panel?.id == panel.id) mutableState.value = state.value.copy(panel = null, panelActions = emptyMap())
            }
            // Closed with no answer (timeout, turn end, Stop): the chat keeps a receipt, not a form.
            val shownAs = titleId
            if (answer == null && shownAs != null) {
                val tapped = synchronized(lifecycleLock) { pending.log.isNotEmpty() }
                withContext(NonCancellable) {
                    runCatching {
                        sessions.updateMessage(shownAs, panel.title, if (tapped) AgentPanels.EXPIRED_AFTER_TAPS else AgentPanels.EXPIRED)
                        onExpired()
                    }
                }
            }
        }
        ensureCurrentTurn(token, threadId, turnId)
        val log = synchronized(lifecycleLock) { pending.log.toList() }
        if (reply == null) {
            val none = ToolResult(AgentPanels.timedOut(log, ChatTools.ASK_TIMEOUT_MS / 60_000), success = false)
            return none to none.text
        }
        val said = reply.typed ?: AgentPanels.summary(panel, reply)
        if (said.isNotBlank()) {
            sessions.append(message(sessionId, "user", said))
            trace(sessionId, "user", buildJsonObject { put("text", said); put("source", "panel_reply") })
        }
        val real = AgentPanels.result(panel, reply, mask = false, log = log)
        return ToolResult(real, success = reply.typed == null && reply.button != null) to AgentPanels.result(panel, reply, mask = true, log = log)
    }

    /** Bring each file into the chat's folder and show them as one message from Mike. */
    private suspend fun showMedia(token: Long, sessionId: String, threadId: String, turnId: String, arguments: JsonObject): ToolResult {
        val show = ChatTools.show(arguments).getOrElse {
            return toolRefusal("bad_request", it.message ?: "The files could not be read.")
        }
        val into = chatMediaInto
        val fetch: suspend (String, File) -> String = when {
            into != null -> { address, work -> into(sessionId, address, work, sessions.privateFolder(sessionId)) }
            else -> chatMedia ?: return toolRefusal("unsupported", "This build cannot show media in the chat.")
        }
        val work = synchronized(lifecycleLock) {
            if (!isCurrentTurnLocked(token, threadId, turnId)) throw CancellationException("Run stopped")
            mutableState.value = state.value.copy(phase = RunPhase.TOOL, controlling = false, status = "Getting media", toolName = ChatTools.SHOW)
            overlay.updateState(OverlayState(OverlayPhase.RUNNING, "show media"))
            runWorkspace
        } ?: sessions.workspace(sessionId)
        val shown = mutableListOf<String>()
        val failed = mutableListOf<String>()
        for (address in show.files) {
            // A name that says what the file is, is checked before any byte moves.
            if (ChatTools.namesOtherKind(address)) {
                failed += "$address: not a picture or a video"
                continue
            }
            try {
                val attachment = fetch(address, work)
                if (ChatTools.isMedia(attachment)) shown += attachment else failed += "$address: not a picture or a video"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed += "$address: ${error.message ?: "could not be read"}"
            }
        }
        ensureCurrentTurn(token, threadId, turnId)
        if (shown.isEmpty()) return toolRefusal("nothing_shown", "Nothing was shown. " + failed.joinToString("; "))
        val paths = shown
        sessions.append(message(sessionId, "assistant", show.caption, paths))
        trace(sessionId, "assistant", buildJsonObject {
            put("text", show.caption)
            put("attachments", buildJsonArray { paths.forEach { add(it) } })
            put("threadId", threadId)
            put("turnId", turnId)
        })
        return ChatTools.shown(
            shown.map(ChatTools::displayName), failed,
            remote = shown.filter(RemoteMediaRef::isRemote).map(ChatTools::displayName),
        )
    }

    private fun ensureCurrentTurn(token: Long, threadId: String, turnId: String) {
        synchronized(lifecycleLock) {
            if (!isCurrentTurnLocked(token, threadId, turnId)) throw CancellationException("Run stopped")
        }
    }

    private fun isVoiceMode(): Boolean = synchronized(lifecycleLock) { voiceMode }

    private suspend fun traceToolCancelled(sessionId: String, event: EngineEvent.ToolCall, started: Long, cancelled: CancellationException) = withContext(NonCancellable) {
        trace(sessionId, "tool_cancelled", buildJsonObject {
            put("threadId", event.threadId.orEmpty()); put("turnId", event.turnId.orEmpty())
            put("requestId", event.requestId); put("name", event.name)
            put("success", false); put("errorType", "cancelled")
            put("elapsedMs", (nowNanos() - started).coerceAtLeast(0) / 1_000_000)
            put("message", "Run cancelled. Completed side effects are not undone. Do not automatically replay this request.")
            put("outcomeUnknown", true)
            (cancelled as? WorkflowCancelledException)?.let {
                val report = it.report
                put("progress", jsonOrText(report))
            }
        })
    }

    private suspend fun trace(sessionId: String, type: String, details: JsonObject) {
        val entry = buildJsonObject {
            put("timestampMs", System.currentTimeMillis())
            put("type", type)
            details.forEach { (key, value) -> put(key, value) }
        }
        try {
            sessions.appendTrace(sessionId, entry)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (traceFailureReported.compareAndSet(false, true)) {
                runCatching {
                    sessions.append(message(sessionId, "system", "Session trace could not be saved: ${error.message}"))
                }
            }
        }
    }

    private suspend fun persistTraceImage(sessionId: String, encoded: String): String? = try {
        withContext(Dispatchers.IO) {
            require(encoded.length <= 28 * 1024 * 1024) { "Image exceeds the trace limit" }
            val bytes = java.util.Base64.getDecoder().decode(encoded)
            require(bytes.isNotEmpty()) { "Image is empty" }
            val extension = if (bytes.size > 2 && bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte()) "jpg" else "png"
            val relative = "trace-artifacts/${UUID.randomUUID()}.$extension"
            File(sessions.privateFolder(sessionId), relative).apply {
                parentFile!!.mkdirs()
                writeBytes(bytes)
            }
            relative
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private suspend fun appendAssistant(text: String, itemId: String?) {
        if (text.isEmpty()) return
        val token = epoch.get()
        if (itemId != null && assistantItemId != null && itemId != assistantItemId) flushAssistantSegment()
        ensureCurrent(token)
        if (assistantId == null) {
            val session = state.value.sessionId ?: return
            val id = UUID.randomUUID().toString()
            synchronized(lifecycleLock) { assistantId = id; assistantItemId = itemId }
            tracedAssistantId = null
            tracedAssistantText = null
            sessions.append(ChatMessage(id, session, "assistant", "", System.currentTimeMillis(), "streaming"))
        }
        synchronized(lifecycleLock) {
            ensureCurrentLocked(token)
            if (firstResponseMs == null) firstResponseMs = (nowNanos() - runStartedNanos) / 1_000_000
            assistantText.append(text)
            textRevision++
        }
        scheduleAssistantFlush()
    }

    /**
     * Mirror the agent's own words onto the floating card, so what it says on
     * its way to an action is visible outside the app too. Same text as the
     * chat message; the overlay decides how much of it fits.
     */
    private fun speakOnOverlay(text: String) {
        val line = text.trim()
        if (line.isEmpty()) return
        val fresh = synchronized(lifecycleLock) {
            if (overlaySpeech == line) false else { overlaySpeech = line; true }
        }
        if (fresh) runCatching { overlay.say(line) }
    }

    private suspend fun flushAssistantSegment(clear: Boolean = true) {
        val flush = synchronized(lifecycleLock) { textFlushJob.also { it?.cancel(); textFlushJob = null } }
        flush?.join()
        val id = assistantId
        if (id != null) {
            val text = assistantText.toString()
            assistantFlushLock.withLock { sessions.updateMessage(id, text, "complete") }
            if ((id != tracedAssistantId || text != tracedAssistantText) && text.isNotBlank()) {
                state.value.sessionId?.let { sessionId ->
                    trace(sessionId, if (id == tracedAssistantId) "assistant_revision" else "assistant", buildJsonObject {
                        put("messageId", id)
                        put("threadId", thread.orEmpty())
                        put("turnId", turn.orEmpty())
                        put("text", text)
                        put("phase", if (lastMessageWasFinal) "final_answer" else "message")
                    })
                }
                tracedAssistantId = id
                tracedAssistantText = text
            }
            speakOnOverlay(text)
        }
        if (clear) synchronized(lifecycleLock) {
            assistantId = null; assistantItemId = null; assistantText.clear(); textRevision = 0
        }
    }

    private fun scheduleAssistantFlush() {
        synchronized(lifecycleLock) {
            val id = assistantId ?: return
            if (textFlushJob != null) return
            val token = epoch.get()
            val job = scope.launch(start = CoroutineStart.LAZY) {
                while (isActive) {
                    delay(75)
                    val snapshot = synchronized(lifecycleLock) {
                        if (epoch.get() != token || assistantId != id) null
                        else AssistantTextSnapshot(textRevision, assistantText.toString())
                    } ?: return@launch
                    runCatching {
                        assistantFlushLock.withLock { sessions.updateMessage(id, snapshot.text, "streaming") }
                    }
                    speakOnOverlay(snapshot.text)
                    val settled = synchronized(lifecycleLock) {
                        epoch.get() == token && assistantId == id && textRevision == snapshot.revision
                    }
                    if (settled) return@launch
                }
            }
            textFlushJob = job
            job.invokeOnCompletion {
                synchronized(lifecycleLock) { if (textFlushJob === job) textFlushJob = null }
            }
            job.start()
        }
    }

    private suspend fun finalizeRun(token: Long, sessionId: String) {
        val final = synchronized(lifecycleLock) {
            if (epoch.get() != token) null
            else {
                cancelLocalApprovalLocked()
                // A call still open when the turn ends would hold the tool lock
                // (and a chat panel) into the next turn, so later calls never run.
                inFlightCalls.values.forEach { it.close(CALL_TURN_ENDED) }
                val flush = textFlushJob.also { it?.cancel() }
                textFlushJob = null
                awaitingTurn = false
                voiceMode = false
                startupEvents.clear()
                AssistantFinal(assistantId, assistantText.toString(), assistantOutcome, flush, deviceHeld.also { deviceHeld = false })
            }
        } ?: return
        final.flush?.let { job -> runCatching { withTimeout(1_000) { job.join() } } }
        tools.revokeIndependentTools()
        if (final.device) runCatching { tools.revoke() }
        runCatching { overlay.setCaptureHidden(false) }
        final.id?.let { id ->
            runCatching {
                assistantFlushLock.withLock { sessions.updateMessage(id, final.text, final.outcome) }
            }
            if ((id != tracedAssistantId || final.text != tracedAssistantText) && final.text.isNotBlank()) {
                trace(sessionId, if (id == tracedAssistantId) "assistant_revision" else "assistant", buildJsonObject {
                    put("messageId", id)
                    put("text", final.text)
                    put("phase", if (final.outcome == "complete" && lastMessageWasFinal) "final_answer" else final.outcome)
                })
                tracedAssistantId = id
                tracedAssistantText = final.text
            }
        }
        if (final.text.isBlank()) {
            val text = when (final.outcome) {
                "error" -> "The task could not finish. ${state.value.status}"
                "interrupted" -> "Stopped. Actions already completed were not undone."
                else -> "The run ended without a final reply. Check the activity details for the actions that completed."
            }
            sessions.append(message(sessionId, "assistant", text))
            trace(sessionId, "assistant", buildJsonObject { put("text", text); put("phase", final.outcome) })
        }
        val terminalOverlay = synchronized(lifecycleLock) {
            when {
                state.value.phase == RunPhase.ERROR -> OverlayState(OverlayPhase.ERROR, state.value.status)
                final.outcome == "interrupted" -> OverlayState(OverlayPhase.DONE, "Interrupted")
                else -> OverlayState(OverlayPhase.DONE)
            }
        }
        synchronized(lifecycleLock) {
            if (epoch.get() == token) {
                if (state.value.phase != RunPhase.ERROR) {
                    mutableState.value = RunState(
                        sessionId = sessionId,
                        status = if (final.outcome == "interrupted") "Interrupted" else "Ready",
                        runId = state.value.runId,
                        stopped = final.outcome == "interrupted",
                    )
                }
                mutableOutcomes.value = mutableOutcomes.value + (sessionId to mutableState.value)
                thread = null
                turn = null
                assistantId = null
                assistantText.clear()
                assistantOutcome = "complete"
                awaitingTurn = false
                startupEvents.clear()
                completion = null
            }
        }
        runCatching { overlay.finish(terminalOverlay) }
        if (final.device) share.lease.release(this)
        val metrics = RunMetrics(
            firstResponseMs = firstResponseMs,
            totalMs = (nowNanos() - runStartedNanos) / 1_000_000,
            toolCalls = toolCalls,
            toolMs = toolMs,
            approvalMs = approvalNanos.get() / 1_000_000,
        )
        metricsState.value = metricsState.value + (sessionId to metrics)
        trace(sessionId, "run_timing", buildJsonObject {
            put("runId", state.value.runId)
            put("totalMs", metrics.totalMs); put("toolCalls", metrics.toolCalls)
            put("toolMs", metrics.toolMs); put("approvalMs", metrics.approvalMs)
            put("outsideToolsMs", metrics.outsideToolsMs)
            metrics.firstResponseMs?.let { put("firstResponseMs", it) }
        })
        // Into the chat, not a log: the run that felt slow is the one someone
        // will ask about, and the answer belongs where they are already looking.
        RunSummary.line(metrics)?.let { summary ->
            runCatching { sessions.append(message(sessionId, "system", summary)) }
        }
        availableState.value = true
    }

    /**
     * A browser panel shown to the user, or an approval card for a browser
     * action, changes what is on the screen, so it takes the phone like a tap
     * would and keeps it to this run's end. False when the run is not current.
     */
    suspend fun claimBrowserScreen(): Boolean {
        val current = synchronized(lifecycleLock) { Triple(epoch.get(), thread, turn) }
        val threadId = current.second ?: return false
        val turnId = current.third ?: return false
        if (!claimDevice(current.first, threadId, turnId)) return false
        val work = synchronized(lifecycleLock) { if (deviceHeld) { screenSticky = true; runWorkspace } else null } ?: return false
        tools.screenInUse(current.first.toString(), work)
        return true
    }

    /**
     * Take the phone for this run before its first tool call. Another chat may
     * be driving it; this run waits, saying so, until that chat is done.
     */
    private suspend fun claimDevice(token: Long, threadId: String, turnId: String): Boolean {
        if (synchronized(lifecycleLock) { deviceHeld }) return true
        if (!share.lease.tryAcquire(this)) {
            synchronized(lifecycleLock) {
                if (isCurrentTurnLocked(token, threadId, turnId)) mutableState.value = state.value.copy(status = "Waiting for the phone")
            }
            share.lease.acquire(this)
        }
        // Armed only while the turn is still current, under the same lock a
        // stop reads [deviceHeld] in, so exactly one side hands the phone back.
        val armed = synchronized(lifecycleLock) {
            val work = runWorkspace
            if (isCurrentTurnLocked(token, threadId, turnId) && work != null) {
                tools.beginRun(token.toString(), work)
                deviceHeld = true
                true
            } else {
                false
            }
        }
        if (!armed) share.lease.release(this)
        return armed
    }

    /**
     * After a call that left the screen alone (files, contacts, a computer,
     * knowledge), give the phone back, so another chat's call can run before
     * this run's next one. A run on the screen keeps it: see [screenSticky].
     */
    private fun handBackUnlessOnScreen() {
        val released = synchronized(lifecycleLock) {
            if (!deviceHeld || screenSticky) {
                false
            } else {
                runCatching { tools.revoke() }
                deviceHeld = false
                true
            }
        }
        if (released) share.lease.release(this)
    }

    private fun usesScreen(name: String, arguments: JsonObject): Boolean =
        tools.needsControl(name, arguments) || tools.hidesOverlayDuringCapture(name) || name in SCREEN_READS

    private fun launchControl(block: suspend CoroutineScope.() -> Unit): Job {
        val job = scope.launch(start = CoroutineStart.LAZY, block = block)
        synchronized(lifecycleLock) { controlJobs.add(job) }
        job.invokeOnCompletion { synchronized(lifecycleLock) { controlJobs.remove(job) } }
        job.start()
        return job
    }

    private fun launchTool(block: suspend CoroutineScope.() -> Unit): Job {
        val job = scope.launch(start = CoroutineStart.LAZY, block = block)
        synchronized(lifecycleLock) { toolJobs.add(job) }
        job.invokeOnCompletion { synchronized(lifecycleLock) { toolJobs.remove(job) } }
        job.start()
        return job
    }

    private fun threadIdOf(event: EngineEvent): String? = when (event) {
        is EngineEvent.TurnStarted -> event.threadId
        is EngineEvent.TextDelta -> event.threadId
        is EngineEvent.ToolCall -> event.threadId
        is EngineEvent.TurnFinished -> event.threadId
        is EngineEvent.Approval -> event.threadId
        is EngineEvent.ApprovalResolved -> event.threadId
        is EngineEvent.Failure -> event.threadId
        is EngineEvent.MessageCompleted -> event.threadId
        is EngineEvent.GeneratedImage -> event.threadId
        is EngineEvent.Activity -> event.threadId
        is EngineEvent.ItemActivity -> event.threadId
        is EngineEvent.UsageChanged, is EngineEvent.AccountChanged, EngineEvent.SkillsChanged -> null
    }

    private fun turnIdOf(event: EngineEvent): String? = when (event) {
        is EngineEvent.TurnStarted -> event.turnId
        is EngineEvent.TextDelta -> event.turnId
        is EngineEvent.ToolCall -> event.turnId
        is EngineEvent.TurnFinished -> event.turnId
        is EngineEvent.Approval -> event.turnId
        is EngineEvent.ApprovalResolved -> event.turnId
        is EngineEvent.Failure -> event.turnId
        is EngineEvent.MessageCompleted -> event.turnId
        is EngineEvent.GeneratedImage -> event.turnId
        is EngineEvent.Activity -> event.turnId
        is EngineEvent.ItemActivity -> event.turnId
        is EngineEvent.UsageChanged, is EngineEvent.AccountChanged, EngineEvent.SkillsChanged -> null
    }

    private fun message(session: String, role: String, text: String, attachments: List<String> = emptyList()) =
        ChatMessage(UUID.randomUUID().toString(), session, role, text, System.currentTimeMillis(), attachmentPaths = attachments)

    private data class SteerRequest(val token: Long, val sessionId: String?, val threadId: String, val turnId: String, val prompt: String)
    private data class ApprovalRequest(val token: Long, val approval: EngineEvent.Approval)
    private data class PendingLocalApproval(
        val id: String,
        val token: Long,
        val threadId: String,
        val turnId: String,
        val decision: CompletableDeferred<Boolean>,
        /** Set for a send approval, so an "always" answer knows what to remember. */
        val send: SendRequest? = null,
    )
    /** [answer] is null when the user chose not to answer. */
    private class QuestionReply(val answer: String?)
    private class PendingQuestion(val question: UserQuestion, val reply: CompletableDeferred<QuestionReply>)

    /** One engine tool call. [settled] once answered or given up, so it is answered at most once. */
    private class InFlightCall(val threadId: String, val turnId: String) {
        val settled = AtomicBoolean(false)
        @Volatile var job: Job? = null
        /** The user could see it: a chat panel or question. */
        @Volatile var shown = false
        /** Why it ended with no answer, when the app gave up on it. */
        @Volatile var closedBy: String? = null
        /** A chat panel that closed unanswered and left an "Expired, not sent" receipt. */
        @Volatile var expiredInChat = false

        fun close(reason: String) {
            if (!settled.compareAndSet(false, true)) return
            closedBy = reason
            job?.cancel()
        }
    }
    private class PendingPanel(
        val panel: AgentPanel,
        val reply: CompletableDeferred<PanelReply>,
        val token: Long,
        val threadId: String,
        val turnId: String,
        val sessionId: String,
    ) {
        /** Held while one of the panel's actions runs. */
        val actionLock = Mutex()
        /** Counts taps, so the wait starts over while the user works the panel. */
        val touched = AtomicLong()
        /** What the taps did, for Mike. Guarded by the coordinator's lifecycle lock. */
        val log = mutableListOf<PanelActionLog>()
    }
    private data class AssistantTextSnapshot(val revision: Long, val text: String)
    private data class AssistantFinal(val id: String?, val text: String, val outcome: String, val flush: Job?, val device: Boolean)
    private data class StopContext(
        val stoppingEpoch: Long,
        val snapshot: RunState,
        val threadId: String?,
        val turnId: String?,
        val dispatchPending: Boolean,
        val assistantId: String?,
        val text: String,
        val controls: List<Job>,
        val toolsInFlight: List<Job>,
        val flush: Job?,
        val runJob: Job?,
        val device: Boolean,
    )

    /**
     * A stop with [keepUnconfirmedStop], from [stop] to the run's end. Every
     * `var` is read and written only under the coordinator's lifecycle lock.
     */
    private class PendingStop(val sessionId: String?, val runId: String?, val threadId: String?, var turnId: String?) {
        /** The turn's own end (TurnFinished or Failure) was seen. */
        var turnEnded = false
        /** That end was an uncertain Failure, or one that named no thread: what the turn did is not known. */
        var endUncertain = false
        /** The turn id the stop's own interrupt was sent for, if any. */
        var interruptedTurn: String? = null
        /** The coordinator already asked once by itself for a turn id learned late. */
        var autoChecked = false
        /** The stop's own steps are done and the engine did not confirm. */
        var unconfirmed = false
        /** [forceStop] took it; only [forceStop] ends it now. */
        var forcing = false
    }

    private data class VoiceStopContext(
        val stoppingEpoch: Long,
        val sessionId: String?,
        val threadId: String?,
        val turnId: String?,
        val controls: List<Job>,
        val toolsInFlight: List<Job>,
        val device: Boolean,
    )

    /** Internal rather than private so tests can advance to the real deadline. */
    internal companion object {
        const val LOCAL_APPROVAL_TIMEOUT_MS = 120_000L
        const val STOP_NOT_CONFIRMED = "Stop not confirmed"
        const val STOP_FORCED = "Stopped; what the last step did is not known"
        /** How long [forceStop] waits for the engine to end its process. */
        const val FORCE_WAIT_MS = 2_000L
        /** The longest [trySteer] waits for the engine before it answers false. */
        const val TRY_STEER_BOUND_MS = 5_000L

        /** Reads of the screen that do not count as control, but whose handles the next tap uses. */
        private val SCREEN_READS = setOf("read_ui", "screenshot")

        /** How long a closed panel waits for its running action before Mike hears back. */
        private const val PANEL_ACTION_DRAIN_MS = 10_000L
        private const val CALL_CANCELLED_BY_ENGINE = "engine_cancelled"
        private const val CALL_TURN_ENDED = "turn_ended"

        /**
         * How long a firing rule waits for the phone before giving up.
         *
         * Long enough to outlast the turn that fired it and a short task in
         * front of it, short enough that a rule never surfaces long after its
         * moment — which is what `validUntil` covers properly.
         */
        const val DEFAULT_AUTOMATION_WAIT_MS = 90_000L
    }
}

/** What became of a turn the engine started by itself; see [AgentCoordinator.adoptTurn]. */
internal enum class Adoption {
    ADOPTED,
    /** No chat has the thread: nobody would see the turn. */
    NO_CHAT,
    /** The chat is running already; its own run is about to take the engine. */
    CHAT_RUNNING,
    /** This coordinator started another run first. */
    BUSY,
}
